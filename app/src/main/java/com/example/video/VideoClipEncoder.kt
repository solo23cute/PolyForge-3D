package com.example.video

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.mesh.MeshBuilder
import com.example.model.CompiledMesh
import com.example.model.Vec3
import com.example.model.VideoAspectRatio
import com.example.model.VideoScene
import com.example.model.VideoStoryboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object VideoClipEncoder {

    private const val MIME_TYPE = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val FRAME_RATE = 24
    private const val I_FRAME_INTERVAL = 1
    private const val BIT_RATE = 3_200_000

    suspend fun encodeStoryboardToMp4(
        context: Context,
        storyboard: VideoStoryboard,
        aspectRatio: VideoAspectRatio,
        mesh: CompiledMesh?,
        onProgress: (Float) -> Unit
    ): File = withContext(Dispatchers.Default) {
        val videosDir = File(context.filesDir, "videos").apply { mkdirs() }
        val slug = storyboard.title.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifEmpty { "polyforge_clip" }
            .take(28)
        val outFile = File(videosDir, "${slug}_${System.currentTimeMillis()}.mp4")

        val width = aspectRatio.width
        val height = aspectRatio.height

        val format = MediaFormat.createVideoFormat(MIME_TYPE, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FRAME_RATE)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL)
        }

        val codec = MediaCodec.createEncoderByType(MIME_TYPE)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = codec.createInputSurface()
        codec.start()

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val bufferInfo = MediaCodec.BufferInfo()

        val totalSec = storyboard.scenes.sumOf { it.durationSec.toDouble() }.toFloat().coerceAtLeast(3f)
        val totalFrames = (totalSec * FRAME_RATE).toInt().coerceAtLeast(24)

        fun drainEncoder(endOfStream: Boolean) {
            if (endOfStream) {
                codec.signalEndOfInputStream()
            }
            val timeoutUs = 10_000L
            while (true) {
                val outIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) break
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (muxerStarted) throw IllegalStateException("Format changed twice")
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    outIndex >= 0 -> {
                        val encodedData = codec.getOutputBuffer(outIndex)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && encodedData != null && muxerStarted) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            break
                        }
                    }
                }
            }
        }

        val sceneRanges = buildSceneRanges(storyboard.scenes, totalFrames)
        val renderer = FrameRenderer(width, height, mesh)

        try {
            for (frameIdx in 0 until totalFrames) {
                val canvas = inputSurface.lockCanvas(null)
                try {
                    val (scene, localProgress) = resolveScene(sceneRanges, frameIdx)
                    val globalProgress = frameIdx.toFloat() / totalFrames.toFloat()
                    renderer.drawFrame(
                        canvas = canvas,
                        scene = scene,
                        localProgress = localProgress,
                        globalProgress = globalProgress,
                        frameIdx = frameIdx
                    )
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }
                drainEncoder(false)
                if (frameIdx % 4 == 0 || frameIdx == totalFrames - 1) {
                    onProgress((frameIdx + 1).toFloat() / totalFrames.toFloat())
                }
            }
            drainEncoder(true)
        } finally {
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            codec.release()
            try {
                if (muxerStarted) muxer.stop()
            } catch (_: Exception) {
            }
            muxer.release()
            inputSurface.release()
        }

        outFile
    }

    fun saveVideoToDownloads(context: Context, videoFile: File): Pair<String, Uri> {
        val fileName = videoFile.name
        val bytes = videoFile.readBytes()
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            videoFile
        )

        val location = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PolyForge3D")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create video download entry")
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Downloads/PolyForge3D/$fileName"
        } else {
            val outDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "PolyForge3D").apply { mkdirs() }
            val dest = File(outDir, fileName)
            dest.writeBytes(bytes)
            dest.absolutePath
        }

        return location to shareUri
    }

    fun createShareVideoIntent(context: Context, videoFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            videoFile
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "PolyForge 3D Clip: ${videoFile.name}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private data class SceneRange(
        val scene: VideoScene,
        val startFrame: Int,
        val endFrame: Int
    )

    private fun buildSceneRanges(scenes: List<VideoScene>, totalFrames: Int): List<SceneRange> {
        val sum = scenes.sumOf { it.durationSec.toDouble() }.toFloat().coerceAtLeast(1f)
        val result = ArrayList<SceneRange>(scenes.size)
        var cursor = 0
        scenes.forEachIndexed { idx, scene ->
            val len = if (idx == scenes.lastIndex) {
                totalFrames - cursor
            } else {
                ((scene.durationSec / sum) * totalFrames).toInt().coerceAtLeast(12)
            }
            val end = (cursor + len).coerceAtMost(totalFrames)
            result.add(SceneRange(scene, cursor, end))
            cursor = end
        }
        return result
    }

    private fun resolveScene(ranges: List<SceneRange>, frameIdx: Int): Pair<VideoScene, Float> {
        for (r in ranges) {
            if (frameIdx in r.startFrame until r.endFrame) {
                val span = (r.endFrame - r.startFrame).coerceAtLeast(1)
                return r.scene to ((frameIdx - r.startFrame).toFloat() / span.toFloat())
            }
        }
        val last = ranges.last()
        return last.scene to 1f
    }

    private class FrameRenderer(
        private val width: Int,
        private val height: Int,
        private val mesh: CompiledMesh?
    ) {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        private val polyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val polyStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
        }
        private val barBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(80, 255, 255, 255)
        }
        private val barFgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 9, 13, 22)
        }
        private val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 226, 232, 240)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        private val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = min(width, height) * 0.024f
        }

        private data class ProjectedTri(
            val x0: Float, val y0: Float,
            val x1: Float, val y1: Float,
            val x2: Float, val y2: Float,
            val depth: Float,
            val color: Int
        )

        fun drawFrame(
            canvas: Canvas,
            scene: VideoScene,
            localProgress: Float,
            globalProgress: Float,
            frameIdx: Int
        ) {
            val c1 = MeshBuilder.parseColorHex(scene.bgHexStart)
            val c2 = MeshBuilder.parseColorHex(scene.bgHexEnd)
            val accent = MeshBuilder.parseColorHex(scene.accentHex)

            // 1. Animated diagonal studio gradient
            val shift = sin(globalProgress * PI.toFloat() * 2f) * width * 0.15f
            bgPaint.shader = LinearGradient(
                shift, 0f, width.toFloat() - shift, height.toFloat(),
                c1, c2, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            // 2. Subtle animated perspective grid
            gridPaint.color = Color.argb(
                45,
                Color.red(accent),
                Color.green(accent),
                Color.blue(accent)
            )
            val horizonY = height * 0.56f
            val step = width / 10f
            val panOffset = when (scene.cameraMotion) {
                "pan_right" -> localProgress * step
                else -> (frameIdx % 48) / 48f * step
            }
            for (i in -4..14) {
                val xTop = width * 0.5f + (i - 5) * step * 0.38f
                val xBot = i * step + panOffset - step
                canvas.drawLine(xTop, horizonY, xBot, height.toFloat(), gridPaint)
            }
            for (row in 0..7) {
                val t = row / 7f
                val y = horizonY + (height - horizonY) * (t * t)
                canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
            }

            // 3. Optional 3D Model Turntable Showcase in center-upper viewport
            if (mesh != null) {
                val zoomFactor = when (scene.cameraMotion) {
                    "zoom_in" -> 0.85f + 0.35f * localProgress
                    else -> 1.0f
                }
                val yaw = globalProgress * 360f + 25f
                val pitch = when (scene.cameraMotion) {
                    "orbit_tilt" -> 16f + sin(localProgress * PI.toFloat()) * 18f
                    else -> 18f
                }
                val modelCenterY = if (height > width) height * 0.38f else height * 0.42f
                val modelRadiusPx = min(width, height) * 0.27f * zoomFactor
                drawMesh(canvas, mesh, width * 0.5f, modelCenterY, modelRadiusPx, yaw, pitch, accent)
            } else {
                // Kinetic geometric prism emblem when no 3D model attached
                drawAbstractHalo(canvas, width * 0.5f, height * 0.36f, min(width, height) * 0.16f, globalProgress, accent)
            }

            // 4. Lower kinetic typography card
            val pad = width * 0.065f
            val isPortrait = height > width
            val cardTop = if (isPortrait) height * 0.62f else height * 0.58f
            val cardBottom = height - pad * 1.1f
            canvas.drawRoundRect(
                pad, cardTop, width - pad, cardBottom,
                28f, 28f, cardPaint
            )

            // Studio tag
            badgePaint.color = accent
            canvas.drawText("POLYFORGE 3D • AI REEL", pad + 32f, cardTop + 44f, badgePaint)

            // Headline with smooth fade-in
            val fadeAlpha = ((localProgress / 0.15f).coerceIn(0f, 1f) * 255).toInt()
            headlinePaint.textSize = min(width, height) * (if (isPortrait) 0.056f else 0.052f)
            headlinePaint.alpha = fadeAlpha
            val textWidth = (width - pad * 2 - 64f).toInt().coerceAtLeast(100)
            val headlineLayout = StaticLayout.Builder
                .obtain(scene.headline, 0, scene.headline.length, headlinePaint, textWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(2)
                .build()

            canvas.save()
            canvas.translate(pad + 32f, cardTop + 66f)
            headlineLayout.draw(canvas)

            captionPaint.textSize = min(width, height) * (if (isPortrait) 0.033f else 0.032f)
            captionPaint.alpha = fadeAlpha
            val captionLayout = StaticLayout.Builder
                .obtain(scene.caption, 0, scene.caption.length, captionPaint, textWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(3)
                .build()
            canvas.translate(0f, headlineLayout.height + 16f)
            captionLayout.draw(canvas)
            canvas.restore()

            // 5. Global timeline progress bar at bottom
            val barY = height - 18f
            canvas.drawRect(0f, barY, width.toFloat(), height.toFloat(), barBgPaint)
            barFgPaint.color = accent
            canvas.drawRect(0f, barY, width * globalProgress.coerceIn(0f, 1f), height.toFloat(), barFgPaint)
        }

        private fun drawAbstractHalo(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            radius: Float,
            progress: Float,
            accent: Int
        ) {
            val angle = progress * 2f * PI.toFloat()
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f
                color = accent
            }
            canvas.drawCircle(cx, cy, radius, ringPaint)
            val path = Path()
            for (i in 0 until 6) {
                val a = angle + i * (PI.toFloat() / 3f)
                val x = cx + cos(a) * radius * 0.78f
                val y = cy + sin(a) * radius * 0.78f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            polyStrokePaint.color = Color.WHITE
            polyStrokePaint.strokeWidth = 3f
            canvas.drawPath(path, polyStrokePaint)
        }

        private fun drawMesh(
            canvas: Canvas,
            mesh: CompiledMesh,
            cx: Float,
            cy: Float,
            scalePx: Float,
            yawDeg: Float,
            pitchDeg: Float,
            accent: Int
        ) {
            val yaw = yawDeg * PI.toFloat() / 180f
            val pitch = pitchDeg * PI.toFloat() / 180f
            val cyaw = cos(yaw); val syaw = sin(yaw)
            val cp = cos(pitch); val sp = sin(pitch)

            val invRad = 1f / mesh.boundingRadius.coerceAtLeast(0.1f)
            val camDist = 3.2f
            val lightDir = Vec3(0.45f, 0.75f, 0.55f).normalized()

            val proj = ArrayList<ProjectedTri>(mesh.triangles.size)
            val path = Path()

            for (t in mesh.triangles) {
                val v0 = (mesh.vertices[t.i0] - mesh.center) * invRad
                val v1 = (mesh.vertices[t.i1] - mesh.center) * invRad
                val v2 = (mesh.vertices[t.i2] - mesh.center) * invRad

                fun xform(v: Vec3): Vec3 {
                    val x1 = v.x * cyaw + v.z * syaw
                    val z1 = -v.x * syaw + v.z * cyaw
                    val y2 = v.y * cp - z1 * sp
                    val z2 = v.y * sp + z1 * cp
                    return Vec3(x1, y2, z2)
                }

                val p0 = xform(v0)
                val p1 = xform(v1)
                val p2 = xform(v2)

                val faceNormal = (p1 - p0).cross(p2 - p0)
                if (faceNormal.z <= 0f) continue
                val n = faceNormal.normalized()

                val f0 = camDist / (camDist - p0.z).coerceAtLeast(0.4f)
                val f1 = camDist / (camDist - p1.z).coerceAtLeast(0.4f)
                val f2 = camDist / (camDist - p2.z).coerceAtLeast(0.4f)

                val sx0 = cx + p0.x * scalePx * f0
                val sy0 = cy - p0.y * scalePx * f0
                val sx1 = cx + p1.x * scalePx * f1
                val sy1 = cy - p1.y * scalePx * f1
                val sx2 = cx + p2.x * scalePx * f2
                val sy2 = cy - p2.y * scalePx * f2

                val mat = mesh.materials[t.materialIndex]
                val diff = max(0.18f, n.dot(lightDir))
                val shade = if (mat.emissive) 1.0f else (0.28f + 0.72f * diff).coerceIn(0f, 1f)
                val r = (mat.r * shade * 255f).toInt().coerceIn(0, 255)
                val g = (mat.g * shade * 255f).toInt().coerceIn(0, 255)
                val b = (mat.b * shade * 255f).toInt().coerceIn(0, 255)

                proj.add(
                    ProjectedTri(
                        sx0, sy0, sx1, sy1, sx2, sy2,
                        (p0.z + p1.z + p2.z) / 3f,
                        Color.rgb(r, g, b)
                    )
                )
            }

            proj.sortBy { it.depth }
            polyStrokePaint.color = Color.argb(65, Color.red(accent), Color.green(accent), Color.blue(accent))
            polyStrokePaint.strokeWidth = 1f

            for (tri in proj) {
                path.reset()
                path.moveTo(tri.x0, tri.y0)
                path.lineTo(tri.x1, tri.y1)
                path.lineTo(tri.x2, tri.y2)
                path.close()
                polyFillPaint.color = tri.color
                canvas.drawPath(path, polyFillPaint)
                canvas.drawPath(path, polyStrokePaint)
            }
        }
    }
}
