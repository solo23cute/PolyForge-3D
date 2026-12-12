package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiStudioService
import com.example.data.AppDatabase
import com.example.data.CloudModelProject
import com.example.data.CloudUiState
import com.example.data.CustomInstructionEntity
import com.example.data.FirestoreModelRepository
import com.example.data.SavedModelEntity
import com.example.data.SavedVideoEntity
import com.example.data.StudioRepository
import com.example.export.ExportResult
import com.example.export.ModelExporter
import com.example.mesh.BlueprintJsonCodec
import com.example.mesh.LodGeneratorEngine
import com.example.mesh.MeshBuilder
import com.example.mesh.TextureUpscaler
import com.example.mesh.UvUnwrapEngine
import com.example.model.CompiledMesh
import com.example.model.CustomTextureMap
import com.example.model.DetailLevel
import com.example.model.ExportFormat
import com.example.model.LodGenerationConfig
import com.example.model.LodTier
import com.example.model.LodVariant
import com.example.model.ModelBlueprint
import com.example.model.ModelCategory
import com.example.model.ShaderStyle
import com.example.model.SurfaceTexturePattern
import com.example.model.UvUnwrapMethod
import com.example.model.VideoAspectRatio
import com.example.model.VideoStoryboard
import com.example.ui.components.CameraState
import com.example.video.VideoClipEncoder
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "StudioViewModel"

sealed interface ForgeUiState {
    data object Idle : ForgeUiState
    data class Generating(val stageLabel: String) : ForgeUiState
    data class Success(val modelId: Long, val title: String) : ForgeUiState
    data class Error(val message: String) : ForgeUiState
}

sealed interface ExportUiState {
    data object Idle : ExportUiState
    data object Exporting : ExportUiState
    data class Exported(val result: ExportResult) : ExportUiState
    data class Error(val message: String) : ExportUiState
}

sealed interface VideoGenUiState {
    data object Idle : VideoGenUiState
    data class Scripting(val status: String) : VideoGenUiState
    data class Encoding(val progress: Float, val title: String) : VideoGenUiState
    data class Ready(val video: SavedVideoEntity, val storyboard: VideoStoryboard?) : VideoGenUiState
    data class Error(val message: String) : VideoGenUiState
}

sealed interface AiTextureUiState {
    data object Idle : AiTextureUiState
    data class Generating(val prompt: String, val sectionLabel: String) : AiTextureUiState
    data class Success(val textureId: String, val sectionLabel: String) : AiTextureUiState
    data class Error(val message: String) : AiTextureUiState
}

/** Which engine enlarges the texture: the offline resampler or Firebase AI. */
enum class TextureUpscaleMode { OFFLINE, AI }

sealed interface TextureUpscaleUiState {
    data object Idle : TextureUpscaleUiState
    data class Working(
        val textureId: String,
        val factor: Int,
        val sectionLabel: String,
        val mode: TextureUpscaleMode
    ) : TextureUpscaleUiState
    data class Success(
        val textureId: String,
        val width: Int,
        val height: Int,
        val factor: Int,
        val sectionLabel: String,
        /** The section the user chose for this upscale; null means All Sections. */
        val targetPartIndex: Int?,
        val mode: TextureUpscaleMode
    ) : TextureUpscaleUiState
    data class Error(val message: String) : TextureUpscaleUiState
}

class StudioViewModel(
    private val appContext: Context,
    private val firestoreRepository: FirestoreModelRepository,
    @Suppress("unused") private val currentUserId: String
) : ViewModel() {

    private val database = AppDatabase.getInstance(appContext)
    private val repository = StudioRepository(database.studioDao())
    private val aiService = AiStudioService()

    private val cloudIdToUiId = ConcurrentHashMap<String, Long>()
    private val uiIdToCloudId = ConcurrentHashMap<Long, String>()
    private val nextUiId = AtomicLong(1L)

    val cloudModelsState: StateFlow<CloudUiState<List<CloudModelProject>>> =
        firestoreRepository.observeUserModels()
            .map<List<CloudModelProject>, CloudUiState<List<CloudModelProject>>> { projects ->
                CloudUiState.Success(projects)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                emit(CloudUiState.Error(rootError.localizedMessage ?: "Failed to sync 3D models from cloud."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = CloudUiState.Loading
            )

    val savedModels: StateFlow<List<SavedModelEntity>> = cloudModelsState
        .map { state ->
            when (state) {
                is CloudUiState.Success -> state.data.map { project -> project.toSavedModelEntity() }
                else -> emptyList()
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val savedVideos: StateFlow<List<SavedVideoEntity>> = repository.videos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val customInstructions: StateFlow<List<CustomInstructionEntity>> = repository.customInstructions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _forgeState = MutableStateFlow<ForgeUiState>(ForgeUiState.Idle)
    val forgeState: StateFlow<ForgeUiState> = _forgeState.asStateFlow()

    private val _currentBlueprint = MutableStateFlow<ModelBlueprint?>(null)
    val currentBlueprint: StateFlow<ModelBlueprint?> = _currentBlueprint.asStateFlow()

    private val _currentMesh = MutableStateFlow<CompiledMesh?>(null)
    val currentMesh: StateFlow<CompiledMesh?> = _currentMesh.asStateFlow()

    private var currentCloudModelId: String? = null

    private val _cameraState = MutableStateFlow(CameraState())
    val cameraState: StateFlow<CameraState> = _cameraState.asStateFlow()

    private val _exportState = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _videoGenState = MutableStateFlow<VideoGenUiState>(VideoGenUiState.Idle)
    val videoGenState: StateFlow<VideoGenUiState> = _videoGenState.asStateFlow()

    private val _cloudSyncError = MutableStateFlow<String?>(null)
    val cloudSyncError: StateFlow<String?> = _cloudSyncError.asStateFlow()

    private val _aiTextureState = MutableStateFlow<AiTextureUiState>(AiTextureUiState.Idle)
    val aiTextureState: StateFlow<AiTextureUiState> = _aiTextureState.asStateFlow()

    private val _generatedTextures = MutableStateFlow<List<CustomTextureMap>>(emptyList())
    val generatedTextures: StateFlow<List<CustomTextureMap>> = _generatedTextures.asStateFlow()

    private val _textureUpscaleState = MutableStateFlow<TextureUpscaleUiState>(TextureUpscaleUiState.Idle)
    val textureUpscaleState: StateFlow<TextureUpscaleUiState> = _textureUpscaleState.asStateFlow()

    private var lodSourceMesh: CompiledMesh? = null

    private val _lodVariants = MutableStateFlow<List<LodVariant>>(emptyList())
    val lodVariants: StateFlow<List<LodVariant>> = _lodVariants.asStateFlow()

    private val _activeLodTier = MutableStateFlow(LodTier.LOD0)
    val activeLodTier: StateFlow<LodTier> = _activeLodTier.asStateFlow()

    private val _lodConfig = MutableStateFlow(LodGenerationConfig())
    val lodConfig: StateFlow<LodGenerationConfig> = _lodConfig.asStateFlow()

    private val _isGeneratingLod = MutableStateFlow(false)
    val isGeneratingLod: StateFlow<Boolean> = _isGeneratingLod.asStateFlow()

    private val _customLodRatio = MutableStateFlow<Float?>(null)
    val customLodRatio: StateFlow<Float?> = _customLodRatio.asStateFlow()

    private val _navigateToViewerEvent = MutableStateFlow(false)
    val navigateToViewerEvent: StateFlow<Boolean> = _navigateToViewerEvent.asStateFlow()

    init {
        seedDefaultInstructionPresetsIfEmpty()
        migrateLegacyLocalModelsToCloud()
    }

    private fun uiIdForCloudId(cloudId: String): Long {
        val existing = cloudIdToUiId[cloudId]
        if (existing != null) return existing
        val created = nextUiId.getAndIncrement()
        val prev = cloudIdToUiId.putIfAbsent(cloudId, created)
        val finalId = prev ?: created
        uiIdToCloudId[finalId] = cloudId
        return finalId
    }

    private fun CloudModelProject.toSavedModelEntity(): SavedModelEntity {
        val bp = toModelBlueprint()
        val json = BlueprintJsonCodec.toJson(bp)
        val uiId = uiIdForCloudId(id)
        val detailLabel = enumValues<DetailLevel>()
            .firstOrNull { it.name == detailLevel }?.label ?: DetailLevel.STYLIZED.label
        val timestampMs = (updatedAt ?: createdAt)?.toDate()?.time ?: System.currentTimeMillis()
        return SavedModelEntity(
            id = uiId,
            title = title,
            prompt = prompt,
            category = category,
            detailLevel = detailLabel,
            blueprintJson = json,
            vertexCount = vertexCount.toInt(),
            triangleCount = triangleCount.toInt(),
            partCount = partCount.toInt(),
            primaryColorHex = primaryColorHex,
            createdAt = timestampMs
        )
    }

    private fun seedDefaultInstructionPresetsIfEmpty() {
        viewModelScope.launch {
            val existing = repository.customInstructions.first()
            if (existing.isEmpty()) {
                repository.saveCustomInstruction(
                    CustomInstructionEntity(
                        name = "Unity URP Low-Poly",
                        instructionText = "Optimize for Unity URP mobile games: crisp faceted silhouettes, clean 12-16 part hierarchy, bold flat color blocking, subtle metallic trim.",
                        isActive = false
                    )
                )
                repository.saveCustomInstruction(
                    CustomInstructionEntity(
                        name = "Sci-Fi Hard Surface",
                        instructionText = "Use angular hard-surface armor plating, dark gunmetal chassis (#1E293B), brushed titanium (#94A3B8), and glowing cyan (#22D3EE) emissive energy vents.",
                        isActive = false
                    )
                )
                repository.saveCustomInstruction(
                    CustomInstructionEntity(
                        name = "Cozy Stylized Diorama",
                        instructionText = "Warm pastel and earthy organic colors, rounded capsule and sphere proportions, friendly readable game-ready silhouette.",
                        isActive = false
                    )
                )
            }
        }
    }

    private fun migrateLegacyLocalModelsToCloud() {
        viewModelScope.launch {
            try {
                val localModels = repository.models.first()
                for (local in localModels) {
                    val blueprint = withContext(Dispatchers.Default) {
                        BlueprintJsonCodec.fromJson(local.blueprintJson)
                    }
                    val detail = DetailLevel.entries.firstOrNull {
                        it.label.equals(local.detailLevel, ignoreCase = true) ||
                            it.name.equals(local.detailLevel, ignoreCase = true)
                    } ?: DetailLevel.STYLIZED
                    val res = firestoreRepository.createModel(
                        blueprint = blueprint,
                        prompt = local.prompt,
                        category = local.category,
                        detailLevel = detail,
                        vertexCount = local.vertexCount,
                        triangleCount = local.triangleCount
                    )
                    if (res.isSuccess) {
                        repository.deleteModel(local.id)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Legacy local model migration skipped or partial: ${e.message}")
            }
        }
    }

    fun clearCloudSyncError() {
        _cloudSyncError.value = null
    }

    fun consumeNavigateToViewer() {
        _navigateToViewerEvent.value = false
    }

    fun resetForgeState() {
        _forgeState.value = ForgeUiState.Idle
    }

    fun clearExportState() {
        _exportState.value = ExportUiState.Idle
    }

    fun updateCamera(newState: CameraState) {
        _cameraState.value = newState
    }

    fun resetCamera() {
        _cameraState.value = CameraState()
    }

    fun forgeModel(
        prompt: String,
        category: ModelCategory,
        detailLevel: DetailLevel,
        referenceBitmap: Bitmap?,
        openViewerOnDone: Boolean = true
    ) {
        if (prompt.isBlank() && referenceBitmap == null) {
            _forgeState.value = ForgeUiState.Error("Enter a prompt or pick a reference image first.")
            return
        }

        viewModelScope.launch {
            _forgeState.value = ForgeUiState.Generating("Synthesizing 3D geometry with Gemini...")
            try {
                val activeInstruction = customInstructions.value
                    .firstOrNull { it.isActive }
                    ?.instructionText

                val blueprint = aiService.generateModelBlueprint(
                    prompt = prompt.trim(),
                    category = category,
                    detailLevel = detailLevel,
                    referenceBitmap = referenceBitmap,
                    customInstruction = activeInstruction
                )

                _forgeState.value = ForgeUiState.Generating("Compiling 3D mesh & syncing to cloud...")
                val mesh = withContext(Dispatchers.Default) {
                    MeshBuilder.compile(blueprint)
                }

                val cloudResult = firestoreRepository.createModel(
                    blueprint = blueprint,
                    prompt = prompt.trim().ifBlank { "Image-to-3D Reference" },
                    category = category.label,
                    detailLevel = detailLevel,
                    vertexCount = mesh.vertexCount,
                    triangleCount = mesh.triangleCount
                )

                val cloudId = cloudResult.getOrNull()
                if (cloudResult.isFailure) {
                    _cloudSyncError.value = cloudResult.exceptionOrNull()?.localizedMessage
                        ?: "Model created locally but failed to sync to cloud."
                }
                val uiId = if (cloudId != null) {
                    currentCloudModelId = cloudId
                    uiIdForCloudId(cloudId)
                } else {
                    currentCloudModelId = null
                    0L
                }

                _currentBlueprint.value = blueprint
                _currentMesh.value = mesh
                resetLodState(mesh)
                _cameraState.value = CameraState()
                _exportState.value = ExportUiState.Idle
                _forgeState.value = ForgeUiState.Success(uiId, blueprint.title)
                if (openViewerOnDone) {
                    _navigateToViewerEvent.value = true
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "3D model generation timed out", e)
                _forgeState.value = ForgeUiState.Error("3D generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "3D model generation failed", e)
                _forgeState.value = ForgeUiState.Error(
                    e.localizedMessage ?: "Failed to generate 3D model."
                )
            }
        }
    }

    fun loadSavedModel(entity: SavedModelEntity, openViewer: Boolean = true) {
        viewModelScope.launch {
            try {
                val blueprint = withContext(Dispatchers.Default) {
                    BlueprintJsonCodec.fromJson(entity.blueprintJson)
                }
                val mesh = withContext(Dispatchers.Default) {
                    MeshBuilder.compile(blueprint)
                }
                currentCloudModelId = uiIdToCloudId[entity.id]
                _currentBlueprint.value = blueprint
                _currentMesh.value = mesh
                resetLodState(mesh)
                _cameraState.value = CameraState()
                _exportState.value = ExportUiState.Idle
                if (openViewer) {
                    _navigateToViewerEvent.value = true
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load saved 3D model", e)
                _forgeState.value = ForgeUiState.Error("Failed to open saved model: ${e.localizedMessage}")
            }
        }
    }

    fun deleteSavedModel(entity: SavedModelEntity) {
        val cloudId = uiIdToCloudId[entity.id] ?: return
        viewModelScope.launch {
            val res = firestoreRepository.deleteModel(cloudId)
            if (res.isFailure) {
                _cloudSyncError.value = res.exceptionOrNull()?.localizedMessage
                    ?: "Failed to delete model from cloud."
            } else if (currentCloudModelId == cloudId) {
                currentCloudModelId = null
            }
        }
    }

    fun applyMaterialCustomization(
        targetPartIndex: Int?,
        shaderStyle: ShaderStyle? = null,
        texturePattern: SurfaceTexturePattern? = null,
        metallic: Float? = null,
        roughness: Float? = null,
        colorHex: String? = null,
        emissive: Boolean? = null,
        persistToDb: Boolean = false
    ) {
        val bp = _currentBlueprint.value ?: return
        val mesh = _currentMesh.value ?: return

        val updatedParts = bp.parts.mapIndexed { idx, part ->
            if (targetPartIndex == null || targetPartIndex == idx) {
                part.copy(
                    shaderStyle = shaderStyle ?: part.shaderStyle,
                    texturePattern = texturePattern ?: part.texturePattern,
                    metallic = (metallic ?: part.metallic).coerceIn(0f, 1f),
                    roughness = (roughness ?: part.roughness).coerceIn(0.05f, 1f),
                    colorHex = colorHex ?: part.colorHex,
                    emissive = emissive ?: part.emissive
                )
            } else {
                part
            }
        }
        val updatedBlueprint = bp.copy(parts = updatedParts)

        val updatedMaterials = mesh.materials.mapIndexed { idx, mat ->
            val part = updatedParts.getOrNull(idx) ?: return@mapIndexed mat
            val argb = MeshBuilder.parseColorHex(part.colorHex)
            mat.copy(
                colorArgb = argb,
                r = ((argb ushr 16) and 0xFF) / 255f,
                g = ((argb ushr 8) and 0xFF) / 255f,
                b = (argb and 0xFF) / 255f,
                metallic = part.metallic,
                roughness = part.roughness,
                emissive = part.emissive,
                shaderStyle = part.shaderStyle,
                texturePattern = part.texturePattern
            )
        }

        _currentBlueprint.value = updatedBlueprint
        _currentMesh.value = mesh.copy(materials = updatedMaterials)

        if (persistToDb) {
            val cloudId = currentCloudModelId ?: return
            viewModelScope.launch {
                val res = firestoreRepository.updateModelMaterials(cloudId, updatedBlueprint)
                if (res.isFailure) {
                    _cloudSyncError.value = res.exceptionOrNull()?.localizedMessage
                        ?: "Failed to sync material edits to cloud."
                }
            }
        }
    }

    fun paintMeshVertices(
        hitWeights: Map<Int, Float>,
        brushArgb: Int,
        isEraser: Boolean
    ) {
        val mesh = _currentMesh.value ?: return
        val painted = UvUnwrapEngine.paintVertices(
            mesh = mesh,
            hitWeights = hitWeights,
            brushArgb = brushArgb,
            isEraser = isEraser
        )
        _currentMesh.value = painted
    }

    fun fillMeshVertexColor(partIndex: Int?, brushArgb: Int?) {
        val mesh = _currentMesh.value ?: return
        _currentMesh.value = UvUnwrapEngine.fillVertexColors(
            mesh = mesh,
            partIndex = partIndex,
            brushArgb = brushArgb
        )
    }

    fun unwrapMeshUvs(method: UvUnwrapMethod) {
        val mesh = _currentMesh.value ?: return
        viewModelScope.launch {
            val unwrapped = withContext(Dispatchers.Default) {
                UvUnwrapEngine.unwrap(mesh = mesh, method = method)
            }
            _currentMesh.value = unwrapped
            if (_activeLodTier.value == LodTier.LOD0 && _customLodRatio.value == null) {
                lodSourceMesh = unwrapped
            }
        }
    }

    private fun resetLodState(sourceMesh: CompiledMesh?) {
        lodSourceMesh = sourceMesh
        _lodVariants.value = emptyList()
        _activeLodTier.value = LodTier.LOD0
        _customLodRatio.value = null
        _isGeneratingLod.value = false
    }

    fun updateLodConfig(newConfig: LodGenerationConfig) {
        _lodConfig.value = newConfig
    }

    fun generateLodChain(config: LodGenerationConfig = _lodConfig.value) {
        val current = _currentMesh.value ?: return
        val source = if (_activeLodTier.value == LodTier.LOD0 && _customLodRatio.value == null) {
            current.also { lodSourceMesh = it }
        } else {
            val base = lodSourceMesh ?: current
            // Keep latest material & custom texture edits synced onto source LOD0
            if (base.materials.size == current.materials.size) {
                base.copy(materials = current.materials).also { lodSourceMesh = it }
            } else {
                base
            }
        }
        _lodConfig.value = config

        viewModelScope.launch {
            _isGeneratingLod.value = true
            try {
                val variants = withContext(Dispatchers.Default) {
                    LodGeneratorEngine.generateLodChain(source, config)
                }
                _lodVariants.value = variants
                val targetTier = if (_activeLodTier.value == LodTier.LOD0) LodTier.LOD2 else _activeLodTier.value
                val matched = variants.firstOrNull { it.tier == targetTier }
                if (matched != null) {
                    _activeLodTier.value = matched.tier
                    _customLodRatio.value = null
                    _currentMesh.value = matched.mesh
                }
            } finally {
                _isGeneratingLod.value = false
            }
        }
    }

    fun selectLodTier(tier: LodTier) {
        val variant = _lodVariants.value.firstOrNull { it.tier == tier } ?: return
        val currentMats = _currentMesh.value?.materials
        val syncedMesh = if (currentMats != null && currentMats.size == variant.mesh.materials.size) {
            variant.mesh.copy(materials = currentMats)
        } else {
            variant.mesh
        }
        _activeLodTier.value = tier
        _customLodRatio.value = null
        _currentMesh.value = syncedMesh
    }

    fun applyCustomLodRatio(ratio: Float, config: LodGenerationConfig = _lodConfig.value) {
        val current = _currentMesh.value ?: return
        val base = lodSourceMesh ?: current.also { lodSourceMesh = it }
        val source = if (base.materials.size == current.materials.size) {
            base.copy(materials = current.materials)
        } else {
            base
        }
        val clamped = ratio.coerceIn(0.10f, 1.0f)
        _lodConfig.value = config.copy(customRatio = clamped)

        viewModelScope.launch {
            _isGeneratingLod.value = true
            try {
                val decimated = withContext(Dispatchers.Default) {
                    LodGeneratorEngine.decimateMesh(source, clamped, _lodConfig.value)
                }
                _customLodRatio.value = clamped
                _activeLodTier.value = LodTier.LOD0
                _currentMesh.value = decimated
            } finally {
                _isGeneratingLod.value = false
            }
        }
    }

    fun exportLodPackToDownloads() {
        val mesh = _currentMesh.value ?: return
        val source = lodSourceMesh ?: mesh
        viewModelScope.launch {
            _exportState.value = ExportUiState.Exporting
            try {
                val variants = lodVariantsForExport()
                val result = withContext(Dispatchers.IO) {
                    ModelExporter.saveLodChainToDownloads(appContext, variants, source.title)
                }
                _exportState.value = ExportUiState.Exported(result)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export LOD pack", e)
                _exportState.value = ExportUiState.Error(e.localizedMessage ?: "LOD export failed.")
            }
        }
    }

    /** LOD tiers that carry the current material edits (textures, colors) into the export. */
    private suspend fun lodVariantsForExport(): List<LodVariant> {
        val current = _currentMesh.value ?: return emptyList()
        val source = lodSourceMesh ?: current
        val base = _lodVariants.value.ifEmpty {
            withContext(Dispatchers.Default) {
                LodGeneratorEngine.generateLodChain(source, _lodConfig.value)
            }.also { _lodVariants.value = it }
        }
        val materials = current.materials
        return base.map { variant ->
            if (variant.mesh.materials.size == materials.size) {
                variant.copy(mesh = variant.mesh.copy(materials = materials))
            } else {
                variant
            }
        }
    }

    fun dismissAiTextureError() {
        if (_aiTextureState.value is AiTextureUiState.Error) {
            _aiTextureState.value = AiTextureUiState.Idle
        }
    }

    fun generateAiTexture(
        prompt: String,
        targetPartIndex: Int?,
        tileScale: Float = 2.0f
    ) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank()) {
            _aiTextureState.value = AiTextureUiState.Error("Enter a material or texture description first.")
            return
        }
        val mesh = _currentMesh.value ?: run {
            _aiTextureState.value = AiTextureUiState.Error("Load or generate a 3D model first.")
            return
        }
        val sectionLabel = targetPartIndex?.let { idx ->
            mesh.groups.getOrNull(idx)?.name
        } ?: "All Sections"

        viewModelScope.launch {
            _aiTextureState.value = AiTextureUiState.Generating(cleanPrompt, sectionLabel)
            try {
                val texture = withContext(Dispatchers.IO) {
                    aiService.generateSeamlessTextureMap(cleanPrompt, tileScale)
                }
                _generatedTextures.value = listOf(texture) + _generatedTextures.value.take(11)
                applyCustomTextureToSection(texture, targetPartIndex)
                _aiTextureState.value = AiTextureUiState.Success(texture.id, sectionLabel)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI texture generation timed out", e)
                _aiTextureState.value = AiTextureUiState.Error("Texture generation timed out after 60 seconds. Please try again.")
            } catch (e: QuotaExceededException) {
                Log.e(TAG, "AI texture quota exceeded", e)
                _aiTextureState.value = AiTextureUiState.Error("Firebase AI quota or rate limit exceeded. Please try again later.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI texture generation failed", e)
                _aiTextureState.value = AiTextureUiState.Error(
                    e.localizedMessage ?: "Failed to generate texture via Firebase AI."
                )
            }
        }
    }

    fun applyCustomTextureToSection(
        texture: CustomTextureMap,
        targetPartIndex: Int?
    ) {
        val mesh = _currentMesh.value ?: return
        val targetMatIdx = targetPartIndex?.let { idx ->
            mesh.groups.getOrNull(idx)?.materialIndex
        }
        val updatedMaterials = mesh.materials.mapIndexed { mIdx, mat ->
            if (targetMatIdx == null || targetMatIdx == mIdx) {
                mat.copy(customTexture = texture)
            } else {
                mat
            }
        }
        _currentMesh.value = mesh.copy(materials = updatedMaterials)
    }

    fun upscaleTexture(
        texture: CustomTextureMap,
        factor: Int,
        targetPartIndex: Int?,
        mode: TextureUpscaleMode = TextureUpscaleMode.OFFLINE
    ) {
        if (_textureUpscaleState.value is TextureUpscaleUiState.Working) return
        val mesh = _currentMesh.value ?: run {
            _textureUpscaleState.value = TextureUpscaleUiState.Error("Load or generate a 3D model first.")
            return
        }
        val sectionLabel = targetPartIndex?.let { idx -> mesh.groups.getOrNull(idx)?.name }
            ?: "All Sections"

        viewModelScope.launch {
            _textureUpscaleState.value = TextureUpscaleUiState.Working(
                texture.id,
                factor,
                sectionLabel,
                mode
            )
            try {
                val upscaled = when (mode) {
                    TextureUpscaleMode.OFFLINE -> withContext(Dispatchers.Default) {
                        TextureUpscaler.upscale(texture, factor)
                    }
                    TextureUpscaleMode.AI -> aiService.upscaleTextureWithAi(texture, factor)
                }
                if (mode == TextureUpscaleMode.OFFLINE &&
                    upscaled.width == texture.width && upscaled.height == texture.height
                ) {
                    _textureUpscaleState.value = TextureUpscaleUiState.Error(
                        "This texture is already at the maximum ${TextureUpscaler.MAX_DIMENSION}px size."
                    )
                    return@launch
                }
                val appliedFactor = if (texture.width > 0) {
                    (upscaled.width / texture.width).coerceAtLeast(1)
                } else {
                    factor
                }
                val pngBytes = withContext(Dispatchers.IO) { encodePng(upscaled) }
                val finished = upscaled.copy(pngBytes = pngBytes)
                _generatedTextures.value = (listOf(finished) + _generatedTextures.value).take(12)
                if (targetPartIndex != null) {
                    applyCustomTextureToSection(finished, targetPartIndex)
                } else {
                    // "All Sections" replaces every section that uses this texture,
                    // never the other sections' textures.
                    val current = _currentMesh.value
                    if (current != null) {
                        val updated = current.materials.map { mat ->
                            if (mat.customTexture?.id == texture.id) {
                                mat.copy(customTexture = finished)
                            } else {
                                mat
                            }
                        }
                        _currentMesh.value = current.copy(materials = updated)
                    }
                }
                _textureUpscaleState.value = TextureUpscaleUiState.Success(
                    textureId = finished.id,
                    width = finished.width,
                    height = finished.height,
                    factor = appliedFactor,
                    sectionLabel = sectionLabel,
                    targetPartIndex = targetPartIndex,
                    mode = mode
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Texture upscale failed", e)
                _textureUpscaleState.value = TextureUpscaleUiState.Error(
                    e.localizedMessage ?: "Texture upscale failed."
                )
            }
        }
    }

    fun dismissTextureUpscaleState() {
        if (_textureUpscaleState.value !is TextureUpscaleUiState.Working) {
            _textureUpscaleState.value = TextureUpscaleUiState.Idle
        }
    }

    private fun encodePng(texture: CustomTextureMap): ByteArray? {
        if (texture.argbPixels.size != texture.width * texture.height) return null
        return try {
            val bitmap = Bitmap.createBitmap(
                texture.argbPixels,
                texture.width,
                texture.height,
                Bitmap.Config.ARGB_8888
            )
            val out = java.io.ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
            bitmap.recycle()
            out.toByteArray()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to encode upscaled texture PNG", e)
            null
        }
    }

    fun updateSectionTextureTileScale(
        targetPartIndex: Int?,
        tileScale: Float
    ) {
        val mesh = _currentMesh.value ?: return
        val clamped = tileScale.coerceIn(1.0f, 6.0f)
        val targetMatIdx = targetPartIndex?.let { idx ->
            mesh.groups.getOrNull(idx)?.materialIndex
        }
        val updatedMaterials = mesh.materials.mapIndexed { mIdx, mat ->
            val tex = mat.customTexture
            if (tex != null && (targetMatIdx == null || targetMatIdx == mIdx)) {
                mat.copy(customTexture = tex.copy(tileScale = clamped))
            } else {
                mat
            }
        }
        _currentMesh.value = mesh.copy(materials = updatedMaterials)
    }

    fun clearCustomTextureForSection(targetPartIndex: Int?) {
        val mesh = _currentMesh.value ?: return
        val targetMatIdx = targetPartIndex?.let { idx ->
            mesh.groups.getOrNull(idx)?.materialIndex
        }
        val updatedMaterials = mesh.materials.mapIndexed { mIdx, mat ->
            if (targetMatIdx == null || targetMatIdx == mIdx) {
                mat.copy(customTexture = null)
            } else {
                mat
            }
        }
        _currentMesh.value = mesh.copy(materials = updatedMaterials)
    }

    fun exportCurrentModelToDownloads(format: ExportFormat) {
        // The LOD pack must come from the LOD tool's own state so that the ZIP
        // matches the generated tiers and always starts from the full-detail LOD0.
        if (format == ExportFormat.LOD_BUNDLE) {
            exportLodPackToDownloads()
            return
        }
        val mesh = _currentMesh.value ?: run {
            _exportState.value = ExportUiState.Error("No 3D model loaded in viewport.")
            return
        }
        viewModelScope.launch {
            _exportState.value = ExportUiState.Exporting
            try {
                val result = withContext(Dispatchers.IO) {
                    ModelExporter.saveToDownloads(appContext, mesh, format)
                }
                _exportState.value = ExportUiState.Exported(result)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export ${format.extension}", e)
                _exportState.value = ExportUiState.Error(
                    e.localizedMessage ?: "Export failed."
                )
            }
        }
    }

    fun exportCurrentModelToUri(uri: Uri, format: ExportFormat) {
        val mesh = _currentMesh.value ?: return
        viewModelScope.launch {
            _exportState.value = ExportUiState.Exporting
            try {
                if (format == ExportFormat.LOD_BUNDLE) {
                    val title = (lodSourceMesh ?: mesh).title
                    val variants = lodVariantsForExport()
                    val bytesWritten = withContext(Dispatchers.IO) {
                        ModelExporter.writeLodPackToUri(appContext, uri, variants, title)
                    }
                    val cacheRes = withContext(Dispatchers.IO) {
                        ModelExporter.saveLodChainToDownloads(appContext, variants, title)
                    }
                    _exportState.value = ExportUiState.Exported(
                        cacheRes.copy(
                            fileName = ModelExporter.buildFileName(title, format),
                            displayLocation = "Saved to chosen document",
                            byteSize = bytesWritten
                        )
                    )
                    return@launch
                }
                val bytesWritten = withContext(Dispatchers.IO) {
                    ModelExporter.writeToUri(appContext, uri, mesh, format)
                }
                val fileName = ModelExporter.buildFileName(mesh.title, format)
                val cacheRes = withContext(Dispatchers.IO) {
                    ModelExporter.saveToDownloads(appContext, mesh, format)
                }
                _exportState.value = ExportUiState.Exported(
                    cacheRes.copy(
                        fileName = fileName,
                        displayLocation = "Saved to chosen document",
                        byteSize = bytesWritten
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "Save-as export failed", e)
                _exportState.value = ExportUiState.Error(e.localizedMessage ?: "Failed to save file.")
            }
        }
    }

    fun generateVideoClip(
        sourceText: String,
        aspectRatio: VideoAspectRatio,
        attachedModel: SavedModelEntity?
    ) {
        if (sourceText.isBlank()) {
            _videoGenState.value = VideoGenUiState.Error("Paste a blog post, script, or product description first.")
            return
        }

        viewModelScope.launch {
            _videoGenState.value = VideoGenUiState.Scripting("Directing scenes from your script...")
            try {
                val activeInstruction = customInstructions.value
                    .firstOrNull { it.isActive }
                    ?.instructionText

                val storyboard = aiService.generateVideoStoryboard(
                    sourceText = sourceText,
                    linkedModelTitle = attachedModel?.title,
                    customInstruction = activeInstruction
                )

                val compiledMesh = if (attachedModel != null) {
                    withContext(Dispatchers.Default) {
                        MeshBuilder.compile(BlueprintJsonCodec.fromJson(attachedModel.blueprintJson))
                    }
                } else {
                    null
                }

                _videoGenState.value = VideoGenUiState.Encoding(0.02f, storyboard.title)
                val mp4File = VideoClipEncoder.encodeStoryboardToMp4(
                    context = appContext,
                    storyboard = storyboard,
                    aspectRatio = aspectRatio,
                    mesh = compiledMesh,
                    onProgress = { progress ->
                        _videoGenState.value = VideoGenUiState.Encoding(progress, storyboard.title)
                    }
                )

                val totalDur = storyboard.scenes.sumOf { it.durationSec.toDouble() }.toFloat()
                val entity = SavedVideoEntity(
                    title = storyboard.title,
                    sourceText = sourceText.trim().take(240),
                    aspectRatio = aspectRatio.label,
                    durationSec = totalDur,
                    filePath = mp4File.absolutePath,
                    linkedModelTitle = attachedModel?.title
                )
                val id = repository.saveVideo(entity)
                _videoGenState.value = VideoGenUiState.Ready(entity.copy(id = id), storyboard)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Video generation timed out", e)
                _videoGenState.value = VideoGenUiState.Error("Video scripting timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video generation failed", e)
                _videoGenState.value = VideoGenUiState.Error(
                    e.localizedMessage ?: "Failed to create video clip."
                )
            }
        }
    }

    fun selectSavedVideo(video: SavedVideoEntity) {
        _videoGenState.value = VideoGenUiState.Ready(video, null)
    }

    fun deleteSavedVideo(video: SavedVideoEntity) {
        viewModelScope.launch {
            repository.deleteVideo(video.id)
        }
    }

    fun saveCustomInstruction(name: String, instructionText: String, activateImmediately: Boolean) {
        if (name.isBlank() || instructionText.isBlank()) return
        viewModelScope.launch {
            val id = repository.saveCustomInstruction(
                CustomInstructionEntity(
                    name = name.trim(),
                    instructionText = instructionText.trim(),
                    isActive = false
                )
            )
            if (activateImmediately) {
                repository.activateCustomInstruction(id)
            }
        }
    }

    fun toggleCustomInstruction(entity: CustomInstructionEntity) {
        viewModelScope.launch {
            if (entity.isActive) {
                repository.deactivateAllCustomInstructions()
            } else {
                repository.activateCustomInstruction(entity.id)
            }
        }
    }

    fun deleteCustomInstruction(entity: CustomInstructionEntity) {
        viewModelScope.launch {
            repository.deleteCustomInstruction(entity.id)
        }
    }
}
