package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.FormatColorReset
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Texture
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.export.ModelExporter
import com.example.mesh.AutoRigEngine
import com.example.mesh.MeshBuilder
import com.example.mesh.PhysicsActionType
import com.example.mesh.PhysicsConfig
import com.example.mesh.PhysicsTelemetry
import com.example.mesh.SkeletonAnimationClip
import com.example.model.CompiledMesh
import com.example.model.CustomTextureMap
import com.example.model.ExportFormat
import com.example.model.LodGenerationConfig
import com.example.model.LodTier
import com.example.model.LodVariant
import com.example.model.MaterialPreset
import com.example.model.ModelBlueprint
import com.example.model.ShaderStyle
import com.example.model.SurfaceTexturePattern
import com.example.model.UvUnwrapMethod
import com.example.model.ViewportRenderMode
import com.example.ui.components.AiTextureGeneratorPanel
import com.example.ui.components.CameraState
import com.example.ui.components.EnvironmentReflectionPreset
import com.example.ui.components.Interactive3DViewport
import com.example.ui.components.LightingSettings
import com.example.ui.components.LodGeneratorPanel
import com.example.ui.components.PhysicsSandboxPanel
import com.example.ui.components.ViewportRenderStats
import com.example.ui.theme.AmberTertiary
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSuccess
import com.example.viewmodel.AiTextureUiState
import com.example.viewmodel.ExportUiState
import com.example.viewmodel.SkinVariantUiState
import com.example.viewmodel.TextureUpscaleMode
import com.example.viewmodel.TextureUpscaleUiState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(
    mesh: CompiledMesh?,
    blueprint: ModelBlueprint?,
    cameraState: CameraState,
    exportState: ExportUiState,
    onCameraChange: (CameraState) -> Unit,
    onResetCamera: () -> Unit,
    onExportDownloads: (ExportFormat) -> Unit,
    onExportCustomUri: (android.net.Uri, ExportFormat) -> Unit,
    onClearExportState: () -> Unit,
    onGoToForge: () -> Unit,
    onMakeVideoFromModel: () -> Unit,
    onApplyMaterial: (
        targetPartIndex: Int?,
        shaderStyle: ShaderStyle?,
        texturePattern: SurfaceTexturePattern?,
        metallic: Float?,
        roughness: Float?,
        colorHex: String?,
        emissive: Boolean?,
        persistToDb: Boolean
    ) -> Unit,
    onPaintVertices: (hitWeights: Map<Int, Float>, brushArgb: Int, isEraser: Boolean) -> Unit = { _, _, _ -> },
    onFillVertexColor: (partIndex: Int?, brushArgb: Int?) -> Unit = { _, _ -> },
    onAutoUnwrapUvs: (UvUnwrapMethod) -> Unit = {},
    aiTextureState: AiTextureUiState = AiTextureUiState.Idle,
    generatedTextures: List<CustomTextureMap> = emptyList(),
    onGenerateAiTexture: (prompt: String, targetPartIndex: Int?, tileScale: Float) -> Unit = { _, _, _ -> },
    onApplyCustomTexture: (CustomTextureMap, Int?) -> Unit = { _, _ -> },
    onUpdateTextureTileScale: (Int?, Float) -> Unit = { _, _ -> },
    onClearSectionTexture: (Int?) -> Unit = {},
    onDismissAiTextureError: () -> Unit = {},
    textureUpscaleState: TextureUpscaleUiState = TextureUpscaleUiState.Idle,
    onUpscaleTexture: (com.example.model.CustomTextureMap, Int, Int?, TextureUpscaleMode) -> Unit =
        { _, _, _, _ -> },
    onDismissTextureUpscaleState: () -> Unit = {},
    skinVariantState: SkinVariantUiState = SkinVariantUiState.Idle,
    onMakeSkinVariants: (com.example.model.CustomTextureMap) -> Unit = {},
    onDismissSkinVariantState: () -> Unit = {},
    lodVariants: List<LodVariant> = emptyList(),
    activeLodTier: LodTier = LodTier.LOD0,
    customLodRatio: Float? = null,
    lodConfig: LodGenerationConfig = LodGenerationConfig(),
    isGeneratingLod: Boolean = false,
    onUpdateLodConfig: (LodGenerationConfig) -> Unit = {},
    onGenerateLodChain: (LodGenerationConfig) -> Unit = {},
    onSelectLodTier: (LodTier) -> Unit = {},
    onApplyCustomLodRatio: (Float) -> Unit = {},
    onExportLodPack: () -> Unit = {},
    onOpenArViewer: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var renderMode by rememberSaveable { mutableStateOf(ViewportRenderMode.SHADED) }
    var isTurntable by rememberSaveable { mutableStateOf(true) }
    var isPanMode by rememberSaveable { mutableStateOf(false) }
    var showGrid by rememberSaveable { mutableStateOf(true) }
    var showAxes by rememberSaveable { mutableStateOf(true) }
    var showStatsOverlay by rememberSaveable { mutableStateOf(true) }
    var isStatsExpanded by rememberSaveable { mutableStateOf(true) }
    var showMaterialPanel by rememberSaveable { mutableStateOf(true) }
    var showAiTexturePanel by rememberSaveable { mutableStateOf(false) }
    var showLodPanel by rememberSaveable { mutableStateOf(false) }
    var showPaintUvPanel by rememberSaveable { mutableStateOf(false) }
    var showPhysicsPanel by rememberSaveable { mutableStateOf(false) }
    var showLightingPanel by rememberSaveable { mutableStateOf(false) }
    var showRigPanel by rememberSaveable { mutableStateOf(false) }
    var physicsConfig by remember { mutableStateOf(PhysicsConfig()) }
    var physicsActionSignal by remember { mutableIntStateOf(0) }
    var physicsActionType by remember { mutableStateOf(PhysicsActionType.NONE) }
    var physicsTelemetry by remember { mutableStateOf(PhysicsTelemetry()) }
    var isPaintMode by rememberSaveable { mutableStateOf(false) }
    var isBrushEraser by rememberSaveable { mutableStateOf(false) }
    var brushColorHex by rememberSaveable { mutableStateOf("#22D3EE") }
    var brushRadiusDp by rememberSaveable { mutableFloatStateOf(36f) }
    var brushStrength by rememberSaveable { mutableFloatStateOf(0.80f) }
    var selectedUvMethodName by rememberSaveable { mutableStateOf(UvUnwrapMethod.SMART_ATLAS.name) }
    var isRigged by rememberSaveable(mesh?.title) { mutableStateOf(false) }
    var animClipName by rememberSaveable(mesh?.title) { mutableStateOf(SkeletonAnimationClip.REST.name) }
    var isAnimPlaying by rememberSaveable(mesh?.title) { mutableStateOf(true) }
    var animSpeed by rememberSaveable(mesh?.title) { mutableFloatStateOf(1.0f) }
    var showSkeletonOverlay by rememberSaveable(mesh?.title) { mutableStateOf(true) }
    var lightIntensity by rememberSaveable { mutableFloatStateOf(1.0f) }
    var shadowStrength by rememberSaveable { mutableFloatStateOf(0.65f) }
    var environmentReflection by rememberSaveable { mutableFloatStateOf(0.60f) }
    var lightAzimuthDeg by rememberSaveable { mutableFloatStateOf(38f) }
    var lightElevationDeg by rememberSaveable { mutableFloatStateOf(48f) }
    var envPresetName by rememberSaveable { mutableStateOf(EnvironmentReflectionPreset.STUDIO_SOFTBOX.name) }
    var selectedPartIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var showExportSheet by remember { mutableStateOf(false) }
    var pendingSafFormat by remember { mutableStateOf(ExportFormat.OBJ) }
    val brushArgb = remember(brushColorHex) { MeshBuilder.parseColorHex(brushColorHex) }
    val selectedUvMethod = remember(selectedUvMethodName) {
        UvUnwrapMethod.entries.firstOrNull { it.name == selectedUvMethodName }
            ?: UvUnwrapMethod.SMART_ATLAS
    }
    var renderStats by remember(mesh) {
        mutableStateOf(
            if (mesh == null) {
                ViewportRenderStats()
            } else {
                val estBytes = mesh.vertexCount * 32f + mesh.triangleCount * 12f
                val vRatio = if (mesh.triangleCount > 0) mesh.vertexCount.toFloat() / mesh.triangleCount.toFloat() else 0f
                ViewportRenderStats(
                    totalTriangles = mesh.triangleCount,
                    drawnTriangles = mesh.triangleCount,
                    totalVertices = mesh.vertexCount,
                    partCount = mesh.partCount,
                    materialCount = mesh.materials.size,
                    estimatedMemoryKb = estBytes / 1024f,
                    vertexToTriRatio = vRatio
                )
            }
        )
    }

    val currentRig = remember(mesh, isRigged) {
        if (mesh != null && isRigged) AutoRigEngine.autoRig(mesh) else null
    }
    val animClip = remember(animClipName) {
        SkeletonAnimationClip.entries.firstOrNull { it.name == animClipName }
            ?: SkeletonAnimationClip.REST
    }

    val envPreset = remember(envPresetName) {
        EnvironmentReflectionPreset.entries.firstOrNull { it.name == envPresetName }
            ?: EnvironmentReflectionPreset.STUDIO_SOFTBOX
    }
    val lightingSettings = LightingSettings(
        directionalIntensity = lightIntensity,
        shadowStrength = shadowStrength,
        environmentReflection = environmentReflection,
        lightAzimuthDeg = lightAzimuthDeg,
        lightElevationDeg = lightElevationDeg,
        environmentPreset = envPreset
    )

    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri != null) {
            onExportCustomUri(uri, pendingSafFormat)
        }
    }

    if (mesh == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_empty_library),
                    contentDescription = "No 3D model loaded",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(200.dp)
                        .clip(MaterialTheme.shapes.large)
                )
                Text(
                    text = "3D Viewport Ready",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Forge a model from a prompt or image, or pick a saved creation from your Library to inspect and export it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onGoToForge,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("empty_viewer_go_forge_button")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Forge Your First 3D Model")
                }
            }
        }
        return
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Interactive 3D Viewport Card
            Card(
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, StudioBorder),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                ) {
                    Interactive3DViewport(
                        mesh = mesh,
                        cameraState = cameraState,
                        onCameraChange = onCameraChange,
                        renderMode = renderMode,
                        isTurntableActive = isTurntable,
                        isPanMode = isPanMode,
                        showGrid = showGrid,
                        showAxes = showAxes,
                        lighting = lightingSettings,
                        rig = currentRig,
                        animationClip = animClip,
                        isAnimationPlaying = isAnimPlaying,
                        animationSpeed = animSpeed,
                        showSkeletonOverlay = showSkeletonOverlay,
                        isPaintMode = isPaintMode,
                        brushRadiusDp = brushRadiusDp,
                        brushStrength = brushStrength,
                        brushColor = Color(brushArgb),
                        isEraser = isBrushEraser,
                        onPaintStroke = { hits -> onPaintVertices(hits, brushArgb, isBrushEraser) },
                        physicsConfig = physicsConfig,
                        physicsActionSignal = physicsActionSignal,
                        physicsActionType = physicsActionType,
                        onPhysicsTelemetry = { physicsTelemetry = it },
                        onRenderStats = { renderStats = it },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("interactive_3d_canvas")
                    )

                    // Top Left Polygon, Vertex & Optimization Stats HUD Overlay
                    if (showStatsOverlay) {
                        val hudLodBadge = when {
                            customLodRatio != null -> "LOD ${(customLodRatio * 100).toInt()}%"
                            lodVariants.isNotEmpty() || activeLodTier != LodTier.LOD0 -> activeLodTier.code
                            else -> null
                        }
                        MeshStatsHudOverlay(
                            title = mesh.title,
                            stats = renderStats,
                            lodBadge = hudLodBadge,
                            isExpanded = isStatsExpanded,
                            onToggleExpand = { isStatsExpanded = !isStatsExpanded },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                        )
                    }

                    // Top Right Tool Rail
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ViewportIconControl(
                            active = physicsConfig.enabled,
                            onClick = {
                                val nextEnabled = !physicsConfig.enabled
                                if (nextEnabled) {
                                    isPaintMode = false
                                    isTurntable = false
                                    showPhysicsPanel = true
                                    physicsConfig = physicsConfig.copy(enabled = true, isPaused = false)
                                    physicsActionType = PhysicsActionType.DROP
                                    physicsActionSignal += 1
                                } else {
                                    physicsConfig = physicsConfig.copy(enabled = false)
                                }
                            },
                            icon = Icons.Default.Science,
                            contentDescription = "Toggle physics & gravity sandbox",
                            testTag = "viewport_physics_toggle"
                        )
                        ViewportIconControl(
                            active = isPaintMode,
                            onClick = {
                                isPaintMode = !isPaintMode
                                if (isPaintMode) {
                                    isTurntable = false
                                    physicsConfig = physicsConfig.copy(enabled = false)
                                    showPaintUvPanel = true
                                }
                            },
                            icon = Icons.Default.Brush,
                            contentDescription = "Toggle vertex color painting",
                            testTag = "viewport_paint_toggle"
                        )
                        ViewportIconControl(
                            active = isTurntable,
                            onClick = { isTurntable = !isTurntable },
                            icon = Icons.Default.Autorenew,
                            contentDescription = "Toggle turntable auto-rotate",
                            testTag = "viewport_turntable_toggle"
                        )
                        ViewportIconControl(
                            active = isPanMode,
                            onClick = {
                                isPaintMode = false
                                isPanMode = !isPanMode
                            },
                            icon = Icons.Default.OpenWith,
                            contentDescription = "Toggle pan vs orbit drag",
                            testTag = "viewport_pan_toggle"
                        )
                        ViewportIconControl(
                            active = showGrid,
                            onClick = { showGrid = !showGrid },
                            icon = Icons.Default.GridOn,
                            contentDescription = "Toggle ground grid",
                            testTag = "viewport_grid_toggle"
                        )
                        ViewportIconControl(
                            active = false,
                            onClick = onResetCamera,
                            icon = Icons.Default.Refresh,
                            contentDescription = "Reset 3D camera",
                            testTag = "viewport_reset_camera"
                        )
                    }

                    // Bottom Viewport Controls Row: Solid/Wireframe Toggle + Gesture Hint
                    val isWireframe = renderMode == ViewportRenderMode.WIREFRAME
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                renderMode = if (isWireframe) {
                                    ViewportRenderMode.SHADED
                                } else {
                                    ViewportRenderMode.WIREFRAME
                                }
                            },
                            shape = RoundedCornerShape(50),
                            color = if (isWireframe) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color(0xCC090D16)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isWireframe) MaterialTheme.colorScheme.primary else StudioBorder
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("viewport_wireframe_toggle")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (isWireframe) Icons.Default.ViewInAr else Icons.Default.Layers,
                                    contentDescription = if (isWireframe) {
                                        "Switch to solid shaded preview"
                                    } else {
                                        "Switch to wireframe preview"
                                    },
                                    tint = if (isWireframe) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (isWireframe) "Wireframe" else "Solid Shaded",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isWireframe) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }

                        Surface(
                            color = if (isPaintMode || physicsConfig.enabled) MaterialTheme.colorScheme.primaryContainer else Color(0xB3090D16),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = when {
                                    physicsConfig.enabled -> "Physics • ${physicsTelemetry.collisionCount} hits • Tap to Bounce"
                                    isPaintMode -> "Paint Brush • 2-Finger Zoom"
                                    isPanMode -> "${(cameraState.zoom * 100).toInt()}% • Pan • Pinch"
                                    else -> "${(cameraState.zoom * 100).toInt()}% • Orbit • Pinch"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isPaintMode || physicsConfig.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Stats Overlay Toggle + Camera Angle Presets
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = showStatsOverlay,
                    onClick = { showStatsOverlay = !showStatsOverlay },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Analytics,
                            contentDescription = "Toggle mesh stats overlay",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Mesh Stats") },
                    modifier = Modifier.testTag("toggle_stats_overlay_chip")
                )
                val presets = listOf(
                    "Iso" to CameraState(38f, 22f, 1.0f, 0f, 0f),
                    "Front" to CameraState(0f, 8f, 1.05f, 0f, 0f),
                    "Back" to CameraState(180f, 8f, 1.05f, 0f, 0f),
                    "Left" to CameraState(-90f, 10f, 1.05f, 0f, 0f),
                    "Right" to CameraState(90f, 10f, 1.05f, 0f, 0f),
                    "Top" to CameraState(0f, 78f, 1.0f, 0f, 0f)
                )
                presets.forEach { (label, state) ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            isTurntable = false
                            onCameraChange(state)
                        },
                        label = { Text(label) },
                        modifier = Modifier.testTag("camera_preset_${label.lowercase()}")
                    )
                }
            }

            // Render Mode Switcher
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ViewportRenderMode.entries.forEachIndexed { idx, mode ->
                    SegmentedButton(
                        selected = renderMode == mode,
                        onClick = { renderMode = mode },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = idx,
                            count = ViewportRenderMode.entries.size
                        ),
                        modifier = Modifier.testTag("render_mode_${mode.name.lowercase()}")
                    ) {
                        Text(mode.label, maxLines = 1)
                    }
                }
            }

            // Primary Export + Studio Inspector Actions
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        onClearExportState()
                        showExportSheet = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("open_export_sheet_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Export OBJ / FBX / glTF")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showRigPanel = !showRigPanel },
                        border = BorderStroke(
                            1.dp,
                            if (showRigPanel) MaterialTheme.colorScheme.primary else StudioBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("toggle_rig_panel_button")
                    ) {
                        Icon(Icons.Default.AccessibilityNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Auto-Rig", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { showLightingPanel = !showLightingPanel },
                        border = BorderStroke(
                            1.dp,
                            if (showLightingPanel) MaterialTheme.colorScheme.primary else StudioBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("toggle_lighting_panel_button")
                    ) {
                        Icon(Icons.Default.LightMode, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Lighting", maxLines = 1)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showMaterialPanel = !showMaterialPanel },
                        border = BorderStroke(
                            1.dp,
                            if (showMaterialPanel) MaterialTheme.colorScheme.primary else StudioBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("toggle_material_panel_button")
                    ) {
                        Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Material", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { showPaintUvPanel = !showPaintUvPanel },
                        border = BorderStroke(
                            1.dp,
                            if (showPaintUvPanel) MaterialTheme.colorScheme.primary else StudioBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("toggle_paint_uv_panel_button")
                    ) {
                        Icon(Icons.Default.Brush, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Paint & UV", maxLines = 1)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showPhysicsPanel = !showPhysicsPanel },
                        border = BorderStroke(
                            1.dp,
                            if (showPhysicsPanel || physicsConfig.enabled) MaterialTheme.colorScheme.primary else StudioBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("toggle_physics_panel_button")
                    ) {
                        Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Physics", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { showAiTexturePanel = !showAiTexturePanel },
                        border = BorderStroke(
                            1.dp,
                            if (showAiTexturePanel || aiTextureState is AiTextureUiState.Generating) MaterialTheme.colorScheme.primary else StudioBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("toggle_ai_texture_panel_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("AI Texture", maxLines = 1)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showLodPanel = !showLodPanel },
                        border = BorderStroke(
                            1.dp,
                            if (showLodPanel || lodVariants.isNotEmpty() || customLodRatio != null) MaterialTheme.colorScheme.primary else StudioBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("toggle_lod_panel_button")
                    ) {
                        Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("LOD Gen", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = onMakeVideoFromModel,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("viewer_make_video_button")
                    ) {
                        Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Video Clip", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = onOpenArViewer,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("viewer_open_ar_button")
                    ) {
                        Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("AR View", maxLines = 1)
                    }
                }
            }

            // Mobile Game LOD Generator & Polygon Optimizer Panel
            if (showLodPanel) {
                LodGeneratorPanel(
                    mesh = mesh,
                    lodVariants = lodVariants,
                    activeLodTier = activeLodTier,
                    customLodRatio = customLodRatio,
                    lodConfig = lodConfig,
                    isGenerating = isGeneratingLod,
                    exportState = exportState,
                    onUpdateConfig = onUpdateLodConfig,
                    onGenerateChain = onGenerateLodChain,
                    onSelectTier = onSelectLodTier,
                    onApplyCustomRatio = onApplyCustomLodRatio,
                    onExportLodPack = onExportLodPack,
                    onShareExport = { result ->
                        val shareIntent = ModelExporter.createShareIntent(context, result)
                        context.startActivity(
                            android.content.Intent.createChooser(shareIntent, "Share Mobile Game LOD Pack")
                        )
                    }
                )
            }

            // Firebase AI Seamless Text-to-Texture Generator Panel
            if (showAiTexturePanel) {
                AiTextureGeneratorPanel(
                    mesh = mesh,
                    selectedPartIndex = selectedPartIndex,
                    aiTextureState = aiTextureState,
                    generatedTextures = generatedTextures,
                    onSelectPartIndex = { selectedPartIndex = it },
                    onGenerateTexture = onGenerateAiTexture,
                    onApplyTexture = onApplyCustomTexture,
                    onTileScaleChange = onUpdateTextureTileScale,
                    onClearSectionTexture = onClearSectionTexture,
                    onDismissError = onDismissAiTextureError,
                    textureUpscaleState = textureUpscaleState,
                    onUpscaleTexture = onUpscaleTexture,
                    onDismissUpscaleState = onDismissTextureUpscaleState,
                    skinVariantState = skinVariantState,
                    onMakeSkinVariants = onMakeSkinVariants,
                    onDismissSkinVariantState = onDismissSkinVariantState
                )
            }

            // Physics Simulation & Gravity Sandbox Panel
            if (showPhysicsPanel) {
                PhysicsSandboxPanel(
                    config = physicsConfig,
                    telemetry = physicsTelemetry,
                    partCount = mesh.partCount,
                    onToggleEnabled = { enabled ->
                        if (enabled) {
                            isPaintMode = false
                            isTurntable = false
                            physicsConfig = physicsConfig.copy(enabled = true, isPaused = false)
                            physicsActionType = PhysicsActionType.DROP
                            physicsActionSignal += 1
                        } else {
                            physicsConfig = physicsConfig.copy(enabled = false)
                        }
                    },
                    onSelectMode = { mode ->
                        physicsConfig = physicsConfig.copy(mode = mode, enabled = true, isPaused = false)
                        physicsActionType = PhysicsActionType.DROP
                        physicsActionSignal += 1
                    },
                    onSelectArena = { arena ->
                        physicsConfig = physicsConfig.copy(arena = arena, enabled = true, isPaused = false)
                        physicsActionType = PhysicsActionType.RESET
                        physicsActionSignal += 1
                    },
                    onGravityChange = { g ->
                        physicsConfig = physicsConfig.copy(gravityMs2 = g)
                    },
                    onRestitutionChange = { r ->
                        physicsConfig = physicsConfig.copy(restitution = r)
                    },
                    onDropHeightChange = { h ->
                        physicsConfig = physicsConfig.copy(dropHeight = h)
                    },
                    onDropModel = {
                        isPaintMode = false
                        isTurntable = false
                        physicsConfig = physicsConfig.copy(enabled = true, isPaused = false)
                        physicsActionType = PhysicsActionType.DROP
                        physicsActionSignal += 1
                    },
                    onTossModel = {
                        isPaintMode = false
                        isTurntable = false
                        physicsConfig = physicsConfig.copy(enabled = true, isPaused = false)
                        physicsActionType = PhysicsActionType.TOSS
                        physicsActionSignal += 1
                    },
                    onTogglePause = {
                        physicsConfig = physicsConfig.copy(isPaused = !physicsConfig.isPaused)
                    },
                    onResetPhysics = {
                        physicsConfig = physicsConfig.copy(isPaused = false)
                        physicsActionType = PhysicsActionType.RESET
                        physicsActionSignal += 1
                    }
                )
            }

            // Vertex & Color Painting + Auto UV Unwrapping Studio
            if (showPaintUvPanel) {
                PaintAndUvStudioPanel(
                    mesh = mesh,
                    isPaintMode = isPaintMode,
                    isEraser = isBrushEraser,
                    brushColorHex = brushColorHex,
                    brushRadiusDp = brushRadiusDp,
                    brushStrength = brushStrength,
                    selectedUvMethod = selectedUvMethod,
                    selectedPartIndex = selectedPartIndex,
                    onTogglePaintMode = {
                        isPaintMode = !isPaintMode
                        if (isPaintMode) {
                            isTurntable = false
                            physicsConfig = physicsConfig.copy(enabled = false)
                        }
                    },
                    onToggleEraser = { isBrushEraser = !isBrushEraser },
                    onSelectColorHex = {
                        brushColorHex = it
                        isBrushEraser = false
                    },
                    onBrushRadiusChange = { brushRadiusDp = it },
                    onBrushStrengthChange = { brushStrength = it },
                    onFillColor = { onFillVertexColor(selectedPartIndex, brushArgb) },
                    onClearPaint = { onFillVertexColor(null, null) },
                    onSelectUvMethod = { selectedUvMethodName = it.name },
                    onAutoUnwrap = { onAutoUnwrapUvs(selectedUvMethod) }
                )
            }

            // Auto-Rigging & Skeletal Animation Preview Panel
            if (showRigPanel) {
                Card(
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.testTag("rig_animation_panel")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-Rig & Animation Preview",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = currentRig?.confidenceSummary
                                        ?: "Fit an 11-bone humanoid skeleton to test Walk & Jump",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isRigged) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    isRigged = true
                                    showSkeletonOverlay = true
                                    if (animClip == SkeletonAnimationClip.REST) {
                                        animClipName = SkeletonAnimationClip.WALK.name
                                    }
                                    isAnimPlaying = true
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("auto_rig_button")
                            ) {
                                Icon(
                                    Icons.Default.AccessibilityNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if (isRigged) "Skeleton Active (11 Bones)" else "Auto-Rig Humanoid")
                            }

                            if (isRigged) {
                                OutlinedButton(
                                    onClick = { isAnimPlaying = !isAnimPlaying },
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("anim_play_pause_button")
                                ) {
                                    Icon(
                                        imageVector = if (isAnimPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (isAnimPlaying) "Pause animation" else "Play animation",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isAnimPlaying) "Pause" else "Play")
                                }
                            }
                        }

                        Text(
                            text = "Animation Clips",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SkeletonAnimationClip.entries.forEach { clip ->
                                val selected = isRigged && animClip == clip
                                val icon = when (clip) {
                                    SkeletonAnimationClip.REST -> Icons.Default.AccessibilityNew
                                    SkeletonAnimationClip.IDLE -> Icons.Default.AccessibilityNew
                                    SkeletonAnimationClip.WALK -> Icons.Default.DirectionsWalk
                                    SkeletonAnimationClip.JUMP -> Icons.Default.DirectionsRun
                                }
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        isRigged = true
                                        animClipName = clip.name
                                        isAnimPlaying = clip != SkeletonAnimationClip.REST
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text(clip.label) },
                                    modifier = Modifier.testTag("anim_clip_${clip.name.lowercase()}")
                                )
                            }
                        }

                        if (isRigged) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Show Skeleton Bones", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = showSkeletonOverlay,
                                    onCheckedChange = { showSkeletonOverlay = it },
                                    modifier = Modifier.testTag("switch_skeleton_overlay")
                                )
                            }

                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Playback Speed", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        String.format(java.util.Locale.US, "%.1fx", animSpeed),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = animSpeed,
                                    onValueChange = { animSpeed = it },
                                    valueRange = 0.4f..2.0f,
                                    modifier = Modifier.testTag("slider_anim_speed")
                                )
                            }
                        }
                    }
                }
            }

            // Lighting, Shadows & Environmental Reflections Control Panel
            if (showLightingPanel) {
                Card(
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.testTag("lighting_control_panel")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Lighting & Reflections",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = envPreset.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            TextButton(
                                onClick = {
                                    lightIntensity = 1.0f
                                    shadowStrength = 0.65f
                                    environmentReflection = 0.60f
                                    lightAzimuthDeg = 38f
                                    lightElevationDeg = 48f
                                    envPresetName = EnvironmentReflectionPreset.STUDIO_SOFTBOX.name
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("reset_lighting_button")
                            ) {
                                Text("Reset")
                            }
                        }

                        // Environment Skybox Picker
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Environment Skybox",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = envPreset.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                EnvironmentReflectionPreset.entries.forEach { preset ->
                                    val selected = envPreset == preset
                                    val presetIcon = when (preset) {
                                        EnvironmentReflectionPreset.STUDIO_SOFTBOX -> Icons.Default.LightMode
                                        EnvironmentReflectionPreset.SUNSET -> Icons.Default.WbTwilight
                                        EnvironmentReflectionPreset.CYBERPUNK_NEON -> Icons.Default.Bolt
                                        EnvironmentReflectionPreset.FOREST -> Icons.Default.Park
                                        EnvironmentReflectionPreset.OVERCAST_SKY -> Icons.Default.Cloud
                                    }
                                    Card(
                                        shape = MaterialTheme.shapes.medium,
                                        border = BorderStroke(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else StudioBorder
                                        ),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (selected) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            }
                                        ),
                                        modifier = Modifier
                                            .width(126.dp)
                                            .heightIn(min = 84.dp)
                                            .clip(MaterialTheme.shapes.medium)
                                            .clickable { envPresetName = preset.name }
                                            .testTag("skybox_picker_${preset.name.lowercase()}")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(40.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(
                                                        Brush.verticalGradient(
                                                            colors = listOf(
                                                                preset.bgTop,
                                                                preset.bgHorizon,
                                                                preset.bgBottom
                                                            )
                                                        )
                                                    )
                                            ) {
                                                Icon(
                                                    imageVector = presetIcon,
                                                    contentDescription = preset.label,
                                                    tint = preset.accentGlow,
                                                    modifier = Modifier
                                                        .align(Alignment.Center)
                                                        .size(20.dp)
                                                )
                                                if (selected) {
                                                    Icon(
                                                        imageVector = Icons.Default.CheckCircle,
                                                        contentDescription = "Selected skybox",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .padding(4.dp)
                                                            .size(14.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = preset.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Directional Light Intensity Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Directional Light Intensity", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${(lightIntensity * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = lightIntensity,
                                onValueChange = { lightIntensity = it },
                                valueRange = 0.1f..2.2f,
                                modifier = Modifier.testTag("slider_light_intensity")
                            )
                        }

                        // Shadows Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Shadows & Contrast", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${(shadowStrength * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = shadowStrength,
                                onValueChange = { shadowStrength = it },
                                valueRange = 0f..1f,
                                modifier = Modifier.testTag("slider_shadow_strength")
                            )
                        }

                        // Environmental Reflections Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Environmental Reflections", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${(environmentReflection * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = environmentReflection,
                                onValueChange = { environmentReflection = it },
                                valueRange = 0f..1f,
                                modifier = Modifier.testTag("slider_env_reflection")
                            )
                        }

                        // Light Azimuth & Elevation Sliders
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Light Angle", style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "${lightAzimuthDeg.toInt()}°",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = lightAzimuthDeg,
                                    onValueChange = { lightAzimuthDeg = it },
                                    valueRange = -180f..180f,
                                    modifier = Modifier.testTag("slider_light_azimuth")
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Light Height", style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "${lightElevationDeg.toInt()}°",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = lightElevationDeg,
                                    onValueChange = { lightElevationDeg = it },
                                    valueRange = 10f..85f,
                                    modifier = Modifier.testTag("slider_light_elevation")
                                )
                            }
                        }
                    }
                }
            }

            // Texture, Shader & PBR Material Customization Panel
            if (showMaterialPanel) {
                val activeMatIndex = selectedPartIndex?.coerceIn(0, mesh.materials.lastIndex) ?: 0
                val referenceMat = mesh.materials[activeMatIndex]

                Card(
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Texture & Material Studio",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = referenceMat.shaderStyle.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        // Target Part Scope
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = selectedPartIndex == null,
                                onClick = { selectedPartIndex = null },
                                label = { Text("All Parts") },
                                modifier = Modifier.testTag("material_scope_all")
                            )
                            mesh.groups.forEachIndexed { idx, group ->
                                FilterChip(
                                    selected = selectedPartIndex == idx,
                                    onClick = { selectedPartIndex = idx },
                                    label = { Text(group.name) },
                                    modifier = Modifier.testTag("material_scope_part_$idx")
                                )
                            }
                        }

                        // Quick-Select Material Preset Library
                        Text(
                            text = "Material Preset Library",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MaterialPreset.entries.forEach { preset ->
                                val presetArgb = MeshBuilder.parseColorHex(preset.colorHex)
                                val baseColor = Color(presetArgb)
                                val isSelected = referenceMat.colorArgb == presetArgb &&
                                    referenceMat.shaderStyle == preset.shaderStyle &&
                                    referenceMat.texturePattern == preset.texturePattern
                                Surface(
                                    onClick = {
                                        onApplyMaterial(
                                            selectedPartIndex,
                                            preset.shaderStyle,
                                            preset.texturePattern,
                                            preset.metallic,
                                            preset.roughness,
                                            preset.colorHex,
                                            preset.emissive,
                                            true
                                        )
                                    },
                                    shape = MaterialTheme.shapes.medium,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    },
                                    border = BorderStroke(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else StudioBorder
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("material_preset_${preset.name.lowercase()}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    Brush.radialGradient(
                                                        colors = listOf(
                                                            Color.White.copy(alpha = (0.30f + 0.55f * (1f - preset.roughness)).coerceIn(0.2f, 0.85f)),
                                                            baseColor,
                                                            baseColor.copy(alpha = 0.78f)
                                                        )
                                                    )
                                                )
                                                .border(
                                                    width = 1.dp,
                                                    color = Color.White.copy(alpha = 0.45f),
                                                    shape = CircleShape
                                                )
                                        )
                                        Column {
                                            Text(
                                                text = preset.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = if (preset.metallic >= 0.7f) "Metal" else if (preset.roughness >= 0.7f) "Matte" else "Satin",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Shader Presets
                        Text("Shader Style", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ShaderStyle.entries.forEach { shader ->
                                FilterChip(
                                    selected = referenceMat.shaderStyle == shader,
                                    onClick = {
                                        onApplyMaterial(selectedPartIndex, shader, null, null, null, null, null, true)
                                    },
                                    label = { Text(shader.label) },
                                    modifier = Modifier.testTag("shader_${shader.name.lowercase()}")
                                )
                            }
                        }

                        // Surface Texture Patterns
                        Text("Surface Texture", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SurfaceTexturePattern.entries.forEach { tex ->
                                FilterChip(
                                    selected = referenceMat.texturePattern == tex,
                                    onClick = {
                                        onApplyMaterial(selectedPartIndex, null, tex, null, null, null, null, true)
                                    },
                                    label = { Text(tex.label) },
                                    modifier = Modifier.testTag("texture_${tex.name.lowercase()}")
                                )
                            }
                        }

                        // Metallic Finish Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Metallic Finish", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${(referenceMat.metallic * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = referenceMat.metallic,
                                onValueChange = { value ->
                                    onApplyMaterial(selectedPartIndex, null, null, value, null, null, null, false)
                                },
                                onValueChangeFinished = {
                                    onApplyMaterial(selectedPartIndex, null, null, referenceMat.metallic, null, null, null, true)
                                },
                                valueRange = 0f..1f,
                                modifier = Modifier.testTag("slider_metallic")
                            )
                        }

                        // Roughness Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Surface Roughness", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${(referenceMat.roughness * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = referenceMat.roughness,
                                onValueChange = { value ->
                                    onApplyMaterial(selectedPartIndex, null, null, null, value, null, null, false)
                                },
                                onValueChangeFinished = {
                                    onApplyMaterial(selectedPartIndex, null, null, null, referenceMat.roughness, null, null, true)
                                },
                                valueRange = 0.05f..1f,
                                modifier = Modifier.testTag("slider_roughness")
                            )
                        }

                        // Tint Color Swatches & Emissive Toggle
                        val swatches = listOf("#22D3EE", "#8B5CF6", "#F59E0B", "#F43F5E", "#10B981", "#E2E8F0", "#334155")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                swatches.forEach { hex ->
                                    val argb = com.example.mesh.MeshBuilder.parseColorHex(hex)
                                    val c = Color(argb)
                                    val isSelected = referenceMat.colorArgb == argb
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                onApplyMaterial(selectedPartIndex, null, null, null, null, hex, null, true)
                                            }
                                            .testTag("swatch_${hex.removePrefix("#").lowercase()}"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .background(c)
                                                .border(
                                                    width = if (isSelected) 2.5.dp else 1.5.dp,
                                                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.5f),
                                                    shape = CircleShape
                                                )
                                        )
                                    }
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Glow", style = MaterialTheme.typography.labelMedium)
                                Spacer(modifier = Modifier.width(6.dp))
                                Switch(
                                    checked = referenceMat.emissive,
                                    onCheckedChange = { glow ->
                                        onApplyMaterial(selectedPartIndex, null, null, null, null, null, glow, true)
                                    },
                                    modifier = Modifier.testTag("switch_emissive_glow")
                                )
                            }
                        }
                    }
                }
            }

            // Blueprint Parts Breakdown
            if (blueprint != null) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, StudioBorder),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Mesh Components (${mesh.groups.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (blueprint.description.isNotBlank()) {
                            Text(
                                text = blueprint.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            mesh.groups.forEach { group ->
                                val mat = mesh.materials[group.materialIndex]
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, StudioBorder)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(Color(mat.colorArgb))
                                        )
                                        Text(
                                            text = "${group.name} (${group.triangleCount}t)",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExportSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showExportSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Export 3D Model",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Download \"${mesh.title}\" with all support files for Unity, Unreal, Blender, Godot, and FreeBuff AI.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                ExportFormat.entries.forEach { format ->
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, StudioBorder),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = format.displayName,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = ".${format.extension.uppercase()}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                text = format.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { onExportDownloads(format) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("download_${format.extension}_button")
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Download")
                                }
                                OutlinedButton(
                                    onClick = {
                                        pendingSafFormat = format
                                        createDocLauncher.launch(ModelExporter.buildFileName(mesh.title, format))
                                    },
                                    border = BorderStroke(1.dp, StudioBorder),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("save_as_${format.extension}_button")
                                ) {
                                    Text("Save As")
                                }
                            }
                        }
                    }
                }

                when (exportState) {
                    is ExportUiState.Exporting -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Preparing 3D file...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    is ExportUiState.Exported -> {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF0E3328)),
                            border = BorderStroke(1.dp, StudioSuccess)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Saved ${exportState.result.fileName}",
                                        fontWeight = FontWeight.Bold,
                                        color = StudioSuccess
                                    )
                                    Text(
                                        text = "${exportState.result.displayLocation} (${exportState.result.byteSize / 1024} KB)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val shareIntent = ModelExporter.createShareIntent(context, exportState.result)
                                        context.startActivity(
                                            android.content.Intent.createChooser(shareIntent, "Share 3D Model")
                                        )
                                    },
                                    modifier = Modifier.testTag("share_exported_model_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = "Share exported 3D model",
                                        tint = StudioSuccess
                                    )
                                }
                            }
                        }
                    }
                    is ExportUiState.Error -> {
                        Text(
                            text = exportState.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    ExportUiState.Idle -> Unit
                }
            }
        }
    }
}

@Composable
private fun MeshStatsHudOverlay(
    title: String,
    stats: ViewportRenderStats,
    lodBadge: String?,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (tierLabel, tierColor) = when {
        stats.totalTriangles <= 2500 -> "Mobile Ready" to StudioSuccess
        stats.totalTriangles <= 8000 -> "Game Ready" to MaterialTheme.colorScheme.primary
        else -> "High Poly" to AmberTertiary
    }
    val budgetProgress = (stats.totalTriangles / 5000f).coerceIn(0.04f, 1f)

    Surface(
        onClick = onToggleExpand,
        color = Color(0xCC090D16),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = modifier
            .widthIn(min = 196.dp, max = 256.dp)
            .heightIn(min = 48.dp)
            .testTag("mesh_stats_hud_overlay")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (lodBadge != null) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = lodBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse mesh stats" else "Expand mesh stats",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${stats.totalTriangles} POLYS • ${stats.totalVertices} VERTS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Drawn: ${stats.drawnTriangles} (${stats.culledPercent}% culled)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${stats.partCount} parts • ${stats.materialCount} mats",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f KB", stats.estimatedMemoryKb),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = tierLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = tierColor
                        )
                        Text(
                            text = String.format(Locale.US, "V/T %.2f", stats.vertexToTriRatio),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LinearProgressIndicator(
                        progress = { budgetProgress },
                        color = tierColor,
                        trackColor = Color(0x3364748B),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
            }
        }
    }
}

@Composable
private fun PaintAndUvStudioPanel(
    mesh: CompiledMesh,
    isPaintMode: Boolean,
    isEraser: Boolean,
    brushColorHex: String,
    brushRadiusDp: Float,
    brushStrength: Float,
    selectedUvMethod: UvUnwrapMethod,
    selectedPartIndex: Int?,
    onTogglePaintMode: () -> Unit,
    onToggleEraser: () -> Unit,
    onSelectColorHex: (String) -> Unit,
    onBrushRadiusChange: (Float) -> Unit,
    onBrushStrengthChange: (Float) -> Unit,
    onFillColor: () -> Unit,
    onClearPaint: () -> Unit,
    onSelectUvMethod: (UvUnwrapMethod) -> Unit,
    onAutoUnwrap: () -> Unit
) {
    val brushSwatches = listOf(
        "#22D3EE", "#8B5CF6", "#F59E0B", "#EF4444",
        "#10B981", "#EC4899", "#F8FAFC", "#1E293B"
    )

    Card(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.testTag("paint_uv_panel")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Vertex Paint & Auto UV",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "${mesh.paintedVertexCount}/${mesh.vertexCount} vertices painted",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (mesh.uvMethod != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${mesh.partCount} islands • ${mesh.uvCoveragePercent.toInt()}% UV",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onTogglePaintMode,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("paint_mode_toggle")
                ) {
                    Icon(Icons.Default.Brush, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isPaintMode) "Brush Active" else "Enable Brush")
                }

                FilterChip(
                    selected = isEraser,
                    onClick = onToggleEraser,
                    label = { Text("Eraser") },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("paint_eraser_toggle")
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                brushSwatches.forEach { hex ->
                    val swatchColor = Color(MeshBuilder.parseColorHex(hex))
                    val selected = !isEraser && brushColorHex.equals(hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) Color.White else StudioBorder,
                                shape = CircleShape
                            )
                            .clickable { onSelectColorHex(hex) }
                            .testTag("paint_swatch_${hex.removePrefix("#")}")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Brush Size", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "${brushRadiusDp.toInt()}dp",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = brushRadiusDp,
                        onValueChange = onBrushRadiusChange,
                        valueRange = 16f..84f,
                        modifier = Modifier.testTag("slider_brush_radius")
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Strength", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "${(brushStrength * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = brushStrength,
                        onValueChange = onBrushStrengthChange,
                        valueRange = 0.15f..1.0f,
                        modifier = Modifier.testTag("slider_brush_strength")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onFillColor,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("fill_vertex_color_button")
                ) {
                    Icon(Icons.Default.FormatColorFill, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (selectedPartIndex == null) "Fill All" else "Fill Part")
                }
                OutlinedButton(
                    onClick = onClearPaint,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("clear_vertex_paint_button")
                ) {
                    Icon(Icons.Default.FormatColorReset, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear Paint")
                }
            }

            Text(
                text = "Auto UV Unwrapping",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UvUnwrapMethod.entries.forEach { method ->
                    FilterChip(
                        selected = selectedUvMethod == method,
                        onClick = { onSelectUvMethod(method) },
                        label = { Text(method.label) },
                        modifier = Modifier.testTag("uv_method_${method.name.lowercase()}")
                    )
                }
            }

            Button(
                onClick = onAutoUnwrap,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("auto_uv_unwrap_button")
            ) {
                Icon(Icons.Default.Texture, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Auto Unwrap UVs (${selectedUvMethod.label})")
            }

            UvAtlasPreviewCanvas(
                mesh = mesh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .border(1.dp, StudioBorder, MaterialTheme.shapes.medium)
                    .testTag("uv_atlas_preview_canvas")
            )
        }
    }
}

@Composable
private fun UvAtlasPreviewCanvas(
    mesh: CompiledMesh,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier.background(Color(0xFF070B14))
    ) {
        val pad = 12f
        val w = (size.width - pad * 2f).coerceAtLeast(10f)
        val h = (size.height - pad * 2f).coerceAtLeast(10f)

        // Subtle UV gridlines (4x4 subdivisions)
        for (i in 0..4) {
            val t = i / 4f
            val gx = pad + w * t
            val gy = pad + h * t
            drawLine(
                color = Color(0x2864748B),
                start = Offset(gx, pad),
                end = Offset(gx, pad + h),
                strokeWidth = 1f
            )
            drawLine(
                color = Color(0x2864748B),
                start = Offset(pad, gy),
                end = Offset(pad + w, gy),
                strokeWidth = 1f
            )
        }

        val triPath = Path()
        for (tri in mesh.triangles) {
            val uv0 = mesh.uvs.getOrNull(tri.uv0) ?: continue
            val uv1 = mesh.uvs.getOrNull(tri.uv1) ?: continue
            val uv2 = mesh.uvs.getOrNull(tri.uv2) ?: continue

            val x0 = pad + uv0.u.coerceIn(0f, 1f) * w
            val y0 = pad + (1f - uv0.v.coerceIn(0f, 1f)) * h
            val x1 = pad + uv1.u.coerceIn(0f, 1f) * w
            val y1 = pad + (1f - uv1.v.coerceIn(0f, 1f)) * h
            val x2 = pad + uv2.u.coerceIn(0f, 1f) * w
            val y2 = pad + (1f - uv2.v.coerceIn(0f, 1f)) * h

            val mat = mesh.materials.getOrNull(tri.materialIndex)
            val vc0 = mesh.vertexColors.getOrElse(tri.i0) { 0 }
            val vc1 = mesh.vertexColors.getOrElse(tri.i1) { 0 }
            val vc2 = mesh.vertexColors.getOrElse(tri.i2) { 0 }

            val fillCol = if (vc0 == 0 && vc1 == 0 && vc2 == 0) {
                Color(mat?.r ?: 0.13f, mat?.g ?: 0.83f, mat?.b ?: 0.93f, 0.35f)
            } else {
                val baseR = mat?.r ?: 0.13f
                val baseG = mat?.g ?: 0.83f
                val baseB = mat?.b ?: 0.93f
                fun chR(vc: Int) = if (vc != 0) ((vc ushr 16) and 0xFF) / 255f else baseR
                fun chG(vc: Int) = if (vc != 0) ((vc ushr 8) and 0xFF) / 255f else baseG
                fun chB(vc: Int) = if (vc != 0) (vc and 0xFF) / 255f else baseB
                Color(
                    red = ((chR(vc0) + chR(vc1) + chR(vc2)) / 3f).coerceIn(0f, 1f),
                    green = ((chG(vc0) + chG(vc1) + chG(vc2)) / 3f).coerceIn(0f, 1f),
                    blue = ((chB(vc0) + chB(vc1) + chB(vc2)) / 3f).coerceIn(0f, 1f),
                    alpha = 0.72f
                )
            }

            triPath.reset()
            triPath.moveTo(x0, y0)
            triPath.lineTo(x1, y1)
            triPath.lineTo(x2, y2)
            triPath.close()

            drawPath(path = triPath, color = fillCol, style = Fill)
            drawPath(path = triPath, color = Color(0x8822D3EE), style = Stroke(width = 0.9f))
        }
    }
}

@Composable
private fun ViewportIconControl(
    active: Boolean,
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) MaterialTheme.colorScheme.primaryContainer else Color(0xCC090D16),
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary else StudioBorder
        ),
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
