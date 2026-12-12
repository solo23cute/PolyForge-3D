package com.example.mesh

import com.example.model.CompiledMesh
import com.example.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class HumanoidBoneId(val label: String, val parent: HumanoidBoneId?) {
    HIPS("Hips", null),
    SPINE("Spine", HIPS),
    HEAD("Head", SPINE),
    LEFT_UPPER_ARM("L. Upper Arm", SPINE),
    LEFT_FOREARM("L. Forearm", LEFT_UPPER_ARM),
    RIGHT_UPPER_ARM("R. Upper Arm", SPINE),
    RIGHT_FOREARM("R. Forearm", RIGHT_UPPER_ARM),
    LEFT_THIGH("L. Thigh", HIPS),
    LEFT_SHIN("L. Shin", LEFT_THIGH),
    RIGHT_THIGH("R. Thigh", HIPS),
    RIGHT_SHIN("R. Shin", RIGHT_THIGH)
}

enum class SkeletonAnimationClip(val label: String) {
    REST("Rest"),
    IDLE("Idle"),
    WALK("Walk"),
    JUMP("Jump")
}

data class RigBone(
    val id: HumanoidBoneId,
    val headPos: Vec3,
    val tailPos: Vec3
)

data class HumanoidRig(
    val meshTitle: String,
    val bones: List<RigBone>,
    val groupToBone: List<HumanoidBoneId>,
    val modelHeight: Float,
    val confidenceSummary: String
) {
    val boneCount: Int get() = bones.size
    val mappedPartCount: Int get() = groupToBone.size
}

data class PosedBoneTransform(
    val worldPivot: Vec3,
    val restPivot: Vec3,
    val rotation: FloatArray // 3x3 row-major rotation matrix
) {
    fun transformPoint(v: Vec3): Vec3 {
        val dx = v.x - restPivot.x
        val dy = v.y - restPivot.y
        val dz = v.z - restPivot.z
        return Vec3(
            x = worldPivot.x + rotation[0] * dx + rotation[1] * dy + rotation[2] * dz,
            y = worldPivot.y + rotation[3] * dx + rotation[4] * dy + rotation[5] * dz,
            z = worldPivot.z + rotation[6] * dx + rotation[7] * dy + rotation[8] * dz
        )
    }

    fun transformNormal(n: Vec3): Vec3 {
        return Vec3(
            x = rotation[0] * n.x + rotation[1] * n.y + rotation[2] * n.z,
            y = rotation[3] * n.x + rotation[4] * n.y + rotation[5] * n.z,
            z = rotation[6] * n.x + rotation[7] * n.y + rotation[8] * n.z
        ).normalized()
    }
}

data class EvaluatedPose(
    val boneTransforms: Map<HumanoidBoneId, PosedBoneTransform>,
    val posedBones: List<RigBone>,
    val rootHeightLiftNormalized: Float
)

object AutoRigEngine {

    private data class GroupBounds(
        val index: Int,
        val nameLower: String,
        val min: Vec3,
        val max: Vec3,
        val center: Vec3
    )

    fun autoRig(mesh: CompiledMesh): HumanoidRig {
        val totalHeight = (mesh.boundsMax.y - mesh.boundsMin.y).coerceAtLeast(0.4f)
        val totalWidth = (mesh.boundsMax.x - mesh.boundsMin.x).coerceAtLeast(0.3f)
        val cx = mesh.center.x
        val cz = mesh.center.z
        val minY = mesh.boundsMin.y

        val groupBounds = mesh.groups.mapIndexed { idx, group ->
            var gMinX = Float.POSITIVE_INFINITY
            var gMinY = Float.POSITIVE_INFINITY
            var gMinZ = Float.POSITIVE_INFINITY
            var gMaxX = Float.NEGATIVE_INFINITY
            var gMaxY = Float.NEGATIVE_INFINITY
            var gMaxZ = Float.NEGATIVE_INFINITY
            val vEnd = (group.startVertex + group.vertexCount).coerceAtMost(mesh.vertices.size)
            for (vi in group.startVertex until vEnd) {
                val v = mesh.vertices[vi]
                if (v.x < gMinX) gMinX = v.x
                if (v.y < gMinY) gMinY = v.y
                if (v.z < gMinZ) gMinZ = v.z
                if (v.x > gMaxX) gMaxX = v.x
                if (v.y > gMaxY) gMaxY = v.y
                if (v.z > gMaxZ) gMaxZ = v.z
            }
            if (gMinX.isInfinite()) {
                GroupBounds(idx, group.name.lowercase(), mesh.center, mesh.center, mesh.center)
            } else {
                val mn = Vec3(gMinX, gMinY, gMinZ)
                val mx = Vec3(gMaxX, gMaxY, gMaxZ)
                GroupBounds(idx, group.name.lowercase(), mn, mx, (mn + mx) * 0.5f)
            }
        }

        // First pass: estimate key anatomical landmarks from named groups or spatial ratios
        val headGroups = groupBounds.filter { isHeadName(it.nameLower) }
        val leftArmGroups = groupBounds.filter { isSideMatch(it.nameLower, isLeft = true) && isArmName(it.nameLower) }
        val rightArmGroups = groupBounds.filter { isSideMatch(it.nameLower, isLeft = false) && isArmName(it.nameLower) }
        val leftLegGroups = groupBounds.filter { isSideMatch(it.nameLower, isLeft = true) && isLegName(it.nameLower) }
        val rightLegGroups = groupBounds.filter { isSideMatch(it.nameLower, isLeft = false) && isLegName(it.nameLower) }

        val hipsY = minY + totalHeight * 0.46f
        val spineY = minY + totalHeight * 0.56f
        val shoulderY = (
            (leftArmGroups + rightArmGroups).maxOfOrNull { it.max.y - (it.max.y - it.min.y) * 0.14f }
                ?: (minY + totalHeight * 0.74f)
            ).coerceIn(minY + totalHeight * 0.58f, minY + totalHeight * 0.84f)

        val headY = (
            headGroups.minOfOrNull { it.min.y }
                ?: (minY + totalHeight * 0.80f)
            ).coerceIn(shoulderY + totalHeight * 0.03f, minY + totalHeight * 0.92f)

        val shoulderX = max(
            totalWidth * 0.22f,
            max(
                leftArmGroups.maxOfOrNull { abs(it.center.x - cx) } ?: 0f,
                rightArmGroups.maxOfOrNull { abs(it.center.x - cx) } ?: 0f
            ) * 0.72f
        ).coerceIn(totalWidth * 0.14f, totalWidth * 0.42f)

        val hipX = max(
            totalWidth * 0.11f,
            max(
                leftLegGroups.maxOfOrNull { abs(it.center.x - cx) } ?: 0f,
                rightLegGroups.maxOfOrNull { abs(it.center.x - cx) } ?: 0f
            ) * 0.88f
        ).coerceIn(totalWidth * 0.08f, totalWidth * 0.28f)

        val elbowY = shoulderY - totalHeight * 0.15f
        val handY = (
            (leftArmGroups + rightArmGroups).minOfOrNull { it.min.y }
                ?: (shoulderY - totalHeight * 0.30f)
            ).coerceIn(minY + totalHeight * 0.28f, elbowY - totalHeight * 0.05f)

        val kneeY = minY + (hipsY - minY) * 0.48f
        val ankleY = minY + totalHeight * 0.03f

        // Standard character space (+X right / +X character left in viewer): keep left on +X, right on -X
        val lSign = 1f
        val rSign = -1f

        val hipsPos = Vec3(cx, hipsY, cz)
        val spinePos = Vec3(cx, spineY, cz)
        val headPos = Vec3(cx, headY, cz)
        val headTop = Vec3(cx, minY + totalHeight * 0.98f, cz)

        val lShoulder = Vec3(cx + lSign * shoulderX, shoulderY, cz)
        val lElbow = Vec3(cx + lSign * (shoulderX * 1.15f), elbowY, cz)
        val lHand = Vec3(cx + lSign * (shoulderX * 1.22f), handY, cz)

        val rShoulder = Vec3(cx + rSign * shoulderX, shoulderY, cz)
        val rElbow = Vec3(cx + rSign * (shoulderX * 1.15f), elbowY, cz)
        val rHand = Vec3(cx + rSign * (shoulderX * 1.22f), handY, cz)

        val lHip = Vec3(cx + lSign * hipX, hipsY, cz)
        val lKnee = Vec3(cx + lSign * hipX, kneeY, cz)
        val lAnkle = Vec3(cx + lSign * hipX, ankleY, cz)

        val rHip = Vec3(cx + rSign * hipX, hipsY, cz)
        val rKnee = Vec3(cx + rSign * hipX, kneeY, cz)
        val rAnkle = Vec3(cx + rSign * hipX, ankleY, cz)

        val bones = listOf(
            RigBone(HumanoidBoneId.HIPS, hipsPos, spinePos),
            RigBone(HumanoidBoneId.SPINE, spinePos, headPos),
            RigBone(HumanoidBoneId.HEAD, headPos, headTop),
            RigBone(HumanoidBoneId.LEFT_UPPER_ARM, lShoulder, lElbow),
            RigBone(HumanoidBoneId.LEFT_FOREARM, lElbow, lHand),
            RigBone(HumanoidBoneId.RIGHT_UPPER_ARM, rShoulder, rElbow),
            RigBone(HumanoidBoneId.RIGHT_FOREARM, rElbow, rHand),
            RigBone(HumanoidBoneId.LEFT_THIGH, lHip, lKnee),
            RigBone(HumanoidBoneId.LEFT_SHIN, lKnee, lAnkle),
            RigBone(HumanoidBoneId.RIGHT_THIGH, rHip, rKnee),
            RigBone(HumanoidBoneId.RIGHT_SHIN, rKnee, rAnkle)
        )

        val groupToBone = groupBounds.map { gb ->
            classifyGroupBone(
                gb = gb,
                cx = cx,
                hipsY = hipsY,
                headY = headY,
                elbowY = elbowY,
                kneeY = kneeY,
                shoulderX = shoulderX
            )
        }

        val namedHits = groupBounds.count {
            isHeadName(it.nameLower) || isArmName(it.nameLower) || isLegName(it.nameLower) || isTorsoName(it.nameLower)
        }
        val summary = if (namedHits >= 3) {
            "Semantic + Spatial Rig • 11 Bones • ${groupBounds.size} Parts Bound"
        } else {
            "Spatial Biped Rig • 11 Bones • ${groupBounds.size} Parts Bound"
        }

        return HumanoidRig(
            meshTitle = mesh.title,
            bones = bones,
            groupToBone = groupToBone,
            modelHeight = totalHeight,
            confidenceSummary = summary
        )
    }

    private fun classifyGroupBone(
        gb: GroupBounds,
        cx: Float,
        hipsY: Float,
        headY: Float,
        elbowY: Float,
        kneeY: Float,
        shoulderX: Float
    ): HumanoidBoneId {
        val n = gb.nameLower
        val isLeftNamed = isSideMatch(n, isLeft = true)
        val isRightNamed = isSideMatch(n, isLeft = false)
        val isLeftSide = when {
            isLeftNamed -> true
            isRightNamed -> false
            else -> gb.center.x >= cx
        }

        if (isHeadName(n)) return HumanoidBoneId.HEAD
        if (isTorsoName(n)) return HumanoidBoneId.SPINE
        if (isPelvisName(n)) return HumanoidBoneId.HIPS

        if (isArmName(n)) {
            val isForearm = "forearm" in n || "hand" in n || "fist" in n || "wrist" in n ||
                "claw" in n || "weapon" in n || "sword" in n || "shield" in n || gb.center.y < elbowY
            return if (isLeftSide) {
                if (isForearm) HumanoidBoneId.LEFT_FOREARM else HumanoidBoneId.LEFT_UPPER_ARM
            } else {
                if (isForearm) HumanoidBoneId.RIGHT_FOREARM else HumanoidBoneId.RIGHT_UPPER_ARM
            }
        }

        if (isLegName(n)) {
            val isShin = "shin" in n || "calf" in n || "foot" in n || "feet" in n ||
                "boot" in n || "shoe" in n || "ankle" in n || gb.center.y < kneeY
            return if (isLeftSide) {
                if (isShin) HumanoidBoneId.LEFT_SHIN else HumanoidBoneId.LEFT_THIGH
            } else {
                if (isShin) HumanoidBoneId.RIGHT_SHIN else HumanoidBoneId.RIGHT_THIGH
            }
        }

        // Spatial fallback for unnamed/generic parts
        return when {
            gb.center.y >= headY -> HumanoidBoneId.HEAD
            gb.center.y < hipsY -> {
                if (isLeftSide) {
                    if (gb.center.y < kneeY) HumanoidBoneId.LEFT_SHIN else HumanoidBoneId.LEFT_THIGH
                } else {
                    if (gb.center.y < kneeY) HumanoidBoneId.RIGHT_SHIN else HumanoidBoneId.RIGHT_THIGH
                }
            }
            abs(gb.center.x - cx) > shoulderX * 0.72f -> {
                if (isLeftSide) {
                    if (gb.center.y < elbowY) HumanoidBoneId.LEFT_FOREARM else HumanoidBoneId.LEFT_UPPER_ARM
                } else {
                    if (gb.center.y < elbowY) HumanoidBoneId.RIGHT_FOREARM else HumanoidBoneId.RIGHT_UPPER_ARM
                }
            }
            else -> HumanoidBoneId.SPINE
        }
    }

    private fun isHeadName(n: String) =
        "head" in n || "helmet" in n || "visor" in n || "eye" in n || "face" in n ||
            "crown" in n || "horn" in n || "hair" in n || "mask" in n || "neck" in n

    private fun isTorsoName(n: String) =
        "torso" in n || "chest" in n || "body" in n || "core" in n || "rib" in n ||
            "armor" in n || "cape" in n || "backpack" in n || "jetpack" in n || "coat" in n

    private fun isPelvisName(n: String) =
        "hip" in n || "pelvis" in n || "waist" in n || "belt" in n || "skirt" in n

    private fun isArmName(n: String) =
        "arm" in n || "shoulder" in n || "elbow" in n || "hand" in n || "fist" in n ||
            "wrist" in n || "forearm" in n || "wing" in n || "pauldron" in n

    private fun isLegName(n: String) =
        "leg" in n || "thigh" in n || "knee" in n || "shin" in n || "calf" in n ||
            "foot" in n || "feet" in n || "boot" in n || "shoe" in n || "ankle" in n

    private fun isSideMatch(n: String, isLeft: Boolean): Boolean {
        return if (isLeft) {
            "left" in n || n.startsWith("l_") || "_l_" in n || n.endsWith("_l")
        } else {
            "right" in n || n.startsWith("r_") || "_r_" in n || n.endsWith("_r")
        }
    }

    fun evaluatePose(
        rig: HumanoidRig,
        clip: SkeletonAnimationClip,
        phase: Float
    ): EvaluatedPose {
        val p = ((phase % 1f) + 1f) % 1f
        val rad = 2f * PI.toFloat() * p

        val localRotDeg = HashMap<HumanoidBoneId, Vec3>()
        var rootOffset = Vec3(0f, 0f, 0f)

        when (clip) {
            SkeletonAnimationClip.REST -> Unit
            SkeletonAnimationClip.IDLE -> {
                val breath = sin(rad)
                val sway = sin(rad * 0.5f)
                rootOffset = Vec3(0f, breath * rig.modelHeight * 0.01f, 0f)
                localRotDeg[HumanoidBoneId.HIPS] = Vec3(0f, sway * 2.5f, 0f)
                localRotDeg[HumanoidBoneId.SPINE] = Vec3(-breath * 2.8f, -sway * 2f, 0f)
                localRotDeg[HumanoidBoneId.HEAD] = Vec3(breath * 2.2f, sway * 3.5f, 0f)
                localRotDeg[HumanoidBoneId.LEFT_UPPER_ARM] = Vec3(-breath * 3f, 0f, 8f + breath * 2f)
                localRotDeg[HumanoidBoneId.RIGHT_UPPER_ARM] = Vec3(breath * 3f, 0f, -8f - breath * 2f)
                localRotDeg[HumanoidBoneId.LEFT_FOREARM] = Vec3(-12f, 0f, 0f)
                localRotDeg[HumanoidBoneId.RIGHT_FOREARM] = Vec3(-12f, 0f, 0f)
            }
            SkeletonAnimationClip.WALK -> {
                val stride = sin(rad)
                val cosStride = cos(rad)
                val bob = abs(sin(rad))
                rootOffset = Vec3(0f, bob * rig.modelHeight * 0.036f, 0f)
                localRotDeg[HumanoidBoneId.HIPS] = Vec3(2f, stride * 6.5f, cosStride * 3.2f)
                localRotDeg[HumanoidBoneId.SPINE] = Vec3(5f, -stride * 9f, -cosStride * 2.4f)
                localRotDeg[HumanoidBoneId.HEAD] = Vec3(-3f, stride * 3f, 0f)

                // Downward limbs: negative X rotation swings forward (+Z); positive X bends knee backward (-Z)
                val lHipX = -stride * 34f
                val rHipX = stride * 34f
                val lKneeX = max(0f, -cosStride) * 42f + 6f
                val rKneeX = max(0f, cosStride) * 42f + 6f

                localRotDeg[HumanoidBoneId.LEFT_THIGH] = Vec3(lHipX, 0f, 1.5f)
                localRotDeg[HumanoidBoneId.LEFT_SHIN] = Vec3(lKneeX, 0f, 0f)
                localRotDeg[HumanoidBoneId.RIGHT_THIGH] = Vec3(rHipX, 0f, -1.5f)
                localRotDeg[HumanoidBoneId.RIGHT_SHIN] = Vec3(rKneeX, 0f, 0f)

                // Opposite-phase arm swing, forearm bends forward (-X)
                localRotDeg[HumanoidBoneId.LEFT_UPPER_ARM] = Vec3(stride * 28f, 0f, 8f)
                localRotDeg[HumanoidBoneId.LEFT_FOREARM] = Vec3(-max(0f, -stride) * 26f - 10f, 0f, 0f)
                localRotDeg[HumanoidBoneId.RIGHT_UPPER_ARM] = Vec3(-stride * 28f, 0f, -8f)
                localRotDeg[HumanoidBoneId.RIGHT_FOREARM] = Vec3(-max(0f, stride) * 26f - 10f, 0f, 0f)
            }
            SkeletonAnimationClip.JUMP -> {
                // 4-phase loop: 0..0.24 crouch, 0.24..0.76 airborne arc, 0.76..1.00 land absorb
                val (liftRatio, crouchBlend, airBlend) = when {
                    p < 0.24f -> {
                        val k = sin((p / 0.24f) * PI.toFloat())
                        Triple(-0.11f * k, k, 0f)
                    }
                    p < 0.76f -> {
                        val airT = (p - 0.24f) / 0.52f
                        val arc = sin(airT * PI.toFloat())
                        Triple(0.32f * arc, 0f, arc)
                    }
                    else -> {
                        val k = sin(((p - 0.76f) / 0.24f) * PI.toFloat())
                        Triple(-0.09f * k, k * 0.85f, 0f)
                    }
                }

                rootOffset = Vec3(0f, liftRatio * rig.modelHeight, 0f)

                val spinePitch = crouchBlend * 18f - airBlend * 8f
                localRotDeg[HumanoidBoneId.HIPS] = Vec3(crouchBlend * 6f, 0f, 0f)
                localRotDeg[HumanoidBoneId.SPINE] = Vec3(spinePitch, 0f, 0f)
                localRotDeg[HumanoidBoneId.HEAD] = Vec3(-crouchBlend * 10f + airBlend * 6f, 0f, 0f)

                // Arms swing back (+X) during crouch, then sweep forward & overhead (-X) during jump
                val armPitch = crouchBlend * 40f - airBlend * 122f
                val armSpread = airBlend * 22f + 8f
                localRotDeg[HumanoidBoneId.LEFT_UPPER_ARM] = Vec3(armPitch, 0f, armSpread)
                localRotDeg[HumanoidBoneId.RIGHT_UPPER_ARM] = Vec3(armPitch, 0f, -armSpread)
                localRotDeg[HumanoidBoneId.LEFT_FOREARM] = Vec3(-24f * crouchBlend - 14f * airBlend, 0f, 0f)
                localRotDeg[HumanoidBoneId.RIGHT_FOREARM] = Vec3(-24f * crouchBlend - 14f * airBlend, 0f, 0f)

                // Thighs tuck forward (-X), shins fold backward (+X)
                val thighPitch = -crouchBlend * 34f - airBlend * 24f
                val kneeBend = crouchBlend * 56f + airBlend * 38f
                localRotDeg[HumanoidBoneId.LEFT_THIGH] = Vec3(thighPitch, 0f, 3f)
                localRotDeg[HumanoidBoneId.RIGHT_THIGH] = Vec3(thighPitch, 0f, -3f)
                localRotDeg[HumanoidBoneId.LEFT_SHIN] = Vec3(kneeBend, 0f, 0f)
                localRotDeg[HumanoidBoneId.RIGHT_SHIN] = Vec3(kneeBend, 0f, 0f)
            }
        }

        val restById = rig.bones.associateBy { it.id }
        val transforms = HashMap<HumanoidBoneId, PosedBoneTransform>(rig.bones.size)

        // Bones in RigBone are ordered parent-before-child
        for (bone in rig.bones) {
            val localRot = eulerDegToMatrix(localRotDeg[bone.id] ?: Vec3(0f, 0f, 0f))
            val parentId = bone.id.parent
            if (parentId == null) {
                transforms[bone.id] = PosedBoneTransform(
                    worldPivot = bone.headPos + rootOffset,
                    restPivot = bone.headPos,
                    rotation = localRot
                )
            } else {
                val parentTransform = transforms[parentId]
                if (parentTransform != null) {
                    val worldPivot = parentTransform.transformPoint(bone.headPos)
                    val worldRot = mulMat3(parentTransform.rotation, localRot)
                    transforms[bone.id] = PosedBoneTransform(
                        worldPivot = worldPivot,
                        restPivot = bone.headPos,
                        rotation = worldRot
                    )
                } else {
                    transforms[bone.id] = PosedBoneTransform(
                        worldPivot = bone.headPos,
                        restPivot = bone.headPos,
                        rotation = localRot
                    )
                }
            }
        }

        val posedBones = rig.bones.map { bone ->
            val t = transforms[bone.id]
            if (t == null) {
                bone
            } else {
                val restTail = restById[bone.id]?.tailPos ?: bone.tailPos
                RigBone(
                    id = bone.id,
                    headPos = t.worldPivot,
                    tailPos = t.transformPoint(restTail)
                )
            }
        }

        val liftNormalized = rootOffset.y / rig.modelHeight.coerceAtLeast(0.4f)
        return EvaluatedPose(
            boneTransforms = transforms,
            posedBones = posedBones,
            rootHeightLiftNormalized = liftNormalized
        )
    }

    private fun eulerDegToMatrix(deg: Vec3): FloatArray {
        val rx = deg.x * PI.toFloat() / 180f
        val ry = deg.y * PI.toFloat() / 180f
        val rz = deg.z * PI.toFloat() / 180f

        val cx = cos(rx); val sx = sin(rx)
        val cy = cos(ry); val sy = sin(ry)
        val cz = cos(rz); val sz = sin(rz)

        // R = Rz * Ry * Rx
        return floatArrayOf(
            cy * cz, cz * sx * sy - cx * sz, cx * cz * sy + sx * sz,
            cy * sz, cx * cz + sx * sy * sz, cx * sy * sz - cz * sx,
            -sy, cy * sx, cx * cy
        )
    }

    private fun mulMat3(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(9)
        for (r in 0..2) {
            val r3 = r * 3
            for (c in 0..2) {
                out[r3 + c] = a[r3] * b[c] + a[r3 + 1] * b[3 + c] + a[r3 + 2] * b[6 + c]
            }
        }
        return out
    }
}
