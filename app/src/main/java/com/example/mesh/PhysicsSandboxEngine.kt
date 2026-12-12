package com.example.mesh

import com.example.model.CompiledMesh
import com.example.model.MaterialSpec
import com.example.model.ShaderStyle
import com.example.model.SurfaceTexturePattern
import com.example.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class PhysicsSimulationMode(val label: String, val subtitle: String) {
    RIGID_BODY("Whole Model", "Drops & tumbles as one solid body"),
    LOOSE_PARTS("Breakable Parts", "Every mesh part collides & scatters")
}

enum class GravityPreset(val label: String, val gravityMs2: Float) {
    EARTH("Earth", 9.8f),
    MOON("Moon", 1.6f),
    JUPITER("Jupiter", 24.8f),
    ZERO_G("Zero-G", 0.0f)
}

enum class SandboxArenaPreset(val label: String, val subtitle: String) {
    CRATE_STACK("Crash Crates", "Dynamic physics cubes to smash"),
    BUMPER_PILLARS("Bumpers", "Static pillars that deflect falls"),
    DROP_PAD("Drop Pad", "Open sandbox floor & arena rails")
}

enum class PhysicsActionType {
    NONE,
    DROP,
    TOSS,
    SHAKE,
    RESET
}

data class PhysicsConfig(
    val enabled: Boolean = false,
    val isPaused: Boolean = false,
    val mode: PhysicsSimulationMode = PhysicsSimulationMode.RIGID_BODY,
    val arena: SandboxArenaPreset = SandboxArenaPreset.CRATE_STACK,
    val gravityMs2: Float = 9.8f,
    val restitution: Float = 0.58f,
    val friction: Float = 0.24f,
    val dropHeight: Float = 1.45f
)

data class PhysicsBodyState(
    val id: String,
    val groupIndex: Int,
    val localCenter: Vec3,
    val pos: Vec3,
    val vel: Vec3,
    val rotRad: Vec3,
    val angVel: Vec3,
    val radius: Float,
    val halfExtents: Vec3,
    val invMass: Float,
    val isStaticBumper: Boolean = false,
    val colorArgb: Int = 0xFF38BDF8.toInt()
)

data class ImpactEvent(
    val pos: Vec3,
    val intensity: Float,
    val ageSec: Float = 0f
)

data class PhysicsTelemetry(
    val collisionCount: Int = 0,
    val speedMs: Float = 0f,
    val heightM: Float = 0f,
    val stateLabel: String = "Ready"
)

data class PhysicsWorldState(
    val bodies: List<PhysicsBodyState>,
    val propBodies: List<PhysicsBodyState>,
    val floorY: Float,
    val arenaRadius: Float = 1.42f,
    val collisionCount: Int = 0,
    val recentImpacts: List<ImpactEvent> = emptyList(),
    val mode: PhysicsSimulationMode = PhysicsSimulationMode.RIGID_BODY,
    val arena: SandboxArenaPreset = SandboxArenaPreset.CRATE_STACK
)

object PhysicsSandboxEngine {

    val unitBoxVertices: List<Vec3> = listOf(
        Vec3(-1f, -1f, -1f), Vec3(1f, -1f, -1f), Vec3(1f, 1f, -1f), Vec3(-1f, 1f, -1f),
        Vec3(-1f, -1f, 1f), Vec3(1f, -1f, 1f), Vec3(1f, 1f, 1f), Vec3(-1f, 1f, 1f)
    )

    val unitBoxTriangles: List<IntArray> = listOf(
        intArrayOf(0, 2, 1), intArrayOf(0, 3, 2), // Back (-Z)
        intArrayOf(4, 5, 6), intArrayOf(4, 6, 7), // Front (+Z)
        intArrayOf(0, 7, 3), intArrayOf(0, 4, 7), // Left (-X)
        intArrayOf(1, 2, 6), intArrayOf(1, 6, 5), // Right (+X)
        intArrayOf(3, 7, 6), intArrayOf(3, 6, 2), // Top (+Y)
        intArrayOf(0, 1, 5), intArrayOf(0, 5, 4)  // Bottom (-Y)
    )

    fun propMaterial(body: PhysicsBodyState): MaterialSpec {
        val c = body.colorArgb
        val r = ((c ushr 16) and 0xFF) / 255f
        val g = ((c ushr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        return MaterialSpec(
            name = body.id,
            colorArgb = c,
            r = r,
            g = g,
            b = b,
            metallic = if (body.isStaticBumper) 0.72f else 0.18f,
            roughness = if (body.isStaticBumper) 0.28f else 0.54f,
            emissive = false,
            shaderStyle = ShaderStyle.PBR_STANDARD,
            texturePattern = if (body.isStaticBumper) SurfaceTexturePattern.BRUSHED_METAL else SurfaceTexturePattern.CARBON_GRID
        )
    }

    fun createWorld(
        mesh: CompiledMesh,
        mode: PhysicsSimulationMode,
        arena: SandboxArenaPreset,
        initialDropHeight: Float = 0f
    ): PhysicsWorldState {
        val invRad = 1f / mesh.boundingRadius.coerceAtLeast(0.15f)
        val floorY = ((mesh.boundsMin.y - mesh.center.y) * invRad).coerceIn(-1.4f, 0f)

        val modelBodies = buildModelBodies(mesh, invRad, mode, initialDropHeight)
        val props = buildArenaProps(arena, floorY)

        return PhysicsWorldState(
            bodies = modelBodies,
            propBodies = props,
            floorY = floorY,
            arenaRadius = 1.42f,
            collisionCount = 0,
            recentImpacts = emptyList(),
            mode = mode,
            arena = arena
        )
    }

    private fun buildModelBodies(
        mesh: CompiledMesh,
        invRad: Float,
        mode: PhysicsSimulationMode,
        dropOffsetY: Float
    ): List<PhysicsBodyState> {
        if (mesh.vertices.isEmpty()) return emptyList()

        if (mode == PhysicsSimulationMode.RIGID_BODY || mesh.groups.isEmpty()) {
            val minN = (mesh.boundsMin - mesh.center) * invRad
            val maxN = (mesh.boundsMax - mesh.center) * invRad
            val center = Vec3(
                (minN.x + maxN.x) * 0.5f,
                (minN.y + maxN.y) * 0.5f,
                (minN.z + maxN.z) * 0.5f
            )
            val hx = ((maxN.x - minN.x) * 0.5f).coerceAtLeast(0.12f)
            val hy = ((maxN.y - minN.y) * 0.5f).coerceAtLeast(0.12f)
            val hz = ((maxN.z - minN.z) * 0.5f).coerceAtLeast(0.12f)
            val radius = max(hy, sqrt(hx * hx + hz * hz) * 0.72f).coerceIn(0.18f, 1.05f)
            val matColor = mesh.materials.firstOrNull()?.colorArgb ?: 0xFF22D3EE.toInt()
            return listOf(
                PhysicsBodyState(
                    id = "model_rigid",
                    groupIndex = 0,
                    localCenter = center,
                    pos = Vec3(center.x, center.y + dropOffsetY, center.z),
                    vel = Vec3(0f, 0f, 0f),
                    rotRad = Vec3(0f, 0f, 0f),
                    angVel = Vec3(0f, 0f, 0f),
                    radius = radius,
                    halfExtents = Vec3(hx, hy, hz),
                    invMass = 1.0f,
                    colorArgb = matColor
                )
            )
        }

        return mesh.groups.mapIndexed { gIdx, group ->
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
            val center = if (minX.isInfinite()) {
                Vec3(0f, 0f, 0f)
            } else {
                Vec3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f)
            }
            val hx = if (minX.isInfinite()) 0.14f else ((maxX - minX) * 0.5f).coerceAtLeast(0.08f)
            val hy = if (minY.isInfinite()) 0.14f else ((maxY - minY) * 0.5f).coerceAtLeast(0.08f)
            val hz = if (minZ.isInfinite()) 0.14f else ((maxZ - minZ) * 0.5f).coerceAtLeast(0.08f)
            val radius = sqrt(hx * hx + hy * hy + hz * hz).times(0.68f).coerceIn(0.10f, 0.72f)
            val volumeApprox = (hx * hy * hz).coerceAtLeast(0.004f)
            val invMass = (0.04f / volumeApprox).coerceIn(0.45f, 3.2f)
            val matColor = mesh.materials.getOrNull(group.materialIndex)?.colorArgb ?: 0xFF22D3EE.toInt()
            PhysicsBodyState(
                id = "part_$gIdx",
                groupIndex = gIdx,
                localCenter = center,
                pos = Vec3(center.x, center.y + dropOffsetY, center.z),
                vel = Vec3(0f, 0f, 0f),
                rotRad = Vec3(0f, 0f, 0f),
                angVel = Vec3(0f, 0f, 0f),
                radius = radius,
                halfExtents = Vec3(hx, hy, hz),
                invMass = invMass,
                colorArgb = matColor
            )
        }
    }

    private fun buildArenaProps(arena: SandboxArenaPreset, floorY: Float): List<PhysicsBodyState> {
        return when (arena) {
            SandboxArenaPreset.DROP_PAD -> emptyList()
            SandboxArenaPreset.BUMPER_PILLARS -> {
                val defs = listOf(
                    Triple(Vec3(-0.62f, floorY + 0.34f, 0.34f), Vec3(0.16f, 0.34f, 0.16f), 0xFF8B5CF6.toInt()),
                    Triple(Vec3(0.62f, floorY + 0.34f, 0.28f), Vec3(0.16f, 0.34f, 0.16f), 0xFFEC4899.toInt()),
                    Triple(Vec3(0.0f, floorY + 0.26f, -0.66f), Vec3(0.26f, 0.26f, 0.16f), 0xFFF59E0B.toInt())
                )
                defs.mapIndexed { idx, (pos, ext, col) ->
                    PhysicsBodyState(
                        id = "bumper_$idx",
                        groupIndex = -1,
                        localCenter = Vec3(0f, 0f, 0f),
                        pos = pos,
                        vel = Vec3(0f, 0f, 0f),
                        rotRad = Vec3(0f, 0f, 0f),
                        angVel = Vec3(0f, 0f, 0f),
                        radius = max(ext.x, ext.z) * 1.12f,
                        halfExtents = ext,
                        invMass = 0f,
                        isStaticBumper = true,
                        colorArgb = col
                    )
                }
            }
            SandboxArenaPreset.CRATE_STACK -> {
                val s = 0.145f
                val coords = listOf(
                    Vec3(-0.46f, floorY + s, 0.56f) to 0xFFF59E0B.toInt(),
                    Vec3(-0.14f, floorY + s, 0.56f) to 0xFFFB923C.toInt(),
                    Vec3(0.18f, floorY + s, 0.56f) to 0xFFF59E0B.toInt(),
                    Vec3(-0.30f, floorY + s * 3.05f, 0.56f) to 0xFF22D3EE.toInt(),
                    Vec3(0.02f, floorY + s * 3.05f, 0.56f) to 0xFF8B5CF6.toInt(),
                    Vec3(0.58f, floorY + s, -0.36f) to 0xFF10B981.toInt()
                )
                coords.mapIndexed { idx, (pos, col) ->
                    PhysicsBodyState(
                        id = "crate_$idx",
                        groupIndex = -1,
                        localCenter = Vec3(0f, 0f, 0f),
                        pos = pos,
                        vel = Vec3(0f, 0f, 0f),
                        rotRad = Vec3(0f, 0f, 0f),
                        angVel = Vec3(0f, 0f, 0f),
                        radius = s * 1.24f,
                        halfExtents = Vec3(s, s, s),
                        invMass = 1.45f,
                        isStaticBumper = false,
                        colorArgb = col
                    )
                }
            }
        }
    }

    fun dropFromHeight(
        mesh: CompiledMesh,
        mode: PhysicsSimulationMode,
        arena: SandboxArenaPreset,
        dropHeight: Float,
        seed: Int = 1
    ): PhysicsWorldState {
        val base = createWorld(mesh, mode, arena, initialDropHeight = dropHeight.coerceIn(0.4f, 2.5f))
        val droppedBodies = base.bodies.mapIndexed { idx, body ->
            val phase = (seed + idx * 37) * 0.618f
            val tiltX = sin(phase) * 0.24f
            val tiltZ = cos(phase * 1.3f) * 0.24f
            val spreadVx = if (base.bodies.size > 1) sin(phase * 1.7f) * 0.28f else sin(phase) * 0.14f
            val spreadVz = if (base.bodies.size > 1) cos(phase * 1.9f) * 0.28f else cos(phase) * 0.14f
            body.copy(
                pos = body.pos.copy(
                    x = (body.pos.x + spreadVx * 0.18f).coerceIn(-0.9f, 0.9f),
                    z = (body.pos.z + spreadVz * 0.18f).coerceIn(-0.9f, 0.9f)
                ),
                vel = Vec3(spreadVx, -0.15f, spreadVz),
                rotRad = Vec3(tiltX, 0f, tiltZ),
                angVel = Vec3(cos(phase) * 1.1f, sin(phase * 0.7f) * 0.9f, sin(phase) * 1.1f)
            )
        }
        return base.copy(bodies = droppedBodies, collisionCount = 0, recentImpacts = emptyList())
    }

    fun applyImpulse(
        world: PhysicsWorldState,
        linearImpulse: Vec3,
        spinImpulse: Vec3,
        scatterByPart: Boolean = false
    ): PhysicsWorldState {
        val updatedBodies = world.bodies.mapIndexed { idx, body ->
            val radialDir = if (scatterByPart && world.bodies.size > 1) {
                val angle = idx * 2.094f
                Vec3(cos(angle) * 0.65f, 0.45f, sin(angle) * 0.65f)
            } else {
                Vec3(0f, 0f, 0f)
            }
            body.copy(
                vel = body.vel + linearImpulse + radialDir,
                angVel = body.angVel + spinImpulse + Vec3(radialDir.z * 2.2f, 0.8f, -radialDir.x * 2.2f)
            )
        }
        return world.copy(bodies = updatedBodies)
    }

    fun step(
        world: PhysicsWorldState,
        dtSec: Float,
        config: PhysicsConfig
    ): PhysicsWorldState {
        val clampedDt = dtSec.coerceIn(0.001f, 0.034f)
        val subSteps = 2
        val dt = clampedDt / subSteps
        val gravityAccel = -config.gravityMs2 * 0.28f
        val restitution = config.restitution.coerceIn(0.05f, 0.95f)
        val friction = config.friction.coerceIn(0.02f, 0.85f)
        val drag = if (config.gravityMs2 < 0.2f) 0.996f else 0.992f
        val angularDrag = 0.986f

        val bodies = world.bodies.toMutableList()
        val props = world.propBodies.toMutableList()
        var totalCollisions = world.collisionCount

        val impacts = world.recentImpacts
            .map { it.copy(ageSec = it.ageSec + clampedDt) }
            .filter { it.ageSec < 0.55f }
            .toMutableList()

        fun addImpact(pos: Vec3, speed: Float) {
            if (speed >= 0.26f) {
                totalCollisions += 1
                if (impacts.size < 10) {
                    impacts.add(ImpactEvent(pos = pos, intensity = (speed / 2.6f).coerceIn(0.2f, 1f)))
                }
            }
        }

        fun supportExtentY(b: PhysicsBodyState): Float {
            // Effective distance from body center to lowest point considering current tilt
            val sx = abs(sin(b.rotRad.z))
            val sz = abs(sin(b.rotRad.x))
            val tiltedH = b.halfExtents.y * abs(cos(b.rotRad.x) * cos(b.rotRad.z)) +
                b.halfExtents.x * sx +
                b.halfExtents.z * sz
            return tiltedH.coerceIn(b.halfExtents.y * 0.65f, b.radius * 1.15f)
        }

        fun integrateAndBound(list: MutableList<PhysicsBodyState>) {
            for (i in list.indices) {
                var b = list[i]
                if (b.invMass <= 0f) continue

                var vx = (b.vel.x) * drag
                var vy = (b.vel.y + gravityAccel * dt) * drag
                var vz = (b.vel.z) * drag

                var px = b.pos.x + vx * dt
                var py = b.pos.y + vy * dt
                var pz = b.pos.z + vz * dt

                var wx = b.angVel.x * angularDrag
                var wy = b.angVel.y * angularDrag
                var wz = b.angVel.z * angularDrag

                var rx = b.rotRad.x + wx * dt
                var ry = b.rotRad.y + wy * dt
                var rz = b.rotRad.z + wz * dt

                // Floor collision
                val supportY = supportExtentY(b)
                val minCenterY = world.floorY + supportY
                if (py < minCenterY) {
                    val impactVy = -vy
                    py = minCenterY
                    if (impactVy > 0.08f) {
                        addImpact(Vec3(px, world.floorY + 0.005f, pz), impactVy)
                        vy = impactVy * restitution
                        if (vy < 0.09f && config.gravityMs2 > 0.5f) {
                            vy = 0f
                        }
                    } else if (vy < 0f) {
                        vy = 0f
                    }
                    // Ground friction & roll-spin coupling
                    val groundFric = (1f - friction * 0.35f).coerceIn(0.65f, 0.99f)
                    vx *= groundFric
                    vz *= groundFric
                    wx = (wx * 0.88f) + (vz * 0.45f)
                    wz = (wz * 0.88f) - (vx * 0.45f)
                    wy *= 0.90f

                    // Gentle upright settling torque when nearly stopped on floor
                    val speedSq = vx * vx + vy * vy + vz * vz
                    if (speedSq < 0.04f && config.gravityMs2 > 1f) {
                        rx *= 0.94f
                        rz *= 0.94f
                    }
                }

                // Ceiling soft cap for Zero-G / huge tosses
                val maxY = 2.65f
                if (py > maxY) {
                    py = maxY
                    if (vy > 0f) vy = -vy * restitution
                }

                // Arena walls
                val limit = (world.arenaRadius - b.radius * 0.55f).coerceAtLeast(0.4f)
                if (px < -limit) {
                    val impact = abs(vx)
                    px = -limit
                    if (vx < 0f) {
                        vx = -vx * restitution
                        addImpact(Vec3(-world.arenaRadius, py, pz), impact)
                    }
                } else if (px > limit) {
                    val impact = abs(vx)
                    px = limit
                    if (vx > 0f) {
                        vx = -vx * restitution
                        addImpact(Vec3(world.arenaRadius, py, pz), impact)
                    }
                }

                if (pz < -limit) {
                    val impact = abs(vz)
                    pz = -limit
                    if (vz < 0f) {
                        vz = -vz * restitution
                        addImpact(Vec3(px, py, -world.arenaRadius), impact)
                    }
                } else if (pz > limit) {
                    val impact = abs(vz)
                    pz = limit
                    if (vz > 0f) {
                        vz = -vz * restitution
                        addImpact(Vec3(px, py, world.arenaRadius), impact)
                    }
                }

                b = b.copy(
                    pos = Vec3(px, py, pz),
                    vel = Vec3(vx, vy, vz),
                    rotRad = Vec3(rx, ry, rz),
                    angVel = Vec3(wx, wy, wz)
                )
                list[i] = b
            }
        }

        fun resolvePair(
            a: PhysicsBodyState,
            b: PhysicsBodyState
        ): Pair<PhysicsBodyState, PhysicsBodyState>? {
            val totalInvMass = a.invMass + b.invMass
            if (totalInvMass <= 0f) return null
            val delta = b.pos - a.pos
            val distSq = delta.x * delta.x + delta.y * delta.y + delta.z * delta.z
            val minDist = (a.radius + b.radius) * 0.88f
            if (distSq >= minDist * minDist) return null

            val dist = sqrt(distSq)
            val normal = if (dist > 1e-4f) {
                Vec3(delta.x / dist, delta.y / dist, delta.z / dist)
            } else {
                Vec3(0f, 1f, 0f)
            }
            val penetration = minDist - dist

            // Positional correction
            val corrA = penetration * (a.invMass / totalInvMass)
            val corrB = penetration * (b.invMass / totalInvMass)
            var posA = a.pos - normal * corrA
            var posB = b.pos + normal * corrB

            // Impulse resolution
            val relVel = b.vel - a.vel
            val velAlongNormal = relVel.dot(normal)
            var velA = a.vel
            var velB = b.vel
            var angA = a.angVel
            var angB = b.angVel

            if (velAlongNormal < 0f) {
                val j = -(1f + restitution) * velAlongNormal / totalInvMass
                val impulse = normal * j
                velA = velA - impulse * a.invMass
                velB = velB + impulse * b.invMass

                // Tangential spin kick from oblique collision
                val tangent = relVel - normal * velAlongNormal
                val spinKick = Vec3(tangent.z, tangent.x - tangent.z, -tangent.x) * 1.4f
                if (a.invMass > 0f) angA = angA + spinKick * a.invMass
                if (b.invMass > 0f) angB = angB - spinKick * b.invMass

                val contactPoint = a.pos + normal * a.radius
                addImpact(contactPoint, -velAlongNormal)
            }

            return a.copy(pos = posA, vel = velA, angVel = angA) to
                b.copy(pos = posB, vel = velB, angVel = angB)
        }

        repeat(subSteps) {
            integrateAndBound(bodies)
            integrateAndBound(props)

            // Model part vs model part (loose parts mode)
            for (i in 0 until bodies.size) {
                for (j in i + 1 until bodies.size) {
                    val res = resolvePair(bodies[i], bodies[j])
                    if (res != null) {
                        bodies[i] = res.first
                        bodies[j] = res.second
                    }
                }
            }

            // Model body vs sandbox props (bumpers & crates)
            for (i in 0 until bodies.size) {
                for (p in 0 until props.size) {
                    val res = resolvePair(bodies[i], props[p])
                    if (res != null) {
                        bodies[i] = res.first
                        props[p] = res.second
                    }
                }
            }

            // Dynamic prop vs prop
            for (i in 0 until props.size) {
                for (j in i + 1 until props.size) {
                    val res = resolvePair(props[i], props[j])
                    if (res != null) {
                        props[i] = res.first
                        props[j] = res.second
                    }
                }
            }
        }

        return world.copy(
            bodies = bodies,
            propBodies = props,
            collisionCount = totalCollisions,
            recentImpacts = impacts
        )
    }

    fun rotateEuler(v: Vec3, rotRad: Vec3): Vec3 {
        val cx = cos(rotRad.x); val sx = sin(rotRad.x)
        val cy = cos(rotRad.y); val sy = sin(rotRad.y)
        val cz = cos(rotRad.z); val sz = sin(rotRad.z)

        // X rotation
        val y1 = v.y * cx - v.z * sx
        val z1 = v.y * sx + v.z * cx
        // Y rotation
        val x2 = v.x * cy + z1 * sy
        val z2 = -v.x * sy + z1 * cy
        // Z rotation
        val x3 = x2 * cz - y1 * sz
        val y3 = x2 * sz + y1 * cz
        return Vec3(x3, y3, z2)
    }

    fun computeTelemetry(world: PhysicsWorldState, config: PhysicsConfig): PhysicsTelemetry {
        if (world.bodies.isEmpty()) return PhysicsTelemetry(collisionCount = world.collisionCount)
        var maxSpeed = 0f
        var avgHeight = 0f
        for (b in world.bodies) {
            val s = b.vel.length()
            if (s > maxSpeed) maxSpeed = s
            val h = max(0f, (b.pos.y - b.halfExtents.y) - world.floorY)
            avgHeight += h
        }
        avgHeight /= world.bodies.size.toFloat()

        // Scale normalized scene units to intuitive meters-per-second
        val speedMs = maxSpeed * 3.2f
        val heightM = avgHeight * 1.4f
        val stateLabel = when {
            config.isPaused -> "Paused"
            config.gravityMs2 < 0.2f -> "Zero-G Drift"
            world.recentImpacts.any { it.ageSec < 0.16f } -> "Colliding"
            speedMs > 0.35f -> "In Motion"
            else -> "Resting"
        }

        return PhysicsTelemetry(
            collisionCount = world.collisionCount,
            speedMs = speedMs,
            heightM = heightM,
            stateLabel = stateLabel
        )
    }
}
