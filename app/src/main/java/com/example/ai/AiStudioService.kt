package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.mesh.MeshBuilder
import com.example.mesh.SeamlessTextureProcessor
import com.example.mesh.TextureUpscaler
import com.example.model.BlueprintPart
import com.example.model.CustomTextureMap
import com.example.model.DetailLevel
import com.example.model.ModelBlueprint
import com.example.model.ModelCategory
import com.example.model.PrimitiveShape
import com.example.model.Vec3
import com.example.model.VideoScene
import com.example.model.VideoStoryboard
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "AiStudioService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class AiStudioService {

    private val modelBlueprintSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Short descriptive name for the 3D model (2-4 words)"),
            "description" to Schema.string(description = "Brief 1-sentence visual description of the 3D asset"),
            "parts" to Schema.array(
                description = "List of 10 to 26 articulated 3D geometric parts forming a cohesive, recognizable 3D model centered near X=0, Z=0 with base resting near Y=0.",
                items = Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(description = "Part identifier like head, torso, visor, left_wing, turret"),
                        "shape" to Schema.enumeration(
                            values = listOf(
                                "box", "sphere", "cylinder", "cone",
                                "torus", "capsule", "prism", "pyramid", "icosahedron"
                            ),
                            description = "Primitive 3D geometry shape"
                        ),
                        "px" to Schema.double(description = "X position in meters (-2.0 to 2.0)"),
                        "py" to Schema.double(description = "Y vertical position in meters (0.0 to 3.5, up is positive)"),
                        "pz" to Schema.double(description = "Z forward/back position in meters (-2.0 to 2.0)"),
                        "rx" to Schema.double(description = "X rotation in degrees (-180 to 180)"),
                        "ry" to Schema.double(description = "Y rotation in degrees (-180 to 180)"),
                        "rz" to Schema.double(description = "Z rotation in degrees (-180 to 180)"),
                        "sx" to Schema.double(description = "X scale width in meters (0.06 to 2.2)"),
                        "sy" to Schema.double(description = "Y scale height in meters (0.06 to 2.2)"),
                        "sz" to Schema.double(description = "Z scale depth in meters (0.06 to 2.2)"),
                        "colorHex" to Schema.string(description = "Hex color string like #22D3EE or #334155"),
                        "metallic" to Schema.double(description = "PBR metallic factor 0.0 to 1.0"),
                        "roughness" to Schema.double(description = "PBR roughness factor 0.1 to 1.0"),
                        "emissive" to Schema.boolean(description = "True for glowing visors, energy cores, lamps, engines")
                    )
                )
            )
        )
    )

    private val storyboardSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Short punchy video clip title"),
            "summary" to Schema.string(description = "1-sentence summary of the generated video"),
            "scenes" to Schema.array(
                description = "4 to 5 sequential video scenes totaling 12 to 18 seconds",
                items = Schema.obj(
                    properties = mapOf(
                        "headline" to Schema.string(description = "Bold 2-5 word visual headline for this scene"),
                        "caption" to Schema.string(description = "Concise 8-18 word subtitle/narration line"),
                        "durationSec" to Schema.double(description = "Scene duration in seconds between 2.5 and 4.5"),
                        "bgHexStart" to Schema.string(description = "Dark gradient start hex like #090D16"),
                        "bgHexEnd" to Schema.string(description = "Secondary gradient hex like #1E1B4B"),
                        "accentHex" to Schema.string(description = "Bright accent hex like #22D3EE"),
                        "cameraMotion" to Schema.enumeration(
                            values = listOf("turntable_3d", "zoom_in", "pan_right", "orbit_tilt"),
                            description = "Camera motion style for the scene"
                        )
                    )
                )
            )
        )
    )

    private fun createMeshModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = modelBlueprintSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    """
                    You are a senior 3D technical artist and procedural geometry architect.
                    Design articulated, visually recognizable 3D models assembled from 10 to 26 3D parts.
                    Spatial rules:
                    - +Y is UP, +Z is FRONT, +X is RIGHT.
                    - Keep parts cleanly connected or properly seated (no detached floating bits unless intentional like hover drones).
                    - Base of feet/wheels/foundation should sit near Y = 0.0 to 0.25.
                    - Use rich complementary color palettes, metallic accents, and emissive highlights on eyes, visors, cores, windows, or thrusters.
                    - For characters, robots, or humanoids, use standard anatomical part names (head, visor, torso, hips, left_arm, left_hand, right_arm, right_hand, left_thigh, left_foot, right_thigh, right_foot) so auto-rigging joints bind accurately.
                    """.trimIndent()
                )
            }
        )

    private val primaryMeshModel by lazy {
        createMeshModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackMeshModel by lazy {
        createMeshModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun createStoryboardModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = storyboardSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are a creative video director turning blog posts, scripts, or product descriptions into crisp, engaging 4-to-5-scene short video storyboards with dark studio palettes and vivid accent colors."
                )
            }
        )

    private val primaryStoryboardModel by lazy {
        createStoryboardModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackStoryboardModel by lazy {
        createStoryboardModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private val textureGenModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun generateModelBlueprint(
        prompt: String,
        category: ModelCategory,
        detailLevel: DetailLevel,
        referenceBitmap: Bitmap?,
        customInstruction: String?
    ): ModelBlueprint {
        val instructionSection = if (!customInstruction.isNullOrBlank()) {
            "\nActive User Custom Instructions (MUST follow closely):\n$customInstruction\n"
        } else {
            ""
        }

        val fullPromptText = buildString {
            append("Create a detailed 3D model blueprint for:\n")
            append("Prompt: ${prompt.ifBlank { "Match the subject in the attached reference image" }}\n")
            append("Category: ${category.label}\n")
            append("Target Topology Detail: ${detailLevel.label}\n")
            if (referenceBitmap != null) {
                append("Analyze the attached reference image carefully and match its silhouette, proportions, colors, and key features in 3D.\n")
            }
            append(instructionSection)
            append("Build 12 to 24 well-proportioned 3D parts with distinct colors, metallic/roughness values, and accurate 3D coordinates.")
        }

        val inputContent = content {
            if (referenceBitmap != null) {
                image(scaleBitmapForUpload(referenceBitmap))
            }
            text(fullPromptText)
        }

        val jsonString = runWithFallback(primaryMeshModel, fallbackMeshModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(inputContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI returned an empty 3D blueprint.")
        }

        return parseBlueprintJson(jsonString, category, detailLevel)
    }

    suspend fun generateVideoStoryboard(
        sourceText: String,
        linkedModelTitle: String?,
        customInstruction: String?
    ): VideoStoryboard {
        val prompt = buildString {
            append("Turn the following text/script/product description into a 4-to-5-scene short promotional/storytelling video storyboard:\n\n")
            append(sourceText.trim())
            if (!linkedModelTitle.isNullOrBlank()) {
                append("\n\nFeatured 3D Asset in the Video: \"$linkedModelTitle\" (include scenes with cameraMotion=\"turntable_3d\" to showcase it).")
            }
            if (!customInstruction.isNullOrBlank()) {
                append("\n\nCustom Style Instructions:\n$customInstruction")
            }
        }

        val jsonString = runWithFallback(primaryStoryboardModel, fallbackStoryboardModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI returned an empty video storyboard.")
        }

        return parseStoryboardJson(jsonString)
    }

    suspend fun generateSeamlessTextureMap(
        prompt: String,
        tileScale: Float = 2.0f
    ): CustomTextureMap {
        val cleanPrompt = prompt.trim()
        val texturePrompt = buildString {
            append("Generate a seamless, tileable 1:1 PBR albedo surface texture map of: ")
            append(cleanPrompt)
            append(". Flat top-down orthographic material texture, even studio diffuse lighting without harsh cast shadows or perspective distortion, rich surface micro-detail, and seamless repeating edges on all four sides.")
        }

        val bitmap = withTimeout(60_000L) {
            val response = textureGenModel.generateContent(texturePrompt)
            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
            imagePart?.image
        } ?: throw IllegalStateException("Firebase AI did not return a texture image.")

        val targetSize = 256
        val scaled = if (bitmap.width == targetSize && bitmap.height == targetSize) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            Bitmap.createScaledBitmap(bitmap, targetSize, targetSize, true)
        }
        val rawPixels = IntArray(targetSize * targetSize)
        scaled.getPixels(rawPixels, 0, targetSize, 0, 0, targetSize, targetSize)

        val seamlessPixels = SeamlessTextureProcessor.applyToroidalSeamlessBlend(
            pixels = rawPixels,
            width = targetSize,
            height = targetSize
        )

        val seamlessBitmap = Bitmap.createBitmap(seamlessPixels, targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val pngOut = ByteArrayOutputStream()
        seamlessBitmap.compress(Bitmap.CompressFormat.PNG, 92, pngOut)

        return CustomTextureMap(
            id = UUID.randomUUID().toString(),
            prompt = cleanPrompt,
            width = targetSize,
            height = targetSize,
            argbPixels = seamlessPixels,
            pngBytes = pngOut.toByteArray(),
            tileScale = tileScale.coerceIn(1f, 6f)
        )
    }

    /**
     * Redraws an existing texture with Firebase AI so it gains real surface
     * micro-detail, then returns it at the requested size. The result is blended
     * across the edges so it still tiles.
     */
    suspend fun upscaleTextureWithAi(
        texture: CustomTextureMap,
        factor: Int
    ): CustomTextureMap {
        if (texture.width < 2 || texture.height < 2 ||
            texture.argbPixels.size != texture.width * texture.height
        ) {
            throw IllegalStateException("This texture has no pixel data to upscale.")
        }
        val targetSide = (maxOf(texture.width, texture.height) * factor)
            .coerceAtMost(TextureUpscaler.MAX_DIMENSION)
        val source = Bitmap.createBitmap(
            texture.argbPixels,
            texture.width,
            texture.height,
            Bitmap.Config.ARGB_8888
        )
        val enhancementPrompt = buildString {
            append("Enhance this seamless tileable PBR albedo surface texture map. ")
            append("Keep the same material, pattern, layout, color palette and 1:1 square framing. ")
            append("Add real fine surface micro-detail that fits the material: ")
            append("grain, pores, scratches, fine fibers, micro-normal ridges and crisp edge highlights. ")
            append("Even diffuse lighting with no perspective. ")
            append("The image must stay seamless: the left edge matches the right edge and the top edge matches the bottom edge. ")
            append("No borders, labels, text, watermarks, new objects or harsh cast shadows.")
        }

        val response = withTimeout(90_000L) {
            textureGenModel.generateContent(
                content {
                    image(scaleBitmapForUpload(source))
                    text(enhancementPrompt)
                }
            )
        }
        val enhanced = response.candidates.firstOrNull()
            ?.content?.parts?.filterIsInstance<ImagePart>()
            ?.firstOrNull()
            ?.image
            ?: throw IllegalStateException("Firebase AI did not return an enhanced texture.")

        val scaled = if (enhanced.width == targetSide && enhanced.height == targetSide) {
            enhanced.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            Bitmap.createScaledBitmap(enhanced, targetSide, targetSide, true)
        }
        val rawPixels = IntArray(targetSide * targetSide)
        scaled.getPixels(rawPixels, 0, targetSide, 0, 0, targetSide, targetSide)
        val seamlessPixels = SeamlessTextureProcessor.applyToroidalSeamlessBlend(
            pixels = rawPixels,
            width = targetSide,
            height = targetSide
        )
        val seamlessBitmap = Bitmap.createBitmap(
            seamlessPixels,
            targetSide,
            targetSide,
            Bitmap.Config.ARGB_8888
        )
        val pngOut = ByteArrayOutputStream()
        seamlessBitmap.compress(Bitmap.CompressFormat.PNG, 92, pngOut)

        return CustomTextureMap(
            id = UUID.randomUUID().toString(),
            prompt = texture.prompt,
            width = targetSide,
            height = targetSide,
            argbPixels = seamlessPixels,
            pngBytes = pngOut.toByteArray(),
            tileScale = texture.tileScale
        )
    }

    private fun parseBlueprintJson(
        jsonString: String,
        category: ModelCategory,
        detailLevel: DetailLevel
    ): ModelBlueprint {
        val root = JSONObject(jsonString)
        val title = root.optString("title", "AI 3D Asset").ifBlank { "AI 3D Asset" }
        val description = root.optString("description", "Generated 3D asset")
        val partsArr = root.optJSONArray("parts") ?: JSONArray()

        val parts = (0 until partsArr.length()).mapNotNull { idx ->
            val obj = partsArr.optJSONObject(idx) ?: return@mapNotNull null
            BlueprintPart(
                name = obj.optString("name", "part_$idx"),
                shape = PrimitiveShape.fromString(obj.optString("shape", "box")),
                position = Vec3(
                    obj.optDouble("px", 0.0).toFloat().coerceIn(-6f, 6f),
                    obj.optDouble("py", 0.5).toFloat().coerceIn(-4f, 8f),
                    obj.optDouble("pz", 0.0).toFloat().coerceIn(-6f, 6f)
                ),
                rotationDeg = Vec3(
                    obj.optDouble("rx", 0.0).toFloat(),
                    obj.optDouble("ry", 0.0).toFloat(),
                    obj.optDouble("rz", 0.0).toFloat()
                ),
                scale = Vec3(
                    obj.optDouble("sx", 0.5).toFloat().coerceIn(0.03f, 5f),
                    obj.optDouble("sy", 0.5).toFloat().coerceIn(0.03f, 5f),
                    obj.optDouble("sz", 0.5).toFloat().coerceIn(0.03f, 5f)
                ),
                colorHex = normalizeHex(obj.optString("colorHex", "#22D3EE")),
                metallic = obj.optDouble("metallic", 0.2).toFloat().coerceIn(0f, 1f),
                roughness = obj.optDouble("roughness", 0.5).toFloat().coerceIn(0.05f, 1f),
                emissive = obj.optBoolean("emissive", false)
            )
        }

        if (parts.isEmpty()) {
            throw IllegalStateException("AI generated zero 3D parts. Please try refining your prompt.")
        }

        return ModelBlueprint(
            title = title,
            description = description,
            category = category.label,
            detailLevel = detailLevel,
            parts = parts
        )
    }

    private fun parseStoryboardJson(jsonString: String): VideoStoryboard {
        val root = JSONObject(jsonString)
        val title = root.optString("title", "PolyForge Reel").ifBlank { "PolyForge Reel" }
        val summary = root.optString("summary", "")
        val arr = root.optJSONArray("scenes") ?: JSONArray()
        val scenes = (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            VideoScene(
                headline = obj.optString("headline", "Scene ${i + 1}"),
                caption = obj.optString("caption", ""),
                durationSec = obj.optDouble("durationSec", 3.0).toFloat().coerceIn(2.0f, 5.0f),
                bgHexStart = normalizeHex(obj.optString("bgHexStart", "#090D16")),
                bgHexEnd = normalizeHex(obj.optString("bgHexEnd", "#1E1B4B")),
                accentHex = normalizeHex(obj.optString("accentHex", "#22D3EE")),
                cameraMotion = obj.optString("cameraMotion", "turntable_3d")
            )
        }
        if (scenes.isEmpty()) {
            throw IllegalStateException("AI returned no storyboard scenes.")
        }
        return VideoStoryboard(title = title, summary = summary, scenes = scenes)
    }

    private fun normalizeHex(raw: String): String {
        val clean = raw.trim().removePrefix("#")
        return if (clean.length == 6 && clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            "#${clean.uppercase()}"
        } else {
            "#22D3EE"
        }
    }

    private fun scaleBitmapForUpload(bitmap: Bitmap): Bitmap {
        val maxDim = 1024
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
        return Bitmap.createScaledBitmap(
            bitmap,
            (w * ratio).toInt().coerceAtLeast(1),
            (h * ratio).toInt().coerceAtLeast(1),
            true
        )
    }
}
