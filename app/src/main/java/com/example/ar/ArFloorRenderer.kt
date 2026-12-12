package com.example.ar

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.media.Image
import android.util.Log
import android.view.Surface
import com.example.model.CompiledMesh
import com.example.model.Vec3
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Draws the AR frame on a Bitmap: camera image, the floor grid under the anchor,
 * and the model projected through the ARCore view-projection matrix.
 */
class ArFloorRenderer(private val mesh: CompiledMesh) {

    private val localVertices = FloatArray(mesh.vertices.size * 3)
    private val screenX = FloatArray(mesh.vertices.size)
    private val screenY = FloatArray(mesh.vertices.size)
    private val screenZ = FloatArray(mesh.vertices.size)
    private val visible = BooleanArray(mesh.vertices.size)
    private val hasVertexColors =
        mesh.vertexColors.size == mesh.vertices.size && mesh.vertexColors.any { it != 0 }

    private val buckets = Array(BUCKET_COUNT) { ArrayList<Int>(mesh.triangles.size / 8) }
    private val path = Path()
    private val texMatrix = Matrix()
    private val polySrc = FloatArray(6)
    private val polyDst = FloatArray(6)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val texPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val cameraPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f
        color = 0x88E2ECFF.toInt()
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x3D000000
    }
    private val reticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = 0xDDF2F7FF.toInt()
    }
    private val shadeFilters = Array(32) { i ->
        val value = i * 255 / 31
        LightingColorFilter((value shl 16) or (value shl 8) or value, 0)
    }

    private var cameraBitmap: Bitmap? = null
    private var cameraPixels = IntArray(0)
    private var textureShaders: Map<String, Triple<Int, Int, BitmapShader>> = emptyMap()
    private val ringPath = Path()
    private val projected = FloatArray(4)

    private val tmpA = FloatArray(16)
    private val tmpB = FloatArray(16)
    private val mvp = FloatArray(16)
    private var texturesLoaded = false

    init {
        val height = (mesh.boundsMax.y - mesh.boundsMin.y).coerceAtLeast(1e-3f)
        val unit = 1f / height
        for (i in mesh.vertices.indices) {
            val v = mesh.vertices[i]
            localVertices[i * 3] = (v.x - mesh.center.x) * unit
            localVertices[i * 3 + 1] = (v.y - mesh.boundsMin.y) * unit
            localVertices[i * 3 + 2] = (v.z - mesh.center.z) * unit
        }
    }

    /**
     * Builds texture bitmaps for the model. Call this from the render thread, not
     * the main thread. Oversized textures and over-budget ones are skipped.
     */
    fun ensureTexturesLoaded() {
        if (texturesLoaded) return
        texturesLoaded = true
        val result = HashMap<String, Triple<Int, Int, BitmapShader>>()
        var usedPixels = 0
        for (material in mesh.materials) {
            if (result.size >= MAX_TEXTURES) break
            val texture = material.customTexture ?: continue
            if (result.containsKey(texture.id)) continue
            val width = texture.width
            val height = texture.height
            if (width <= 0 || height <= 0) continue
            if (texture.argbPixels.size != width * height) continue
            if (width > MAX_TEXTURE_SIDE || height > MAX_TEXTURE_SIDE) {
                Log.w(TAG, "Skipping ${width}x$height texture: over the side limit")
                continue
            }
            if (usedPixels + width * height > MAX_TEXTURE_PIXELS) {
                Log.w(TAG, "Skipping ${width}x$height texture: over the memory budget")
                continue
            }
            val bitmap = runCatching {
                Bitmap.createBitmap(texture.argbPixels, width, height, Bitmap.Config.ARGB_8888)
            }.getOrNull() ?: continue
            result[texture.id] = Triple(
                width,
                height,
                BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            )
            usedPixels += width * height
        }
        textureShaders = result
    }

    /** Drops the texture bitmaps when the AR view closes. */
    fun releaseTextures() {
        texturesLoaded = false
        textureShaders = emptyMap()
    }

    fun drawCamera(
        canvas: Canvas,
        image: Image?,
        displayRotation: Int,
        width: Int,
        height: Int
    ) {
        canvas.drawColor(Color.rgb(11, 18, 32))
        if (image == null || width <= 0 || height <= 0) return
        // Half resolution keeps the colour conversion cheap on phone CPUs.
        val imageWidth = max(1, image.width / 2)
        val imageHeight = max(1, image.height / 2)
        val bitmap = ensureCameraBitmap(imageWidth, imageHeight) ?: return
        yuvToArgb(image, cameraPixels, imageWidth, imageHeight)
        bitmap.setPixels(cameraPixels, 0, imageWidth, 0, 0, imageWidth, imageHeight)

        val rotation = cameraRotationDegrees(displayRotation)
        val rotatedWidth = if (rotation % 180 == 0) imageWidth else imageHeight
        val rotatedHeight = if (rotation % 180 == 0) imageHeight else imageWidth
        val cover = max(width.toFloat() / rotatedWidth, height.toFloat() / rotatedHeight)

        canvas.save()
        canvas.translate(width * 0.5f, height * 0.5f)
        canvas.rotate(rotation.toFloat())
        canvas.scale(cover, cover)
        canvas.translate(-imageWidth * 0.5f, -imageHeight * 0.5f)
        canvas.drawBitmap(bitmap, 0f, 0f, cameraPaint)
        canvas.restore()
    }

    fun drawScene(
        canvas: Canvas,
        viewMatrix: FloatArray,
        projectionMatrix: FloatArray,
        anchorMatrix: FloatArray?,
        reticleMatrix: FloatArray?,
        width: Int,
        height: Int,
        modelScale: Float,
        modelYawRad: Float
    ) {
        if (width <= 0 || height <= 0) return
        val modelMatrix = ArProjection.multiply(
            ArProjection.rotationY(modelYawRad),
            ArProjection.scale(modelScale),
            tmpA
        )

        if (anchorMatrix != null) {
            val viewModel = ArProjection.multiply(viewMatrix, anchorMatrix, tmpB)
            // Draw the floor grid and shadow before the model.
            drawFloor(canvas, viewModel, projectionMatrix, modelScale, width, height)
            ArProjection.multiply(projectionMatrix, viewModel, mvp)
            ArProjection.multiply(mvp, modelMatrix, mvp)
            drawModel(canvas, modelYawRad, width, height)
        }

        if (reticleMatrix != null && anchorMatrix == null) {
            val viewModel = ArProjection.multiply(viewMatrix, reticleMatrix, tmpB)
            ArProjection.multiply(projectionMatrix, viewModel, mvp)
            val origin = ArProjection.project(mvp, 0f, 0f, 0f, width.toFloat(), height.toFloat())
            if (origin[3] > 0f) {
                canvas.drawCircle(origin[0], origin[1], 22f, reticlePaint)
                canvas.drawCircle(origin[0], origin[1], 4f, reticlePaint)
            }
        }
    }

    private fun drawFloor(
        canvas: Canvas,
        viewModel: FloatArray,
        projectionMatrix: FloatArray,
        modelScale: Float,
        width: Int,
        height: Int
    ) {
        ArProjection.multiply(projectionMatrix, viewModel, mvp)
        val radius = max(0.35f, 0.75f * modelScale)
        val shadow = buildRingPath(radius * 0.55f, width, height) ?: return
        canvas.drawPath(shadow, shadowPaint)
        val ring = buildRingPath(radius, width, height) ?: return
        canvas.drawPath(ring, linePaint)
        val inner = buildRingPath(radius * 0.55f, width, height)
        if (inner != null) canvas.drawPath(inner, linePaint)
    }

    /** Reuses one Path and one projection buffer so the floor grid does not allocate. */
    private fun buildRingPath(radius: Float, width: Int, height: Int): Path? {
        ringPath.reset()
        for (i in 0 until SEGMENTS) {
            val angle = i * 2.0 * Math.PI / SEGMENTS
            ArProjection.projectInto(
                mvp,
                (radius * cos(angle)).toFloat(),
                0.001f,
                (radius * sin(angle)).toFloat(),
                width.toFloat(),
                height.toFloat(),
                projected
            )
            if (projected[3] <= 0f) return null
            if (i == 0) ringPath.moveTo(projected[0], projected[1]) else ringPath.lineTo(projected[0], projected[1])
        }
        ringPath.close()
        return ringPath
    }

    private fun drawModel(canvas: Canvas, yawRad: Float, width: Int, height: Int) {
        val count = mesh.vertices.size
        for (i in 0 until count) {
            ArProjection.projectInto(
                mvp,
                localVertices[i * 3],
                localVertices[i * 3 + 1],
                localVertices[i * 3 + 2],
                width.toFloat(),
                height.toFloat(),
                projected
            )
            visible[i] = projected[3] > 0f
            screenX[i] = projected[0]
            screenY[i] = projected[1]
            screenZ[i] = projected[2]
        }

        for (list in buckets) list.clear()
        for (index in mesh.triangles.indices) {
            val tri = mesh.triangles[index]
            if (!visible[tri.i0] || !visible[tri.i1] || !visible[tri.i2]) continue
            val depth = (screenZ[tri.i0] + screenZ[tri.i1] + screenZ[tri.i2]) / 3f
            val bucket = (((depth + 1f) * 0.5f * (BUCKET_COUNT - 1)).toInt())
                .coerceIn(0, BUCKET_COUNT - 1)
            buckets[bucket].add(index)
        }

        for (bucket in BUCKET_COUNT - 1 downTo 0) {
            val faces = buckets[bucket]
            for (i in faces.indices) {
                drawFace(canvas, faces[i], yawRad)
            }
            faces.clear()
        }
    }

    private fun drawFace(canvas: Canvas, triIndex: Int, yawRad: Float) {
        val tri = mesh.triangles[triIndex]
        val x0 = screenX[tri.i0]
        val y0 = screenY[tri.i0]
        val x1 = screenX[tri.i1]
        val y1 = screenY[tri.i1]
        val x2 = screenX[tri.i2]
        val y2 = screenY[tri.i2]

        val material = mesh.materials.getOrNull(tri.materialIndex) ?: return
        val shade = faceShade(tri.i0, tri.i1, tri.i2, yawRad)

        val texture = material.customTexture
        val shaderEntry = texture?.let { textureShaders[it.id] }
        if (texture != null && shaderEntry != null) {
            val (texW, texH, shader) = shaderEntry
            val u0 = mesh.uvs.getOrNull(tri.uv0) ?: return
            val u1 = mesh.uvs.getOrNull(tri.uv1) ?: return
            val u2 = mesh.uvs.getOrNull(tri.uv2) ?: return
            val scale = texture.tileScale.coerceAtLeast(0.5f)
            val tw = texW / scale
            val th = texH / scale
            polySrc[0] = u0.u * tw
            polySrc[1] = (1f - u0.v) * th
            polySrc[2] = u1.u * tw
            polySrc[3] = (1f - u1.v) * th
            polySrc[4] = u2.u * tw
            polySrc[5] = (1f - u2.v) * th
            polyDst[0] = x0
            polyDst[1] = y0
            polyDst[2] = x1
            polyDst[3] = y1
            polyDst[4] = x2
            polyDst[5] = y2
            if (texMatrix.setPolyToPoly(polySrc, 0, polyDst, 0, 3)) {
                shader.setLocalMatrix(texMatrix)
                texPaint.shader = shader
                texPaint.colorFilter = shadeFilters[(shade * 31).toInt().coerceIn(0, 31)]
                path.reset()
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                path.close()
                canvas.drawPath(path, texPaint)
                return
            }
        }

        val vertexColor = if (hasVertexColors) {
            blendVertexColors(tri.i0, tri.i1, tri.i2)
        } else {
            0
        }
        val baseR = if (vertexColor != 0) (vertexColor ushr 16 and 0xFF) / 255f else material.r
        val baseG = if (vertexColor != 0) (vertexColor ushr 8 and 0xFF) / 255f else material.g
        val baseB = if (vertexColor != 0) (vertexColor and 0xFF) / 255f else material.b
        fillPaint.color = Color.rgb(
            (baseR * shade * 255f).toInt().coerceIn(0, 255),
            (baseG * shade * 255f).toInt().coerceIn(0, 255),
            (baseB * shade * 255f).toInt().coerceIn(0, 255)
        )
        path.reset()
        path.moveTo(x0, y0)
        path.lineTo(x1, y1)
        path.lineTo(x2, y2)
        path.close()
        canvas.drawPath(path, fillPaint)
    }

    private fun faceShade(i0: Int, i1: Int, i2: Int, yawRad: Float): Float {
        val n0 = mesh.normals.getOrNull(i0) ?: Vec3(0f, 1f, 0f)
        val n1 = mesh.normals.getOrNull(i1) ?: n0
        val n2 = mesh.normals.getOrNull(i2) ?: n0
        var nx = (n0.x + n1.x + n2.x) / 3f
        var ny = (n0.y + n1.y + n2.y) / 3f
        var nz = (n0.z + n1.z + n2.z) / 3f
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len < 1e-4f) {
            nx = 0f; ny = 1f; nz = 0f
        } else {
            nx /= len; ny /= len; nz /= len
        }
        val rotated = ArProjection.rotateNormalY(nx, ny, nz, yawRad)
        val dot = rotated[0] * 0.35f + rotated[1] * 0.90f + rotated[2] * 0.25f
        return 0.42f + 0.58f * max(0f, dot)
    }

    private fun blendVertexColors(i0: Int, i1: Int, i2: Int): Int {
        val c0 = mesh.vertexColors.getOrElse(i0) { 0 }
        val c1 = mesh.vertexColors.getOrElse(i1) { 0 }
        val c2 = mesh.vertexColors.getOrElse(i2) { 0 }
        if (c0 == 0 && c1 == 0 && c2 == 0) return 0
        fun channel(shift: Int): Int = (
            ((c0 ushr shift) and 0xFF) +
                ((c1 ushr shift) and 0xFF) +
                ((c2 ushr shift) and 0xFF)
            ) / 3
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun ensureCameraBitmap(width: Int, height: Int): Bitmap? {
        val current = cameraBitmap
        if (current != null && current.width == width && current.height == height) return current
        return try {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            cameraBitmap = bitmap
            cameraPixels = IntArray(width * height)
            bitmap
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun yuvToArgb(image: Image, out: IntArray, outWidth: Int, outHeight: Int) {
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        var index = 0
        for (row in 0 until outHeight) {
            val yRow = row * 2 * yPlane.rowStride
            for (col in 0 until outWidth) {
                val y = yBuffer.get(yRow + col * 2 * yPlane.pixelStride).toInt() and 0xFF
                val u = (uBuffer.get(row * uPlane.rowStride + col * uPlane.pixelStride).toInt() and 0xFF) - 128
                val v = (vBuffer.get(row * vPlane.rowStride + col * vPlane.pixelStride).toInt() and 0xFF) - 128
                val r = (y + 1.402f * v).toInt().coerceIn(0, 255)
                val g = (y - 0.344136f * u - 0.714136f * v).toInt().coerceIn(0, 255)
                val b = (y + 1.772f * u).toInt().coerceIn(0, 255)
                out[index++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    private fun cameraRotationDegrees(displayRotation: Int): Int = when (displayRotation) {
        Surface.ROTATION_90 -> 0
        Surface.ROTATION_180 -> 270
        Surface.ROTATION_270 -> 180
        else -> 90
    }

    private companion object {
        const val TAG = "ArFloorRenderer"
        const val SEGMENTS = 64
        const val BUCKET_COUNT = 64
        const val MAX_TEXTURES = 8
        const val MAX_TEXTURE_SIDE = 2048
        const val MAX_TEXTURE_PIXELS = 9_000_000
    }
}
