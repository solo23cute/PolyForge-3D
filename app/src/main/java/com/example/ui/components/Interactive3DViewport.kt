package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.mesh.AutoRigEngine
import com.example.mesh.HumanoidBoneId
import com.example.mesh.HumanoidRig
import com.example.mesh.PhysicsActionType
import com.example.mesh.PhysicsConfig
import com.example.mesh.PhysicsSandboxEngine
import com.example.mesh.PhysicsSimulationMode
import com.example.mesh.PhysicsTelemetry
import com.example.mesh.PhysicsWorldState
import com.example.mesh.PosedBoneTransform
import com.example.mesh.RigBone
import com.example.mesh.SkeletonAnimationClip
import com.example.model.CompiledMesh
import com.example.model.CustomTextureMap
import com.example.model.MaterialSpec
import com.example.model.ShaderStyle
import com.example.model.SurfaceTexturePattern
import com.example.model.Vec2
import com.example.model.Vec3
import com.example.model.ViewportRenderMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class CameraState(
    val yawDeg: Float = 38f,
    val pitchDeg: Float = 22f,
    val zoom: Float = 1.0f,
    val panX: Float = 0f,
    val panY: Float = 0f
)

enum class EnvironmentReflectionPreset(
    val label: String,
    val subtitle: String,
    val skyColor: Vec3,
    val horizonColor: Vec3,
    val groundColor: Vec3,
    val bgTop: Color,
    val bgHorizon: Color,
    val bgBottom: Color,
    val accentGlow: Color
) {
    STUDIO_SOFTBOX(
        label = "Studio Softbox",
        subtitle = "Clean dual-diffuser light tent",
        skyColor = Vec3(0.86f, 0.92f, 1.0f),
        horizonColor = Vec3(0.42f, 0.62f, 0.85f),
        groundColor = Vec3(0.11f, 0.15f, 0.23f),
        bgTop = Color(0xFF16213A),
        bgHorizon = Color(0xFF233658),
        bgBottom = Color(0xFF0A0F1C),
        accentGlow = Color(0xFF93C5FD)
    ),
    SUNSET(
        label = "Sunset",
        subtitle = "Warm golden hour twilight dome",
        skyColor = Vec3(0.98f, 0.66f, 0.44f),
        horizonColor = Vec3(1.0f, 0.46f, 0.28f),
        groundColor = Vec3(0.24f, 0.14f, 0.18f),
        bgTop = Color(0xFF1F163D),
        bgHorizon = Color(0xFF9D3D47),
        bgBottom = Color(0xFF170D19),
        accentGlow = Color(0xFFFBBF24)
    ),
    CYBERPUNK_NEON(
        label = "Cyberpunk Neon",
        subtitle = "Dual cyan-magenta synth horizon",
        skyColor = Vec3(0.18f, 0.92f, 1.0f),
        horizonColor = Vec3(0.86f, 0.26f, 0.96f),
        groundColor = Vec3(0.08f, 0.10f, 0.26f),
        bgTop = Color(0xFF0B0722),
        bgHorizon = Color(0xFF4C1D72),
        bgBottom = Color(0xFF070B19),
        accentGlow = Color(0xFF22D3EE)
    ),
    FOREST(
        label = "Forest",
        subtitle = "Misty pine canopy & emerald bounce",
        skyColor = Vec3(0.62f, 0.90f, 0.78f),
        horizonColor = Vec3(0.30f, 0.68f, 0.52f),
        groundColor = Vec3(0.10f, 0.22f, 0.15f),
        bgTop = Color(0xFF0D2120),
        bgHorizon = Color(0xFF205344),
        bgBottom = Color(0xFF091310),
        accentGlow = Color(0xFF6EE7B7)
    ),
    OVERCAST_SKY(
        label = "Soft Overcast",
        subtitle = "Neutral diffused skylight",
        skyColor = Vec3(0.92f, 0.95f, 1.0f),
        horizonColor = Vec3(0.68f, 0.76f, 0.86f),
        groundColor = Vec3(0.26f, 0.30f, 0.36f),
        bgTop = Color(0xFF212D3E),
        bgHorizon = Color(0xFF475A72),
        bgBottom = Color(0xFF0F151F),
        accentGlow = Color(0xFFE2E8F0)
    )
}

data class LightingSettings(
    val directionalIntensity: Float = 1.0f,
    val shadowStrength: Float = 0.65f,
    val environmentReflection: Float = 0.60f,
    val lightAzimuthDeg: Float = 38f,
    val lightElevationDeg: Float = 48f,
    val environmentPreset: EnvironmentReflectionPreset = EnvironmentReflectionPreset.STUDIO_SOFTBOX
)

data class ViewportRenderStats(
    val totalTriangles: Int = 0,
    val drawnTriangles: Int = 0,
    val totalVertices: Int = 0,
    val partCount: Int = 0,
    val materialCount: Int = 0,
    val estimatedMemoryKb: Float = 0f,
    val vertexToTriRatio: Float = 0f
) {
    val culledPercent: Int
        get() = if (totalTriangles > 0) {
            (((totalTriangles - drawnTriangles).coerceAtLeast(0) * 100f) / totalTriangles).toInt()
        } else {
            0
        }
}

private data class ScreenTriangle(
    val x0: Float, val y0: Float,
    val x1: Float, val y1: Float,
    val x2: Float, val y2: Float,
    val depth: Float,
    val fillColor: Color,
    val edgeColor: Color,
    val customTextureId: String? = null,
    val customTileScale: Float = 2.0f,
    val u0: Float = 0f, val v0: Float = 0f,
    val u1: Float = 0f, val v1: Float = 0f,
    val u2: Float = 0f, val v2: Float = 0f,
    val lightMulRgb: Int = 0x00FFFFFF,
    val lightAddRgb: Int = 0x00000000,
    val isHologram: Boolean = false
)

private data class PartBoundsNormalized(
    val center: Vec3,
    val radiusXZ: Float,
    val height: Float
)

@Composable
fun Interactive3DViewport(
    mesh: CompiledMesh,
    cameraState: CameraState,
    onCameraChange: (CameraState) -> Unit,
    renderMode: ViewportRenderMode,
    isTurntableActive: Boolean,
    isPanMode: Boolean,
    showGrid: Boolean,
    showAxes: Boolean,
    lighting: LightingSettings = LightingSettings(),
    rig: HumanoidRig? = null,
    animationClip: SkeletonAnimationClip = SkeletonAnimationClip.REST,
    isAnimationPlaying: Boolean = false,
    animationSpeed: Float = 1.0f,
    showSkeletonOverlay: Boolean = false,
    isPaintMode: Boolean = false,
    brushRadiusDp: Float = 36f,
    brushStrength: Float = 0.75f,
    brushColor: Color = Color(0xFF22D3EE),
    isEraser: Boolean = false,
    onPaintStroke: (Map<Int, Float>) -> Unit = {},
    physicsConfig: PhysicsConfig = PhysicsConfig(),
    physicsActionSignal: Int = 0,
    physicsActionType: PhysicsActionType = PhysicsActionType.NONE,
    onPhysicsTelemetry: (PhysicsTelemetry) -> Unit = {},
    onRenderStats: (ViewportRenderStats) -> Unit = {},
    showEnvironment: Boolean = true,
    extraYawDeg: Float = 0f,
    modifier: Modifier = Modifier
) {
    var autoYawOffset by remember { mutableFloatStateOf(0f) }
    var animPhase by remember { mutableFloatStateOf(0f) }
    var activeBrushScreenPos by remember { mutableStateOf<Offset?>(null) }
    var physicsWorld by remember(mesh, physicsConfig.mode, physicsConfig.arena) {
        mutableStateOf(
            PhysicsSandboxEngine.createWorld(
                mesh = mesh,
                mode = physicsConfig.mode,
                arena = physicsConfig.arena
            )
        )
    }

    val density = LocalDensity.current
    val latestCamera by rememberUpdatedState(cameraState)
    val latestIsPanMode by rememberUpdatedState(isPanMode)
    val latestOnCameraChange by rememberUpdatedState(onCameraChange)
    val latestIsPaintMode by rememberUpdatedState(isPaintMode)
    val latestBrushRadiusDp by rememberUpdatedState(brushRadiusDp)
    val latestBrushStrength by rememberUpdatedState(brushStrength)
    val latestOnPaintStroke by rememberUpdatedState(onPaintStroke)
    val latestPhysicsConfig by rememberUpdatedState(physicsConfig)
    val latestOnPhysicsTelemetry by rememberUpdatedState(onPhysicsTelemetry)
    val latestOnRenderStats by rememberUpdatedState(onRenderStats)
    val statsTracker = remember {
        object {
            var lastDrawn: Int = -1
            var lastTotal: Int = -1
            var lastMode: ViewportRenderMode? = null
            var lastEmitNs: Long = 0L
        }
    }
    val physicsTelemetryTracker = remember {
        object {
            var lastEmitNs: Long = 0L
        }
    }
    val paintCache = remember(mesh.vertexCount) {
        object {
            val screenX = FloatArray(mesh.vertexCount)
            val screenY = FloatArray(mesh.vertexCount)
            val depthZ = FloatArray(mesh.vertexCount)
            val frontVisible = BooleanArray(mesh.vertexCount)
            var valid = false
        }
    }

    val textureShaderCache = remember(mesh.materials) {
        val map = HashMap<String, Pair<CustomTextureMap, android.graphics.BitmapShader>>()
        for (mat in mesh.materials) {
            val tex = mat.customTexture ?: continue
            if (!map.containsKey(tex.id) && tex.argbPixels.size == tex.width * tex.height) {
                val bmp = android.graphics.Bitmap.createBitmap(
                    tex.argbPixels,
                    tex.width,
                    tex.height,
                    android.graphics.Bitmap.Config.ARGB_8888
                )
                val shader = android.graphics.BitmapShader(
                    bmp,
                    android.graphics.Shader.TileMode.REPEAT,
                    android.graphics.Shader.TileMode.REPEAT
                )
                map[tex.id] = tex to shader
            }
        }
        map
    }
    val nativeTexPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    }
    val nativeTexPath = remember { android.graphics.Path() }
    val nativeTexMatrix = remember { android.graphics.Matrix() }
    val polySrc = remember { FloatArray(6) }
    val polyDst = remember { FloatArray(6) }

    val vertexGroupIndexMap = remember(mesh) {
        IntArray(mesh.vertices.size) { 0 }.apply {
            mesh.groups.forEachIndexed { gIdx, group ->
                val vEnd = (group.startVertex + group.vertexCount).coerceAtMost(mesh.vertices.size)
                for (vi in group.startVertex until vEnd) {
                    this[vi] = gIdx
                }
            }
        }
    }

    val vertexBoneMap = remember(mesh, rig) {
        if (rig == null) {
            null
        } else {
            val map = arrayOfNulls<HumanoidBoneId>(mesh.vertices.size)
            mesh.groups.forEachIndexed { gIdx, group ->
                val boneId = rig.groupToBone.getOrNull(gIdx) ?: HumanoidBoneId.SPINE
                val vEnd = (group.startVertex + group.vertexCount).coerceAtMost(mesh.vertices.size)
                for (vi in group.startVertex until vEnd) {
                    map[vi] = boneId
                }
            }
            map
        }
    }

    val partBounds = remember(mesh) {
        val invRad = 1f / mesh.boundingRadius.coerceAtLeast(0.15f)
        mesh.groups.map { group ->
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            val vEnd = (group.startVertex + group.vertexCount).coerceAtMost(mesh.vertices.size)
            for (vi in group.startVertex until vEnd) {
                val p = (mesh.vertices[vi] - mesh.center) * invRad
                if (p.x < minX) minX = p.x
                if (p.y < minY) minY = p.y
                if (p.z < minZ) minZ = p.z
                if (p.x > maxX) maxX = p.x
                if (p.y > maxY) maxY = p.y
                if (p.z > maxZ) maxZ = p.z
            }
            if (minX.isInfinite()) {
                PartBoundsNormalized(Vec3(0f, 0f, 0f), 0.25f, 0.25f)
            } else {
                val cx = (minX + maxX) * 0.5f
                val cy = (minY + maxY) * 0.5f
                val cz = (minZ + maxZ) * 0.5f
                val rx = (maxX - minX) * 0.5f
                val rz = (maxZ - minZ) * 0.5f
                PartBoundsNormalized(
                    center = Vec3(cx, cy, cz),
                    radiusXZ = sqrt(rx * rx + rz * rz).coerceIn(0.10f, 1.2f),
                    height = (maxY - minY).coerceAtLeast(0.1f)
                )
            }
        }
    }

    LaunchedEffect(isTurntableActive) {
        if (!isTurntableActive) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L) {
                    val dt = (frameNs - lastNs) / 1_000_000_000f
                    autoYawOffset = (autoYawOffset + dt * 36f) % 360f
                }
                lastNs = frameNs
            }
        }
    }

    LaunchedEffect(rig, animationClip, isAnimationPlaying, animationSpeed) {
        if (rig == null || animationClip == SkeletonAnimationClip.REST) {
            animPhase = 0f
            return@LaunchedEffect
        }
        if (!isAnimationPlaying) return@LaunchedEffect
        val cycleHz = when (animationClip) {
            SkeletonAnimationClip.REST -> 0f
            SkeletonAnimationClip.IDLE -> 0.45f
            SkeletonAnimationClip.WALK -> 0.95f
            SkeletonAnimationClip.JUMP -> 0.78f
        }
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L) {
                    val dt = (frameNs - lastNs) / 1_000_000_000f
                    animPhase = (animPhase + dt * cycleHz * animationSpeed) % 1f
                }
                lastNs = frameNs
            }
        }
    }

    LaunchedEffect(physicsActionSignal) {
        if (physicsActionSignal <= 0) return@LaunchedEffect
        val cfg = latestPhysicsConfig
        val updated = when (physicsActionType) {
            PhysicsActionType.DROP -> PhysicsSandboxEngine.dropFromHeight(
                mesh = mesh,
                mode = cfg.mode,
                arena = cfg.arena,
                dropHeight = cfg.dropHeight,
                seed = physicsActionSignal
            )
            PhysicsActionType.TOSS -> {
                val angle = (physicsActionSignal % 6) * (PI.toFloat() / 3f)
                val impulse = Vec3(cos(angle) * 0.95f, 1.85f, sin(angle) * 0.95f)
                val spin = Vec3(sin(angle) * 3.8f, 2.2f, cos(angle) * 3.8f)
                PhysicsSandboxEngine.applyImpulse(
                    world = physicsWorld,
                    linearImpulse = impulse,
                    spinImpulse = spin,
                    scatterByPart = cfg.mode == PhysicsSimulationMode.LOOSE_PARTS
                )
            }
            PhysicsActionType.SHAKE -> PhysicsSandboxEngine.applyImpulse(
                world = physicsWorld,
                linearImpulse = Vec3(0.18f, 1.45f, -0.15f),
                spinImpulse = Vec3(2.4f, 1.8f, -2.1f),
                scatterByPart = true
            )
            PhysicsActionType.RESET -> PhysicsSandboxEngine.createWorld(
                mesh = mesh,
                mode = cfg.mode,
                arena = cfg.arena
            )
            PhysicsActionType.NONE -> physicsWorld
        }
        physicsWorld = updated
        latestOnPhysicsTelemetry(PhysicsSandboxEngine.computeTelemetry(updated, cfg))
    }

    LaunchedEffect(physicsConfig.enabled, physicsConfig.isPaused, mesh, physicsConfig.mode, physicsConfig.arena) {
        if (!physicsConfig.enabled) {
            latestOnPhysicsTelemetry(PhysicsTelemetry())
            return@LaunchedEffect
        }
        if (physicsConfig.isPaused) {
            latestOnPhysicsTelemetry(PhysicsSandboxEngine.computeTelemetry(physicsWorld, physicsConfig))
            return@LaunchedEffect
        }
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L) {
                    val dt = (frameNs - lastNs) / 1_000_000_000f
                    val nextWorld = PhysicsSandboxEngine.step(physicsWorld, dt, latestPhysicsConfig)
                    physicsWorld = nextWorld
                    if (frameNs - physicsTelemetryTracker.lastEmitNs >= 100_000_000L) {
                        physicsTelemetryTracker.lastEmitNs = frameNs
                        latestOnPhysicsTelemetry(PhysicsSandboxEngine.computeTelemetry(nextWorld, latestPhysicsConfig))
                    }
                }
                lastNs = frameNs
            }
        }
    }

    val currentYaw = cameraState.yawDeg + extraYawDeg + if (isTurntableActive) autoYawOffset else 0f

    Box(
        modifier = modifier
            .then(
                if (showEnvironment) {
                    Modifier.background(
                        Brush.radialGradient(
                            colors = listOf(
                                lighting.environmentPreset.bgTop,
                                lighting.environmentPreset.bgBottom
                            )
                        )
                    )
                } else {
                    Modifier
                }
            )
            // Unified multi-touch gesture handler: 1-finger paint/orbit/pan + 2-finger simultaneous pinch-zoom & pan
            .pointerInput(mesh.vertexCount) {
                fun emitPaintAt(touchPos: Offset) {
                    if (!paintCache.valid) return
                    val radiusPx = with(density) { latestBrushRadiusDp.dp.toPx() }.coerceAtLeast(12f)
                    val rSq = radiusPx * radiusPx
                    var maxFrontZ = Float.NEGATIVE_INFINITY
                    val candidateIndices = ArrayList<Int>()
                    val candidateDist = ArrayList<Float>()

                    for (vi in paintCache.screenX.indices) {
                        if (!paintCache.frontVisible[vi]) continue
                        val dx = paintCache.screenX[vi] - touchPos.x
                        val dy = paintCache.screenY[vi] - touchPos.y
                        val dSq = dx * dx + dy * dy
                        if (dSq <= rSq) {
                            candidateIndices.add(vi)
                            candidateDist.add(sqrt(dSq))
                            val z = paintCache.depthZ[vi]
                            if (z > maxFrontZ) maxFrontZ = z
                        }
                    }

                    if (candidateIndices.isEmpty()) return
                    val hitWeights = HashMap<Int, Float>()
                    for (idx in candidateIndices.indices) {
                        val vi = candidateIndices[idx]
                        if (paintCache.depthZ[vi] >= maxFrontZ - 0.42f) {
                            val dist = candidateDist[idx]
                            val falloff = (1f - dist / radiusPx).coerceIn(0.08f, 1f)
                            hitWeights[vi] = (falloff * latestBrushStrength).coerceIn(0f, 1f)
                        }
                    }
                    if (hitWeights.isNotEmpty()) {
                        latestOnPaintStroke(hitWeights)
                    }
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var maxDragPx = 0f
                    var multiTouchSeen = false
                    if (latestIsPaintMode) {
                        activeBrushScreenPos = down.position
                        emitPaintAt(down.position)
                    }
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount == 0) {
                            activeBrushScreenPos = null
                            break
                        }
                        if (pressedCount >= 2) multiTouchSeen = true
                        event.changes.firstOrNull()?.let { ch ->
                            val d = (ch.position - down.position).getDistance()
                            if (d > maxDragPx) maxDragPx = d
                        }

                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val cam = latestCamera

                        if (pressedCount >= 2) {
                            activeBrushScreenPos = null
                            val newZoom = (cam.zoom * zoomChange).coerceIn(0.40f, 3.60f)
                            val newPanX = (cam.panX + panChange.x).coerceIn(-420f, 420f)
                            val newPanY = (cam.panY + panChange.y).coerceIn(-420f, 420f)
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                latestOnCameraChange(
                                    cam.copy(
                                        zoom = newZoom,
                                        panX = newPanX,
                                        panY = newPanY
                                    )
                                )
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } else if (latestIsPaintMode) {
                            val primary = event.changes.firstOrNull { it.pressed }
                            if (primary != null) {
                                activeBrushScreenPos = primary.position
                                if (primary.positionChanged()) {
                                    emitPaintAt(primary.position)
                                    primary.consume()
                                }
                            }
                        } else if (panChange != Offset.Zero) {
                            if (latestIsPanMode) {
                                latestOnCameraChange(
                                    cam.copy(
                                        panX = (cam.panX + panChange.x).coerceIn(-420f, 420f),
                                        panY = (cam.panY + panChange.y).coerceIn(-420f, 420f)
                                    )
                                )
                            } else {
                                latestOnCameraChange(
                                    cam.copy(
                                        yawDeg = (cam.yawDeg - panChange.x * 0.42f) % 360f,
                                        pitchDeg = (cam.pitchDeg + panChange.y * 0.35f).coerceIn(-82f, 82f)
                                    )
                                )
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (!multiTouchSeen && !latestIsPaintMode && latestPhysicsConfig.enabled && maxDragPx < 14f) {
                        val nx = ((down.position.x / size.width.coerceAtLeast(1)) - 0.5f) * 1.4f
                        physicsWorld = PhysicsSandboxEngine.applyImpulse(
                            world = physicsWorld,
                            linearImpulse = Vec3(-nx * 0.55f, 1.55f, 0.28f),
                            spinImpulse = Vec3(1.6f, 1.1f, -nx * 2.2f),
                            scatterByPart = latestPhysicsConfig.mode == PhysicsSimulationMode.LOOSE_PARTS
                        )
                    }
                    activeBrushScreenPos = null
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f + cameraState.panX
            val cy = size.height * 0.52f + cameraState.panY
            val baseScale = min(size.width, size.height) * 0.33f * cameraState.zoom
            val yawRad = currentYaw * PI.toFloat() / 180f
            val pitchRad = cameraState.pitchDeg * PI.toFloat() / 180f

            val cyaw = cos(yawRad); val syaw = sin(yawRad)
            val cp = cos(pitchRad); val sp = sin(pitchRad)
            val camDist = 3.6f

            fun transformPoint(v: Vec3): Vec3 {
                val x1 = v.x * cyaw + v.z * syaw
                val z1 = -v.x * syaw + v.z * cyaw
                val y2 = v.y * cp - z1 * sp
                val z2 = v.y * sp + z1 * cp
                return Vec3(x1, y2, z2)
            }

            fun project(p: Vec3): Offset {
                val denom = (camDist - p.z).coerceAtLeast(0.45f)
                val f = camDist / denom
                return Offset(cx + p.x * baseScale * f, cy - p.y * baseScale * f)
            }

            if (showEnvironment) {
                val horizonY = (size.height * (0.50f + sin(pitchRad) * 0.34f)).coerceIn(size.height * 0.18f, size.height * 0.82f)
                drawEnvironmentSkybox(
                    preset = lighting.environmentPreset,
                    horizonY = horizonY,
                    yawRad = yawRad,
                    lightAzimuthDeg = lighting.lightAzimuthDeg,
                    lightElevationDeg = lighting.lightElevationDeg,
                    envReflection = lighting.environmentReflection
                )
            }

            val invRad = 1f / mesh.boundingRadius.coerceAtLeast(0.15f)
            val floorY = ((mesh.boundsMin.y - mesh.center.y) * invRad).coerceIn(-1.4f, 0f)

            if (showGrid) {
                drawReferenceGrid(floorY, ::transformPoint, ::project)
            }

            if (physicsConfig.enabled) {
                drawSandboxArenaBounds(
                    floorY = floorY,
                    radius = physicsWorld.arenaRadius,
                    transform = ::transformPoint,
                    project = ::project
                )
            }

            // World-space directional light vector controlled by azimuth & elevation
            val azRad = lighting.lightAzimuthDeg * PI.toFloat() / 180f
            val elRad = lighting.lightElevationDeg * PI.toFloat() / 180f
            val worldKeyLight = Vec3(
                x = cos(elRad) * sin(azRad),
                y = sin(elRad),
                z = cos(elRad) * cos(azRad)
            ).normalized()

            // Evaluate skeletal animation pose when rigged (disabled while physics sandbox drives transforms)
            val evaluatedPose = if (rig != null && !physicsConfig.enabled) {
                AutoRigEngine.evaluatePose(rig, animationClip, animPhase)
            } else {
                null
            }
            val heightLift = evaluatedPose?.rootHeightLiftNormalized ?: 0f

            val activePhysicsWorld = if (physicsConfig.enabled) physicsWorld else null
            val shadowPartBounds = if (activePhysicsWorld != null) {
                if (activePhysicsWorld.mode == PhysicsSimulationMode.RIGID_BODY && activePhysicsWorld.bodies.isNotEmpty()) {
                    val rb = activePhysicsWorld.bodies[0]
                    val offset = rb.pos - rb.localCenter
                    partBounds.map { pb ->
                        val rotatedCenter = PhysicsSandboxEngine.rotateEuler(pb.center - rb.localCenter, rb.rotRad) + rb.pos
                        pb.copy(center = rotatedCenter)
                    } + activePhysicsWorld.propBodies.map { prop ->
                        PartBoundsNormalized(
                            center = prop.pos,
                            radiusXZ = prop.radius * 0.9f,
                            height = prop.halfExtents.y * 2f
                        )
                    }
                } else {
                    partBounds.mapIndexed { idx, pb ->
                        val body = activePhysicsWorld.bodies.getOrNull(idx)
                        if (body != null) pb.copy(center = body.pos) else pb
                    } + activePhysicsWorld.propBodies.map { prop ->
                        PartBoundsNormalized(
                            center = prop.pos,
                            radiusXZ = prop.radius * 0.9f,
                            height = prop.halfExtents.y * 2f
                        )
                    }
                }
            } else {
                partBounds
            }

            // Cast soft directional ground shadows onto floorY before drawing mesh
            if (lighting.shadowStrength > 0.02f && renderMode != ViewportRenderMode.WIREFRAME) {
                drawCastGroundShadows(
                    partBounds = shadowPartBounds,
                    floorY = floorY,
                    worldLight = worldKeyLight,
                    shadowStrength = lighting.shadowStrength,
                    heightLift = heightLift,
                    transform = ::transformPoint,
                    project = ::project
                )
            }

            // Transform directional & rim lights into view space to match transformed normals
            val viewKeyLight = transformPoint(worldKeyLight).normalized()
            val worldRimLight = Vec3(-worldKeyLight.x * 0.8f, 0.35f, -worldKeyLight.z * 0.8f).normalized()
            val viewRimLight = transformPoint(worldRimLight).normalized()
            val viewDir = Vec3(0f, 0f, 1f)

            val projectedList = ArrayList<ScreenTriangle>(mesh.triangles.size + 80)
            val boneMap = vertexBoneMap
            val boneTransforms = evaluatedPose?.boneTransforms
            paintCache.frontVisible.fill(false)

            fun applyPhysicsToNormalized(vi: Int, vNorm: Vec3): Vec3 {
                val world = activePhysicsWorld ?: return vNorm
                val bodyIdx = if (world.mode == PhysicsSimulationMode.RIGID_BODY) 0 else vertexGroupIndexMap.getOrElse(vi) { 0 }
                val body = world.bodies.getOrNull(bodyIdx) ?: return vNorm
                val rel = vNorm - body.localCenter
                return PhysicsSandboxEngine.rotateEuler(rel, body.rotRad) + body.pos
            }

            for ((triIdx, tri) in mesh.triangles.withIndex()) {
                val raw0 = if (boneMap != null && boneTransforms != null) {
                    val bt = boneTransforms[boneMap[tri.i0]]
                    bt?.transformPoint(mesh.vertices[tri.i0]) ?: mesh.vertices[tri.i0]
                } else {
                    mesh.vertices[tri.i0]
                }
                val raw1 = if (boneMap != null && boneTransforms != null) {
                    val bt = boneTransforms[boneMap[tri.i1]]
                    bt?.transformPoint(mesh.vertices[tri.i1]) ?: mesh.vertices[tri.i1]
                } else {
                    mesh.vertices[tri.i1]
                }
                val raw2 = if (boneMap != null && boneTransforms != null) {
                    val bt = boneTransforms[boneMap[tri.i2]]
                    bt?.transformPoint(mesh.vertices[tri.i2]) ?: mesh.vertices[tri.i2]
                } else {
                    mesh.vertices[tri.i2]
                }

                val v0 = applyPhysicsToNormalized(tri.i0, (raw0 - mesh.center) * invRad)
                val v1 = applyPhysicsToNormalized(tri.i1, (raw1 - mesh.center) * invRad)
                val v2 = applyPhysicsToNormalized(tri.i2, (raw2 - mesh.center) * invRad)

                val p0 = transformPoint(v0)
                val p1 = transformPoint(v1)
                val p2 = transformPoint(v2)

                val faceNormal = (p1 - p0).cross(p2 - p0)
                val isFrontFacing = faceNormal.z > 0f
                if (renderMode != ViewportRenderMode.WIREFRAME && !isFrontFacing) continue

                val n = faceNormal.normalized()
                val s0 = project(p0)
                val s1 = project(p1)
                val s2 = project(p2)

                if (isFrontFacing) {
                    if (tri.i0 in paintCache.screenX.indices) {
                        paintCache.screenX[tri.i0] = s0.x
                        paintCache.screenY[tri.i0] = s0.y
                        paintCache.depthZ[tri.i0] = p0.z
                        paintCache.frontVisible[tri.i0] = true
                    }
                    if (tri.i1 in paintCache.screenX.indices) {
                        paintCache.screenX[tri.i1] = s1.x
                        paintCache.screenY[tri.i1] = s1.y
                        paintCache.depthZ[tri.i1] = p1.z
                        paintCache.frontVisible[tri.i1] = true
                    }
                    if (tri.i2 in paintCache.screenX.indices) {
                        paintCache.screenX[tri.i2] = s2.x
                        paintCache.screenY[tri.i2] = s2.y
                        paintCache.depthZ[tri.i2] = p2.z
                        paintCache.frontVisible[tri.i2] = true
                    }
                }

                val uv0 = mesh.uvs.getOrNull(tri.uv0) ?: Vec2(0f, 0f)
                val uv1 = mesh.uvs.getOrNull(tri.uv1) ?: Vec2(0.5f, 0f)
                val uv2 = mesh.uvs.getOrNull(tri.uv2) ?: Vec2(0.5f, 1f)
                val avgUv = Vec2((uv0.u + uv1.u + uv2.u) / 3f, (uv0.v + uv1.v + uv2.v) / 3f)

                val mat = mesh.materials[tri.materialIndex]
                val vc0 = mesh.vertexColors.getOrElse(tri.i0) { 0 }
                val vc1 = mesh.vertexColors.getOrElse(tri.i1) { 0 }
                val vc2 = mesh.vertexColors.getOrElse(tri.i2) { 0 }

                val fillColor = shadeTriangle(
                    mat = mat,
                    vc0 = vc0,
                    vc1 = vc1,
                    vc2 = vc2,
                    normal = n,
                    keyLight = viewKeyLight,
                    rimLight = viewRimLight,
                    viewDir = viewDir,
                    uv = avgUv,
                    worldPos = (v0 + v1 + v2) * (1f / 3f),
                    triIdx = triIdx,
                    lighting = lighting
                )

                val customTex = mat.customTexture
                var lightMulRgb = 0x00FFFFFF
                var lightAddRgb = 0x00000000
                if (customTex != null) {
                    val whiteMat = mat.copy(
                        r = 1f,
                        g = 1f,
                        b = 1f,
                        texturePattern = SurfaceTexturePattern.SMOOTH,
                        customTexture = null
                    )
                    val litWhite = shadeTriangle(
                        mat = whiteMat,
                        vc0 = vc0,
                        vc1 = vc1,
                        vc2 = vc2,
                        normal = n,
                        keyLight = viewKeyLight,
                        rimLight = viewRimLight,
                        viewDir = viewDir,
                        uv = avgUv,
                        worldPos = (v0 + v1 + v2) * (1f / 3f),
                        triIdx = triIdx,
                        lighting = lighting
                    )
                    val mr = (litWhite.red.coerceIn(0.08f, 1.0f) * 255f).toInt().coerceIn(0, 255)
                    val mg = (litWhite.green.coerceIn(0.08f, 1.0f) * 255f).toInt().coerceIn(0, 255)
                    val mb = (litWhite.blue.coerceIn(0.08f, 1.0f) * 255f).toInt().coerceIn(0, 255)
                    lightMulRgb = (mr shl 16) or (mg shl 8) or mb
                    val specBoost = max(0f, n.dot((viewKeyLight + viewDir).normalized()))
                        .pow((1f - mat.roughness) * 40f + 4f) *
                        (0.14f + 0.55f * mat.metallic) * lighting.directionalIntensity
                    val addVal = (specBoost.coerceIn(0f, 0.70f) * 255f).toInt().coerceIn(0, 255)
                    lightAddRgb = (addVal shl 16) or (addVal shl 8) or addVal
                }

                val edgeColor = when {
                    mat.shaderStyle == ShaderStyle.TOON_CEL && renderMode == ViewportRenderMode.SHADED -> Color(0x55040710)
                    mat.shaderStyle == ShaderStyle.HOLOGRAM -> Color(0x9922D3EE)
                    renderMode == ViewportRenderMode.SHADED -> fillColor
                    renderMode == ViewportRenderMode.SHADED_WIRE -> Color(0x9922D3EE)
                    else -> Color(0xFF22D3EE)
                }

                projectedList.add(
                    ScreenTriangle(
                        x0 = s0.x, y0 = s0.y,
                        x1 = s1.x, y1 = s1.y,
                        x2 = s2.x, y2 = s2.y,
                        depth = (p0.z + p1.z + p2.z) / 3f,
                        fillColor = fillColor,
                        edgeColor = edgeColor,
                        customTextureId = customTex?.id,
                        customTileScale = customTex?.tileScale ?: 2.0f,
                        u0 = uv0.u, v0 = uv0.v,
                        u1 = uv1.u, v1 = uv1.v,
                        u2 = uv2.u, v2 = uv2.v,
                        lightMulRgb = lightMulRgb,
                        lightAddRgb = lightAddRgb,
                        isHologram = mat.shaderStyle == ShaderStyle.HOLOGRAM
                    )
                )
            }

            // Project & shade sandbox obstacle/crate props when Physics Mode is enabled
            if (activePhysicsWorld != null) {
                val boxVerts = PhysicsSandboxEngine.unitBoxVertices
                val boxTris = PhysicsSandboxEngine.unitBoxTriangles
                activePhysicsWorld.propBodies.forEachIndexed { pIdx, prop ->
                    val mat = PhysicsSandboxEngine.propMaterial(prop)
                    val ext = prop.halfExtents
                    val worldBoxPts = boxVerts.map { bv ->
                        val scaled = Vec3(bv.x * ext.x, bv.y * ext.y, bv.z * ext.z)
                        PhysicsSandboxEngine.rotateEuler(scaled, prop.rotRad) + prop.pos
                    }
                    boxTris.forEachIndexed { bTriIdx, indices ->
                        val w0 = worldBoxPts[indices[0]]
                        val w1 = worldBoxPts[indices[1]]
                        val w2 = worldBoxPts[indices[2]]
                        val p0 = transformPoint(w0)
                        val p1 = transformPoint(w1)
                        val p2 = transformPoint(w2)
                        val faceNormal = (p1 - p0).cross(p2 - p0)
                        if (renderMode != ViewportRenderMode.WIREFRAME && faceNormal.z <= 0f) return@forEachIndexed

                        val s0 = project(p0)
                        val s1 = project(p1)
                        val s2 = project(p2)
                        val fillColor = shadeTriangle(
                            mat = mat,
                            vc0 = 0,
                            vc1 = 0,
                            vc2 = 0,
                            normal = faceNormal.normalized(),
                            keyLight = viewKeyLight,
                            rimLight = viewRimLight,
                            viewDir = viewDir,
                            uv = Vec2(0.5f, 0.5f),
                            worldPos = (w0 + w1 + w2) * (1f / 3f),
                            triIdx = pIdx * 12 + bTriIdx,
                            lighting = lighting
                        )
                        val edgeColor = when (renderMode) {
                            ViewportRenderMode.SHADED -> Color(0x44020617)
                            ViewportRenderMode.SHADED_WIRE -> Color(0x99F59E0B)
                            ViewportRenderMode.WIREFRAME -> Color(prop.colorArgb)
                        }
                        projectedList.add(
                            ScreenTriangle(
                                s0.x, s0.y, s1.x, s1.y, s2.x, s2.y,
                                depth = (p0.z + p1.z + p2.z) / 3f,
                                fillColor = fillColor,
                                edgeColor = edgeColor
                            )
                        )
                    }
                }
            }

            paintCache.valid = true

            projectedList.sortBy { it.depth }

            val path = Path()
            val nativeCanvas = drawContext.canvas.nativeCanvas
            for (tri in projectedList) {
                path.reset()
                path.moveTo(tri.x0, tri.y0)
                path.lineTo(tri.x1, tri.y1)
                path.lineTo(tri.x2, tri.y2)
                path.close()

                if (renderMode != ViewportRenderMode.WIREFRAME) {
                    val texEntry = tri.customTextureId?.let { textureShaderCache[it] }
                    var drewTextured = false
                    if (texEntry != null) {
                        val (tex, shader) = texEntry
                        val tw = tex.width.toFloat() / tri.customTileScale.coerceAtLeast(0.5f)
                        val th = tex.height.toFloat() / tri.customTileScale.coerceAtLeast(0.5f)
                        polySrc[0] = tri.u0 * tw
                        polySrc[1] = (1f - tri.v0) * th
                        polySrc[2] = tri.u1 * tw
                        polySrc[3] = (1f - tri.v1) * th
                        polySrc[4] = tri.u2 * tw
                        polySrc[5] = (1f - tri.v2) * th
                        polyDst[0] = tri.x0
                        polyDst[1] = tri.y0
                        polyDst[2] = tri.x1
                        polyDst[3] = tri.y1
                        polyDst[4] = tri.x2
                        polyDst[5] = tri.y2

                        if (nativeTexMatrix.setPolyToPoly(polySrc, 0, polyDst, 0, 3)) {
                            shader.setLocalMatrix(nativeTexMatrix)
                            nativeTexPaint.shader = shader
                            nativeTexPaint.colorFilter = android.graphics.LightingColorFilter(
                                tri.lightMulRgb,
                                tri.lightAddRgb
                            )
                            nativeTexPaint.alpha = if (tri.isHologram) 200 else 255
                            nativeTexPath.reset()
                            nativeTexPath.moveTo(tri.x0, tri.y0)
                            nativeTexPath.lineTo(tri.x1, tri.y1)
                            nativeTexPath.lineTo(tri.x2, tri.y2)
                            nativeTexPath.close()
                            nativeCanvas.drawPath(nativeTexPath, nativeTexPaint)
                            drewTextured = true
                        }
                    }
                    if (!drewTextured) {
                        drawPath(path = path, color = tri.fillColor, style = Fill)
                    }
                }
                if (renderMode == ViewportRenderMode.SHADED_WIRE) {
                    drawPath(path = path, color = tri.edgeColor, style = Stroke(width = 1.1f))
                } else if (renderMode == ViewportRenderMode.WIREFRAME) {
                    drawPath(path = path, color = tri.edgeColor, style = Stroke(width = 1.4f))
                } else if (tri.edgeColor != tri.fillColor) {
                    drawPath(path = path, color = tri.edgeColor, style = Stroke(width = 0.8f))
                }
            }

            if (activePhysicsWorld != null && activePhysicsWorld.recentImpacts.isNotEmpty()) {
                for (imp in activePhysicsWorld.recentImpacts) {
                    val t = (imp.ageSec / 0.55f).coerceIn(0f, 1f)
                    val alpha = ((1f - t) * imp.intensity * 0.85f).coerceIn(0f, 0.9f)
                    val r = 10f + t * 34f * imp.intensity
                    val centerPt = project(transformPoint(imp.pos))
                    drawCircle(
                        color = Color(0xFFFBBF24).copy(alpha = alpha),
                        radius = r,
                        center = centerPt,
                        style = Stroke(width = 2.4f)
                    )
                }
            }

            if (showSkeletonOverlay && rig != null && !physicsConfig.enabled) {
                val bonesToDraw = evaluatedPose?.posedBones ?: rig.bones
                drawSkeletonOverlay(
                    bones = bonesToDraw,
                    meshCenter = mesh.center,
                    invRad = invRad,
                    transform = ::transformPoint,
                    project = ::project
                )
            }

            if (showAxes) {
                drawAxesGizmo(yawRad, pitchRad)
            }

            val brushCenter = activeBrushScreenPos
            if (isPaintMode && brushCenter != null) {
                val rPx = brushRadiusDp.dp.toPx()
                val reticleColor = if (isEraser) Color.White else brushColor
                drawCircle(
                    color = reticleColor.copy(alpha = 0.18f),
                    radius = rPx,
                    center = brushCenter,
                    style = Fill
                )
                drawCircle(
                    color = reticleColor,
                    radius = rPx,
                    center = brushCenter,
                    style = Stroke(width = 2.2f)
                )
            }

            val nowNs = System.nanoTime()
            val drawnCount = projectedList.size
            val totalTris = mesh.triangleCount
            val shouldEmitStats = statsTracker.lastTotal != totalTris ||
                statsTracker.lastMode != renderMode ||
                (drawnCount != statsTracker.lastDrawn && (nowNs - statsTracker.lastEmitNs) >= 180_000_000L)
            if (shouldEmitStats) {
                statsTracker.lastDrawn = drawnCount
                statsTracker.lastTotal = totalTris
                statsTracker.lastMode = renderMode
                statsTracker.lastEmitNs = nowNs
                val estBytes = mesh.vertexCount * 32f + totalTris * 12f
                val vRatio = if (totalTris > 0) mesh.vertexCount.toFloat() / totalTris.toFloat() else 0f
                latestOnRenderStats(
                    ViewportRenderStats(
                        totalTriangles = totalTris,
                        drawnTriangles = drawnCount,
                        totalVertices = mesh.vertexCount,
                        partCount = mesh.partCount,
                        materialCount = mesh.materials.size,
                        estimatedMemoryKb = estBytes / 1024f,
                        vertexToTriRatio = vRatio
                    )
                )
            }
        }
    }
}

private fun DrawScope.drawSkeletonOverlay(
    bones: List<RigBone>,
    meshCenter: Vec3,
    invRad: Float,
    transform: (Vec3) -> Vec3,
    project: (Vec3) -> Offset
) {
    for (bone in bones) {
        val hNorm = (bone.headPos - meshCenter) * invRad
        val tNorm = (bone.tailPos - meshCenter) * invRad
        val pHead = project(transform(hNorm))
        val pTail = project(transform(tNorm))

        val boneColor = when {
            bone.id.name.startsWith("LEFT_") -> Color(0xFF22D3EE)
            bone.id.name.startsWith("RIGHT_") -> Color(0xFFA78BFA)
            else -> Color(0xFFF59E0B)
        }

        drawLine(
            color = Color(0xAA040710),
            start = pHead,
            end = pTail,
            strokeWidth = 7f
        )
        drawLine(
            color = boneColor,
            start = pHead,
            end = pTail,
            strokeWidth = 3.6f
        )
        drawCircle(
            color = Color(0xFF040710),
            radius = 7f,
            center = pHead
        )
        drawCircle(
            color = boneColor,
            radius = 5f,
            center = pHead
        )
        drawCircle(
            color = Color.White,
            radius = 3.2f,
            center = pTail
        )
    }
}

private fun DrawScope.drawCastGroundShadows(
    partBounds: List<PartBoundsNormalized>,
    floorY: Float,
    worldLight: Vec3,
    shadowStrength: Float,
    heightLift: Float,
    transform: (Vec3) -> Vec3,
    project: (Vec3) -> Offset
) {
    val ly = worldLight.y.coerceAtLeast(0.32f)
    val lxOverLy = worldLight.x / ly
    val lzOverLy = worldLight.z / ly
    val path = Path()
    val liftClamped = heightLift.coerceIn(-0.15f, 0.5f)
    val liftAlphaScale = (1f - max(0f, liftClamped) * 0.9f).coerceIn(0.35f, 1.1f)
    val liftRadiusScale = (1f - max(0f, liftClamped) * 0.35f).coerceIn(0.75f, 1.05f)

    // Soft penumbra pass followed by denser umbra pass per part
    for (pass in 0..1) {
        val spread = (if (pass == 0) 1.30f else 0.88f) * liftRadiusScale
        val alpha = if (pass == 0) {
            (0.18f * shadowStrength * liftAlphaScale).coerceIn(0f, 0.35f)
        } else {
            (0.32f * shadowStrength * liftAlphaScale).coerceIn(0f, 0.55f)
        }
        val shadowColor = Color(0xFF020409).copy(alpha = alpha)

        for (part in partBounds) {
            val hAboveFloor = (part.center.y + liftClamped - floorY).coerceAtLeast(0.05f)
            val shadowCenterX = part.center.x - lxOverLy * hAboveFloor
            val shadowCenterZ = part.center.z - lzOverLy * hAboveFloor
            val r = (part.radiusXZ * spread + hAboveFloor * 0.08f).coerceIn(0.10f, 1.65f)

            val segments = 14
            path.reset()
            for (s in 0 until segments) {
                val a = s.toFloat() / segments * 2f * PI.toFloat()
                val wx = shadowCenterX + cos(a) * r
                val wz = shadowCenterZ + sin(a) * r
                val pt = project(transform(Vec3(wx, floorY + 0.002f, wz)))
                if (s == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            path.close()
            drawPath(path = path, color = shadowColor, style = Fill)
        }
    }
}

private fun sampleEnvironmentReflection(
    normal: Vec3,
    viewDir: Vec3,
    roughness: Float,
    metallic: Float,
    envAmount: Float,
    preset: EnvironmentReflectionPreset
): Vec3 {
    if (envAmount <= 0.001f) return Vec3(0f, 0f, 0f)
    val nDotV = max(0f, normal.dot(viewDir))
    // Reflection vector R = 2(N·V)N - V
    val rx = 2f * nDotV * normal.x - viewDir.x
    val ry = 2f * nDotV * normal.y - viewDir.y
    val rz = 2f * nDotV * normal.z - viewDir.z

    val skyMix = ((ry + 1f) * 0.5f).coerceIn(0f, 1f)
    val horizonBand = (1f - abs(ry)).pow(2.4f)
    val envR = preset.groundColor.x * (1f - skyMix) + preset.skyColor.x * skyMix + preset.horizonColor.x * horizonBand * 0.55f
    val envG = preset.groundColor.y * (1f - skyMix) + preset.skyColor.y * skyMix + preset.horizonColor.y * horizonBand * 0.55f
    val envB = preset.groundColor.z * (1f - skyMix) + preset.skyColor.z * skyMix + preset.horizonColor.z * horizonBand * 0.55f

    // Glossy & metallic surfaces catch stronger IBL reflections, boosted by grazing Fresnel
    val fresnel = (1f - nDotV).pow(2.5f)
    val gloss = (1f - roughness * 0.72f).coerceIn(0.15f, 1f)
    val weight = envAmount * gloss * (0.22f + 0.58f * metallic + 0.35f * fresnel) * (0.85f + 0.15f * abs(rx + rz))
    return Vec3(envR * weight, envG * weight, envB * weight)
}

private fun shadeTriangle(
    mat: MaterialSpec,
    vc0: Int,
    vc1: Int,
    vc2: Int,
    normal: Vec3,
    keyLight: Vec3,
    rimLight: Vec3,
    viewDir: Vec3,
    uv: Vec2,
    worldPos: Vec3,
    triIdx: Int,
    lighting: LightingSettings
): Color {
    val texFactor = when (mat.texturePattern) {
        SurfaceTexturePattern.SMOOTH -> 1.0f
        SurfaceTexturePattern.BRUSHED_METAL -> {
            val stripe = sin(uv.v * 42f + worldPos.y * 18f) * 0.08f
            1.0f + stripe
        }
        SurfaceTexturePattern.CARBON_GRID -> {
            val gx = floor(uv.u * 14f).toInt()
            val gy = floor(uv.v * 14f).toInt()
            if ((gx + gy) % 2 == 0) 1.08f else 0.84f
        }
        SurfaceTexturePattern.STONE_NOISE -> {
            val hash = (((triIdx * 2654435761L) ushr 16) and 0xFF).toFloat() / 255f
            0.85f + hash * 0.28f
        }
        SurfaceTexturePattern.CIRCUIT_TECH -> {
            val line = (abs(sin(uv.u * 24f)) > 0.92f) || (abs(cos(uv.v * 24f)) > 0.92f)
            if (line) 1.24f else 0.92f
        }
        SurfaceTexturePattern.WOOD_GRAIN -> {
            val wave = sin(worldPos.y * 26f + sin(worldPos.x * 11f + uv.u * 6f) * 1.7f)
            0.84f + (wave * 0.5f + 0.5f) * 0.28f
        }
    }

    val baseR: Float
    val baseG: Float
    val baseB: Float
    val customTex = mat.customTexture
    if (vc0 == 0 && vc1 == 0 && vc2 == 0) {
        if (customTex != null && customTex.argbPixels.size == customTex.width * customTex.height) {
            val scale = customTex.tileScale.coerceIn(0.5f, 8f)
            val su = ((uv.u * scale) % 1f + 1f) % 1f
            val sv = ((uv.v * scale) % 1f + 1f) % 1f
            val px = (su * (customTex.width - 1)).toInt().coerceIn(0, customTex.width - 1)
            val py = ((1f - sv) * (customTex.height - 1)).toInt().coerceIn(0, customTex.height - 1)
            val texArgb = customTex.argbPixels[py * customTex.width + px]
            baseR = ((texArgb ushr 16) and 0xFF) / 255f
            baseG = ((texArgb ushr 8) and 0xFF) / 255f
            baseB = (texArgb and 0xFF) / 255f
        } else {
            baseR = mat.r
            baseG = mat.g
            baseB = mat.b
        }
    } else {
        fun chR(vc: Int) = if (vc != 0) ((vc ushr 16) and 0xFF) / 255f else mat.r
        fun chG(vc: Int) = if (vc != 0) ((vc ushr 8) and 0xFF) / 255f else mat.g
        fun chB(vc: Int) = if (vc != 0) (vc and 0xFF) / 255f else mat.b
        baseR = (chR(vc0) + chR(vc1) + chR(vc2)) / 3f
        baseG = (chG(vc0) + chG(vc1) + chG(vc2)) / 3f
        baseB = (chB(vc0) + chB(vc1) + chB(vc2)) / 3f
    }

    val br = (baseR * texFactor).coerceIn(0f, 1f)
    val bg = (baseG * texFactor).coerceIn(0f, 1f)
    val bb = (baseB * texFactor).coerceIn(0f, 1f)

    if (mat.emissive) {
        return Color(
            red = (br * 1.15f).coerceIn(0f, 1f),
            green = (bg * 1.15f).coerceIn(0f, 1f),
            blue = (bb * 1.15f).coerceIn(0f, 1f),
            alpha = 1f
        )
    }

    val keyDiff = max(0f, normal.dot(keyLight))
    val rimDiff = max(0f, normal.dot(rimLight))
    val fresnel = (1f - max(0f, normal.dot(viewDir))).pow(2.2f)
    val halfVec = (keyLight + viewDir).normalized()
    val specPow = (1f - mat.roughness) * 44f + 4f
    val spec = max(0f, normal.dot(halfVec)).pow(specPow) *
        (0.18f + 0.75f * mat.metallic) *
        lighting.directionalIntensity

    // Self-shadow contrast deepens ambient trough as shadowStrength approaches 1.0
    val ambientBase = (0.44f - 0.30f * lighting.shadowStrength).coerceIn(0.10f, 0.45f)
    val rimWeight = (0.34f - 0.14f * lighting.shadowStrength).coerceIn(0.14f, 0.34f)
    val env = sampleEnvironmentReflection(
        normal = normal,
        viewDir = viewDir,
        roughness = mat.roughness,
        metallic = mat.metallic,
        envAmount = lighting.environmentReflection,
        preset = lighting.environmentPreset
    )

    return when (mat.shaderStyle) {
        ShaderStyle.PBR_STANDARD -> {
            val diffuseWeight = (1f - mat.metallic * 0.55f)
            val intensity = (ambientBase + 0.75f * lighting.directionalIntensity * keyDiff * diffuseWeight + rimDiff * rimWeight)
                .coerceIn(0.08f, 1.65f)
            Color(
                red = (br * intensity + spec * (0.5f + 0.5f * br) + env.x * (0.4f + 0.6f * br)).coerceIn(0f, 1f),
                green = (bg * intensity + spec * (0.5f + 0.5f * bg) + env.y * (0.4f + 0.6f * bg)).coerceIn(0f, 1f),
                blue = (bb * intensity + spec * (0.5f + 0.5f * bb) + env.z * (0.4f + 0.6f * bb)).coerceIn(0f, 1f),
                alpha = 1f
            )
        }
        ShaderStyle.TOON_CEL -> {
            val lit = keyDiff * lighting.directionalIntensity
            val shadowBand = (0.58f - 0.30f * lighting.shadowStrength).coerceIn(0.22f, 0.60f)
            val band = when {
                lit > 0.72f -> 1.08f
                lit > 0.36f -> 0.76f
                else -> shadowBand
            }
            val toonSpec = if (spec > 0.28f) 0.35f else 0f
            Color(
                red = (br * band + toonSpec + env.x * 0.35f).coerceIn(0f, 1f),
                green = (bg * band + toonSpec + env.y * 0.35f).coerceIn(0f, 1f),
                blue = (bb * band + toonSpec + env.z * 0.35f).coerceIn(0f, 1f),
                alpha = 1f
            )
        }
        ShaderStyle.HOLOGRAM -> {
            val scan = 0.75f + 0.25f * sin(worldPos.y * 28f)
            val glow = (0.30f + fresnel * 0.85f + keyDiff * 0.35f * lighting.directionalIntensity) * scan
            Color(
                red = (0.12f * glow + br * 0.25f + env.x * 0.3f).coerceIn(0f, 1f),
                green = (0.85f * glow + bg * 0.25f + env.y * 0.3f).coerceIn(0f, 1f),
                blue = (1.0f * glow + bb * 0.25f + env.z * 0.3f).coerceIn(0f, 1f),
                alpha = 0.78f
            )
        }
        ShaderStyle.MATCAP_CLAY -> {
            val clayBase = ambientBase + 0.72f * lighting.directionalIntensity * keyDiff + fresnel * 0.16f
            val rClay = (0.76f * (0.4f + 0.6f * br)) * clayBase + env.x * 0.25f
            val gClay = (0.64f * (0.4f + 0.6f * bg)) * clayBase + env.y * 0.25f
            val bClay = (0.56f * (0.4f + 0.6f * bb)) * clayBase + env.z * 0.25f
            Color(
                red = rClay.coerceIn(0f, 1f),
                green = gClay.coerceIn(0f, 1f),
                blue = bClay.coerceIn(0f, 1f),
                alpha = 1f
            )
        }
        ShaderStyle.CHROME_MIRROR -> {
            val envBand = 0.32f + 0.68f * abs(sin((normal.y * 2.8f + normal.x * 1.4f)))
            val mirrorSpec = max(0f, normal.dot(halfVec)).pow((1f - mat.roughness) * 64f + 8f) * lighting.directionalIntensity
            val mixBase = envBand * (0.55f + 0.45f * mat.metallic) * (0.7f + 0.3f * lighting.directionalIntensity)
            Color(
                red = (br * mixBase + mirrorSpec * 0.95f + env.x * 1.15f).coerceIn(0f, 1f),
                green = (bg * mixBase + mirrorSpec * 0.98f + env.y * 1.15f).coerceIn(0f, 1f),
                blue = (bb * mixBase + mirrorSpec * 1.0f + env.z * 1.15f).coerceIn(0f, 1f),
                alpha = 1f
            )
        }
    }
}

private fun DrawScope.drawEnvironmentSkybox(
    preset: EnvironmentReflectionPreset,
    horizonY: Float,
    yawRad: Float,
    lightAzimuthDeg: Float,
    lightElevationDeg: Float,
    envReflection: Float
) {
    val horizonStop = (horizonY / size.height.coerceAtLeast(1f)).coerceIn(0.15f, 0.85f)
    drawRect(
        brush = Brush.verticalGradient(
            0.0f to preset.bgTop,
            horizonStop to preset.bgHorizon,
            1.0f to preset.bgBottom
        ),
        size = size
    )

    // Parallax horizontal light position coupled to camera yaw + directional light azimuth
    val relativeAngle = (lightAzimuthDeg * PI.toFloat() / 180f) - yawRad
    val wrappedOffset = (((sin(relativeAngle) * 0.5f + 0.5f)) * size.width)
    val elevNorm = ((lightElevationDeg - 10f) / 75f).coerceIn(0f, 1f)
    val skyLightY = (horizonY - elevNorm * horizonY * 0.65f).coerceIn(size.height * 0.10f, horizonY)
    val glowRadius = min(size.width, size.height) * (0.45f + 0.25f * envReflection)

    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                preset.accentGlow.copy(alpha = (0.28f + 0.25f * envReflection).coerceIn(0f, 0.65f)),
                preset.accentGlow.copy(alpha = 0.08f),
                Color.Transparent
            ),
            center = Offset(wrappedOffset, skyLightY),
            radius = glowRadius
        ),
        radius = glowRadius,
        center = Offset(wrappedOffset, skyLightY)
    )

    when (preset) {
        EnvironmentReflectionPreset.STUDIO_SOFTBOX -> {
            // Dual overhead softbox panels visible in reflection dome
            val boxW = size.width * 0.24f
            val boxH = size.height * 0.06f
            val leftCenter = ((wrappedOffset - size.width * 0.22f) % size.width + size.width) % size.width
            val rightCenter = ((wrappedOffset + size.width * 0.22f) % size.width + size.width) % size.width
            for (cxBox in listOf(leftCenter, rightCenter)) {
                drawRect(
                    color = preset.accentGlow.copy(alpha = 0.14f + 0.10f * envReflection),
                    topLeft = Offset(cxBox - boxW * 0.5f, size.height * 0.09f),
                    size = androidx.compose.ui.geometry.Size(boxW, boxH)
                )
            }
        }
        EnvironmentReflectionPreset.SUNSET -> {
            // Solar disc above horizon
            val sunRadius = min(size.width, size.height) * 0.10f
            drawCircle(
                color = Color(0xFFFDE68A).copy(alpha = 0.68f),
                radius = sunRadius,
                center = Offset(wrappedOffset, min(skyLightY + 12f, horizonY - sunRadius * 0.25f))
            )
            drawLine(
                color = Color(0xFFFB923C).copy(alpha = 0.35f),
                start = Offset(0f, horizonY),
                end = Offset(size.width, horizonY),
                strokeWidth = 3f
            )
        }
        EnvironmentReflectionPreset.CYBERPUNK_NEON -> {
            // Synthwave horizon scanline + cyan/magenta ring
            val orbRadius = min(size.width, size.height) * 0.12f
            val orbCenter = Offset(wrappedOffset, min(skyLightY + 18f, horizonY - orbRadius * 0.15f))
            drawCircle(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF22D3EE).copy(alpha = 0.50f), Color(0xFFEC4899).copy(alpha = 0.45f))
                ),
                radius = orbRadius,
                center = orbCenter
            )
            drawLine(
                color = Color(0xFF22D3EE).copy(alpha = 0.48f),
                start = Offset(0f, horizonY),
                end = Offset(size.width, horizonY),
                strokeWidth = 2.4f
            )
        }
        EnvironmentReflectionPreset.FOREST -> {
            // Stylized layered misty pine silhouette ridge along the horizon
            val path = Path()
            val ridgeHeight = size.height * 0.11f
            path.moveTo(0f, horizonY + 12f)
            val peaks = 12
            val phaseShift = (yawRad / (2f * PI.toFloat())) * 3f
            for (i in 0..peaks) {
                val x = size.width * i / peaks
                val h = ridgeHeight * (0.45f + 0.55f * abs(sin(i * 1.35f + phaseShift)))
                path.lineTo(x, horizonY - h)
            }
            path.lineTo(size.width, horizonY + 12f)
            path.close()
            drawPath(
                path = path,
                color = Color(0xFF0B2219).copy(alpha = 0.62f),
                style = Fill
            )
        }
        EnvironmentReflectionPreset.OVERCAST_SKY -> {
            drawLine(
                color = preset.accentGlow.copy(alpha = 0.22f),
                start = Offset(0f, horizonY),
                end = Offset(size.width, horizonY),
                strokeWidth = 2f
            )
        }
    }
}

private fun DrawScope.drawReferenceGrid(
    floorY: Float,
    transform: (Vec3) -> Vec3,
    project: (Vec3) -> Offset
) {
    val gridExtent = 1.35f
    val steps = 6
    val y = floorY.coerceIn(-1.4f, 0f)
    for (i in -steps..steps) {
        val coord = i.toFloat() / steps * gridExtent
        val isAxis = i == 0
        val color = if (isAxis) Color(0x4422D3EE) else Color(0x2664748B)
        val stroke = if (isAxis) 2f else 1.1f

        val a = project(transform(Vec3(-gridExtent, y, coord)))
        val b = project(transform(Vec3(gridExtent, y, coord)))
        drawLine(color = color, start = a, end = b, strokeWidth = stroke)

        val c = project(transform(Vec3(coord, y, -gridExtent)))
        val d = project(transform(Vec3(coord, y, gridExtent)))
        drawLine(color = color, start = c, end = d, strokeWidth = stroke)
    }
}

private fun DrawScope.drawAxesGizmo(yawRad: Float, pitchRad: Float) {
    val origin = Offset(48f, size.height - 48f)
    val len = 24f
    val cyaw = cos(yawRad); val syaw = sin(yawRad)
    val cp = cos(pitchRad); val sp = sin(pitchRad)

    fun projAxis(v: Vec3): Offset {
        val x1 = v.x * cyaw + v.z * syaw
        val z1 = -v.x * syaw + v.z * cyaw
        val y2 = v.y * cp - z1 * sp
        return Offset(origin.x + x1 * len, origin.y - y2 * len)
    }

    drawLine(Color(0xFFEF4444), origin, projAxis(Vec3(1f, 0f, 0f)), strokeWidth = 3f)
    drawLine(Color(0xFF22C55E), origin, projAxis(Vec3(0f, 1f, 0f)), strokeWidth = 3f)
    drawLine(Color(0xFF3B82F6), origin, projAxis(Vec3(0f, 0f, 1f)), strokeWidth = 3f)
}

private fun DrawScope.drawSandboxArenaBounds(
    floorY: Float,
    radius: Float,
    transform: (Vec3) -> Vec3,
    project: (Vec3) -> Offset
) {
    val corners = listOf(
        Vec3(-radius, floorY + 0.004f, -radius),
        Vec3(radius, floorY + 0.004f, -radius),
        Vec3(radius, floorY + 0.004f, radius),
        Vec3(-radius, floorY + 0.004f, radius)
    )
    val railTop = corners.map { it.copy(y = floorY + 0.14f) }
    val railColor = Color(0x8822D3EE)
    val postColor = Color(0x66F59E0B)
    for (i in 0 until 4) {
        val next = (i + 1) % 4
        val b0 = project(transform(corners[i]))
        val b1 = project(transform(corners[next]))
        val t0 = project(transform(railTop[i]))
        val t1 = project(transform(railTop[next]))
        drawLine(color = railColor, start = b0, end = b1, strokeWidth = 2.0f)
        drawLine(color = Color(0x4422D3EE), start = t0, end = t1, strokeWidth = 1.4f)
        drawLine(color = postColor, start = b0, end = t0, strokeWidth = 2.2f)
    }
}
