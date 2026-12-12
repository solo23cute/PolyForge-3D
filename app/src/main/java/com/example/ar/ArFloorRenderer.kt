package com.example.ar

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.media.Image
import android.util.Log
import android.view.Surface
import com.example.model.CompiledMesh
import com.example.model.Vec3
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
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
    private val tmpPlane = FloatArray(16)
    private val mvp = FloatArray(16)
    private var texturesLoaded = false

    private val screenInvW = FloatArray(mesh.vertices.size)
    private val planePath = Path()
    private val polyPath = Path()
    private val planeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x3322D3EE
    }
    private val planeLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = 0x9922D3EE.toInt()
    }

    // Depth occlusion: a low resolution depth pass, a mask, and a model layer.
    private var maskBitmap: Bitmap? = null
    private var maskPixels = IntArray(0)
    private var modelInvW = FloatArray(0)
    private var modelLayer: Bitmap? = null
    private var modelCanvas: Canvas? = null
    private val maskPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private val layerPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var lastRotation = 0
    private var lastCover = 1f
    private var lastCameraWidth = 1
    private var lastCameraHeight = 1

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
        lastRotation = rotation
        lastCover = cover
        lastCameraWidth = imageWidth
        lastCameraHeight = imageHeight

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
        modelYawRad: Float,
        planePolygons: List<FloatArray>,
        depthImage: Image?
    ) {
        if (width <= 0 || height <= 0) return
        val modelMatrix = ArProjection.multiply(
            ArProjection.rotationY(modelYawRad),
            ArProjection.scale(modelScale),
            tmpA
        )

        // Detected floor planes show before and after placement.
        drawPlanes(canvas, viewMatrix, projectionMatrix, planePolygons, width, height)

        if (anchorMatrix != null) {
            val viewModel = ArProjection.multiply(viewMatrix, anchorMatrix, tmpB)
            // Draw the floor grid and shadow before the model.
            drawFloor(canvas, viewModel, projectionMatrix, modelScale, width, height)
            ArProjection.multiply(projectionMatrix, viewModel, mvp)
            ArProjection.multiply(mvp, modelMatrix, mvp)
            projectModel(width, height)
            if (depthImage != null && buildOcclusionMask(depthImage, width, height)) {
                drawModelOccluded(canvas, modelYawRad, width, height)
            } else {
                drawModelGeometry(canvas, modelYawRad)
            }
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

    private fun projectModel(width: Int, height: Int) {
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
            val w = projected[3]
            visible[i] = w > 0f
            screenX[i] = projected[0]
            screenY[i] = projected[1]
            screenZ[i] = projected[2]
            screenInvW[i] = if (w > 0.0001f) 1f / w else 0f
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
    }

    private fun drawModelGeometry(canvas: Canvas, yawRad: Float) {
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

    private fun drawPlanes(
        canvas: Canvas,
        viewMatrix: FloatArray,
        projectionMatrix: FloatArray,
        polygons: List<FloatArray>,
        width: Int,
        height: Int
    ) {
        if (polygons.isEmpty()) return
        ArProjection.multiply(projectionMatrix, viewMatrix, tmpPlane)
        planePath.reset()
        for (polygon in polygons) {
            val count = polygon.size / 3
            if (count < 3) continue
            polyPath.reset()
            var complete = true
            for (i in 0 until count) {
                ArProjection.projectInto(
                    tmpPlane,
                    polygon[i * 3],
                    polygon[i * 3 + 1],
                    polygon[i * 3 + 2],
                    width.toFloat(),
                    height.toFloat(),
                    projected
                )
                if (projected[3] <= 0f) {
                    complete = false
                    break
                }
                if (i == 0) polyPath.moveTo(projected[0], projected[1])
                else polyPath.lineTo(projected[0], projected[1])
            }
            if (complete) {
                polyPath.close()
                planePath.addPath(polyPath)
            }
        }
        canvas.drawPath(planePath, planeFillPaint)
        canvas.drawPath(planePath, planeLinePaint)
    }

    private fun drawModelOccluded(canvas: Canvas, yawRad: Float, width: Int, height: Int) {
        val layerWidth = max(1, width / 2)
        val layerHeight = max(1, height / 2)
        val layer = ensureModelLayer(layerWidth, layerHeight)
        val layerCanvas = modelCanvas
        val mask = maskBitmap
        if (layer == null || layerCanvas == null || mask == null) {
            drawModelGeometry(canvas, yawRad)
            return
        }
        layerCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        layerCanvas.save()
        layerCanvas.scale(layerWidth.toFloat() / width, layerHeight.toFloat() / height)
        drawModelGeometry(layerCanvas, yawRad)
        layerCanvas.restore()
        layerCanvas.drawBitmap(mask, null, Rect(0, 0, layerWidth, layerHeight), maskPaint)
        canvas.drawBitmap(layer, null, Rect(0, 0, width, height), layerPaint)
    }

    private fun ensureModelLayer(width: Int, height: Int): Bitmap? {
        val current = modelLayer
        if (current != null && current.width == width && current.height == height) return current
        return try {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            modelLayer = bitmap
            modelCanvas = Canvas(bitmap)
            bitmap
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** Builds the mask: clear where real geometry is in front of the model. */
    private fun buildOcclusionMask(depth: Image, width: Int, height: Int): Boolean {
        if (depth.planes.isEmpty()) return false
        val maskWidth = MASK_WIDTH
        val maskHeight = (maskWidth.toFloat() * height / width).roundToInt().coerceIn(16, 512)
        if (!ensureMask(maskWidth, maskHeight)) return false
        rasterizeDepth(maskWidth, maskHeight, width, height)

        val plane = depth.planes[0]
        val buffer = plane.buffer
        val depthWidth = depth.width
        val depthHeight = depth.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride.coerceAtLeast(1)
        val radians = Math.toRadians(lastRotation.toDouble())
        val cosR = cos(radians).toFloat()
        val sinR = sin(radians).toFloat()
        val cover = lastCover.coerceAtLeast(0.0001f)
        val camWidth = lastCameraWidth.toFloat().coerceAtLeast(1f)
        val camHeight = lastCameraHeight.toFloat().coerceAtLeast(1f)
        val centerX = width * 0.5f
        val centerY = height * 0.5f
        val stepX = width.toFloat() / maskWidth
        val stepY = height.toFloat() / maskHeight

        for (my in 0 until maskHeight) {
            val dy = (my + 0.5f) * stepY - centerY
            for (mx in 0 until maskWidth) {
                val index = my * maskWidth + mx
                val invW = modelInvW[index]
                if (invW <= 0f) {
                    maskPixels[index] = 0
                    continue
                }
                val modelDepth = 1f / invW
                val dx = (mx + 0.5f) * stepX - centerX
                val camX = camWidth * 0.5f + (dx * cosR + dy * sinR) / cover
                val camY = camHeight * 0.5f + (-dx * sinR + dy * cosR) / cover
                val px = (camX / camWidth * depthWidth).toInt().coerceIn(0, depthWidth - 1)
                val py = (camY / camHeight * depthHeight).toInt().coerceIn(0, depthHeight - 1)
                val byteIndex = py * rowStride + px * pixelStride
                if (byteIndex + 1 >= buffer.limit()) {
                    maskPixels[index] = 0xFFFFFFFF.toInt()
                    continue
                }
                val lo = buffer.get(byteIndex).toInt() and 0xFF
                val hi = buffer.get(byteIndex + 1).toInt() and 0xFF
                val millimetres = lo or (hi shl 8)
                maskPixels[index] = if (
                    millimetres > 0 &&
                    millimetres * 0.001f + OCCLUSION_BIAS < modelDepth
                ) 0 else 0xFFFFFFFF.toInt()
            }
        }
        maskBitmap?.setPixels(maskPixels, 0, maskWidth, 0, 0, maskWidth, maskHeight)
        return true
    }

    private fun ensureMask(width: Int, height: Int): Boolean {
        val current = maskBitmap
        if (current != null && current.width == width && current.height == height) return true
        return try {
            maskBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            maskPixels = IntArray(width * height)
            modelInvW = FloatArray(width * height)
            true
        } catch (_: OutOfMemoryError) {
            false
        }
    }

    /** Fills a low resolution buffer with the nearest model depth per pixel. */
    private fun rasterizeDepth(maskWidth: Int, maskHeight: Int, width: Int, height: Int) {
        java.util.Arrays.fill(modelInvW, 0f)
        val scaleX = maskWidth.toFloat() / width
        val scaleY = maskHeight.toFloat() / height
        for (index in mesh.triangles.indices) {
            val tri = mesh.triangles[index]
            val i0 = tri.i0
            val i1 = tri.i1
            val i2 = tri.i2
            if (!visible[i0] || !visible[i1] || !visible[i2]) continue
            val x0 = screenX[i0] * scaleX
            val y0 = screenY[i0] * scaleY
            val x1 = screenX[i1] * scaleX
            val y1 = screenY[i1] * scaleY
            val x2 = screenX[i2] * scaleX
            val y2 = screenY[i2] * scaleY
            val area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
            if (abs(area) < 1e-4f) continue
            val invArea = 1f / area
            val minX = max(0, floor(min(x0, min(x1, x2))).toInt())
            val maxX = min(maskWidth - 1, ceil(max(x0, max(x1, x2))).toInt())
            val minY = max(0, floor(min(y0, min(y1, y2))).toInt())
            val maxY = min(maskHeight - 1, ceil(max(y0, max(y1, y2))).toInt())
            if (minX > maxX || minY > maxY) continue
            val iw0 = screenInvW[i0]
            val iw1 = screenInvW[i1]
            val iw2 = screenInvW[i2]
            for (py in minY..maxY) {
                val fy = py + 0.5f
                for (px in minX..maxX) {
                    val fx = px + 0.5f
                    val w0 = ((x1 - fx) * (y2 - fy) - (x2 - fx) * (y1 - fy)) * invArea
                    val w1 = ((x2 - fx) * (y0 - fy) - (x0 - fx) * (y2 - fy)) * invArea
                    val w2 = 1f - w0 - w1
                    if (w0 < -0.0001f || w1 < -0.0001f || w2 < -0.0001f) continue
                    val value = w0 * iw0 + w1 * iw1 + w2 * iw2
                    val bufferIndex = py * maskWidth + px
                    if (value > modelInvW[bufferIndex]) modelInvW[bufferIndex] = value
                }
            }
        }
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
        const val MASK_WIDTH = 160
        const val OCCLUSION_BIAS = 0.05f
    }
}
