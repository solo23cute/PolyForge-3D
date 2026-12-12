package com.example

import com.example.ar.ArProjection
import com.example.export.ModelExporter
import com.example.mesh.AutoRigEngine
import com.example.mesh.HumanoidBoneId
import com.example.mesh.LodGeneratorEngine
import com.example.mesh.MeshBuilder
import com.example.mesh.PhysicsConfig
import com.example.mesh.PhysicsSandboxEngine
import com.example.mesh.PhysicsSimulationMode
import com.example.mesh.SandboxArenaPreset
import com.example.mesh.SeamlessTextureProcessor
import com.example.mesh.SkeletonAnimationClip
import com.example.mesh.TextureUpscaler
import com.example.mesh.UvUnwrapEngine
import com.example.model.BlueprintPart
import com.example.model.CustomTextureMap
import com.example.model.DetailLevel
import com.example.model.LodGenerationConfig
import com.example.model.LodTier
import com.example.model.ModelBlueprint
import com.example.model.PrimitiveShape
import com.example.model.UvUnwrapMethod
import com.example.model.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class MeshExportUnitTest {

    private fun sampleBlueprint() = ModelBlueprint(
        title = "Cyber Drone",
        description = "Test drone",
        category = "Sci-Fi",
        detailLevel = DetailLevel.LOW_POLY,
        parts = listOf(
            BlueprintPart("core", PrimitiveShape.SPHERE, Vec3(0f, 1f, 0f), Vec3(0f, 0f, 0f), Vec3(1f, 1f, 1f), "#22D3EE", 0.7f, 0.25f, false),
            BlueprintPart("ring", PrimitiveShape.TORUS, Vec3(0f, 1f, 0f), Vec3(90f, 0f, 0f), Vec3(1.5f, 1.5f, 1.5f), "#8B5CF6", 0.5f, 0.35f, true)
        )
    )

    @Test
    fun compileAndExportMeshFormats() {
        val mesh = MeshBuilder.compile(sampleBlueprint())
        assertTrue(mesh.vertexCount > 50)
        assertTrue(mesh.triangleCount > 50)
        assertEquals(2, mesh.partCount)

        val obj = ModelExporter.buildObj(mesh, "cyber_drone.mtl")
        assertTrue(obj.contains("mtllib cyber_drone.mtl"))
        assertTrue(obj.contains("o core"))
        assertTrue(obj.contains("f "))

        val mtl = ModelExporter.buildMtl(mesh)
        assertTrue(mtl.contains("newmtl core_mat"))
        assertTrue(mtl.contains("newmtl ring_mat"))

        val fbx = ModelExporter.buildFbxAscii(mesh)
        assertTrue(fbx.contains("FBXVersion: 7400"))
        assertTrue(fbx.contains("Geometry::core"))

        val stl = ModelExporter.buildStlAscii(mesh)
        assertTrue(stl.contains("solid cyber_drone"))
        assertTrue(stl.contains("endsolid cyber_drone"))
    }

    @Test
    fun autoRigHumanoidWalkAndJumpPoses() {
        val humanoid = ModelBlueprint(
            title = "Mech Knight",
            description = "Articulated humanoid",
            category = "Character",
            detailLevel = DetailLevel.LOW_POLY,
            parts = listOf(
                BlueprintPart("head", PrimitiveShape.SPHERE, Vec3(0f, 1.75f, 0f), Vec3(0f, 0f, 0f), Vec3(0.32f, 0.36f, 0.32f), "#E2E8F0"),
                BlueprintPart("torso", PrimitiveShape.BOX, Vec3(0f, 1.22f, 0f), Vec3(0f, 0f, 0f), Vec3(0.54f, 0.62f, 0.30f), "#22D3EE"),
                BlueprintPart("left_arm", PrimitiveShape.CAPSULE, Vec3(0.42f, 1.22f, 0f), Vec3(0f, 0f, 0f), Vec3(0.16f, 0.56f, 0.16f), "#334155"),
                BlueprintPart("right_arm", PrimitiveShape.CAPSULE, Vec3(-0.42f, 1.22f, 0f), Vec3(0f, 0f, 0f), Vec3(0.16f, 0.56f, 0.16f), "#334155"),
                BlueprintPart("left_thigh", PrimitiveShape.CAPSULE, Vec3(0.16f, 0.62f, 0f), Vec3(0f, 0f, 0f), Vec3(0.20f, 0.45f, 0.20f), "#1E293B"),
                BlueprintPart("left_foot", PrimitiveShape.BOX, Vec3(0.16f, 0.12f, 0.04f), Vec3(0f, 0f, 0f), Vec3(0.20f, 0.14f, 0.28f), "#F59E0B"),
                BlueprintPart("right_thigh", PrimitiveShape.CAPSULE, Vec3(-0.16f, 0.62f, 0f), Vec3(0f, 0f, 0f), Vec3(0.20f, 0.45f, 0.20f), "#1E293B"),
                BlueprintPart("right_foot", PrimitiveShape.BOX, Vec3(-0.16f, 0.12f, 0.04f), Vec3(0f, 0f, 0f), Vec3(0.20f, 0.14f, 0.28f), "#F59E0B")
            )
        )

        val mesh = MeshBuilder.compile(humanoid)
        val rig = AutoRigEngine.autoRig(mesh)

        assertEquals(11, rig.boneCount)
        assertEquals(8, rig.mappedPartCount)
        assertEquals(HumanoidBoneId.HEAD, rig.groupToBone[0])
        assertEquals(HumanoidBoneId.SPINE, rig.groupToBone[1])
        assertEquals(HumanoidBoneId.LEFT_UPPER_ARM, rig.groupToBone[2])
        assertEquals(HumanoidBoneId.RIGHT_UPPER_ARM, rig.groupToBone[3])
        assertEquals(HumanoidBoneId.LEFT_THIGH, rig.groupToBone[4])
        assertEquals(HumanoidBoneId.LEFT_SHIN, rig.groupToBone[5])
        assertEquals(HumanoidBoneId.RIGHT_THIGH, rig.groupToBone[6])
        assertEquals(HumanoidBoneId.RIGHT_SHIN, rig.groupToBone[7])

        // Walk cycle phase 0.25 should swing left & right thighs in opposite Z directions
        val walkPose = AutoRigEngine.evaluatePose(rig, SkeletonAnimationClip.WALK, 0.25f)
        val lAnkleRest = rig.bones.first { it.id == HumanoidBoneId.LEFT_SHIN }.tailPos
        val rAnkleRest = rig.bones.first { it.id == HumanoidBoneId.RIGHT_SHIN }.tailPos
        val lAnkleWalk = walkPose.boneTransforms[HumanoidBoneId.LEFT_SHIN]!!.transformPoint(lAnkleRest)
        val rAnkleWalk = walkPose.boneTransforms[HumanoidBoneId.RIGHT_SHIN]!!.transformPoint(rAnkleRest)
        assertTrue("Expected left and right ankles separated along Z during walk", kotlin.math.abs(lAnkleWalk.z - rAnkleWalk.z) > 0.2f)

        // Jump apex (phase 0.50) should lift the rig significantly upward
        val jumpApex = AutoRigEngine.evaluatePose(rig, SkeletonAnimationClip.JUMP, 0.50f)
        assertTrue("Expected positive vertical lift at jump apex", jumpApex.rootHeightLiftNormalized > 0.2f)
    }

    @Test
    fun autoUvUnwrapAndVertexPaintingExport() {
        val baseMesh = MeshBuilder.compile(sampleBlueprint())

        val smartUnwrapped = UvUnwrapEngine.unwrap(baseMesh, UvUnwrapMethod.SMART_ATLAS)
        assertEquals(UvUnwrapMethod.SMART_ATLAS, smartUnwrapped.uvMethod)
        assertTrue("UV coverage should be positive", smartUnwrapped.uvCoveragePercent > 0f)
        assertEquals(smartUnwrapped.vertices.size, smartUnwrapped.uvs.size)
        assertTrue(smartUnwrapped.uvs.all { it.u in 0f..1f && it.v in 0f..1f })
        assertTrue(smartUnwrapped.triangles.all { it.uv0 == it.i0 && it.uv1 == it.i1 && it.uv2 == it.i2 })

        val cylUnwrapped = UvUnwrapEngine.unwrap(smartUnwrapped, UvUnwrapMethod.CYLINDRICAL)
        assertEquals(UvUnwrapMethod.CYLINDRICAL, cylUnwrapped.uvMethod)
        assertTrue(cylUnwrapped.uvs.all { it.u in 0f..1f && it.v in 0f..1f })

        val brushArgb = 0xFFEF4444.toInt()
        val paintedMesh = UvUnwrapEngine.paintVertices(
            mesh = cylUnwrapped,
            hitWeights = mapOf(0 to 1.0f, 1 to 0.75f, 2 to 0.5f),
            brushArgb = brushArgb,
            isEraser = false
        )
        assertEquals(3, paintedMesh.paintedVertexCount)

        val obj = ModelExporter.buildObj(paintedMesh, "cyber_drone.mtl")
        val firstVertexLine = obj.lineSequence().first { it.startsWith("v ") }
        assertEquals("OBJ vertex with vertex color should have 7 tokens", 7, firstVertexLine.trim().split(Regex("\\s+")).size)
        assertTrue("OBJ should contain vt texture coordinates", obj.contains("vt "))

        val clearedMesh = UvUnwrapEngine.fillVertexColors(paintedMesh, partIndex = null, brushArgb = null)
        assertEquals(0, clearedMesh.paintedVertexCount)
    }

    @Test
    fun physicsSandboxGravityAndCollisions() {
        val mesh = MeshBuilder.compile(sampleBlueprint())
        val cfg = PhysicsConfig(
            enabled = true,
            mode = PhysicsSimulationMode.LOOSE_PARTS,
            arena = SandboxArenaPreset.CRATE_STACK,
            gravityMs2 = 9.8f,
            restitution = 0.65f,
            dropHeight = 1.4f
        )

        var world = PhysicsSandboxEngine.dropFromHeight(
            mesh = mesh,
            mode = cfg.mode,
            arena = cfg.arena,
            dropHeight = cfg.dropHeight
        )
        assertEquals(2, world.bodies.size)
        assertEquals(6, world.propBodies.size)
        val initialY = world.bodies.first().pos.y

        // Simulate 1.8 seconds of gravity & collisions at 60Hz
        repeat(108) {
            world = PhysicsSandboxEngine.step(world, 1f / 60f, cfg)
        }

        assertTrue("Body should fall under gravity", world.bodies.first().pos.y < initialY)
        assertTrue("Should register floor or crate collisions", world.collisionCount > 0)

        // Impulse toss into crate stack should increase velocity
        val tossed = PhysicsSandboxEngine.applyImpulse(
            world = world,
            linearImpulse = Vec3(0f, 1.8f, 1.1f),
            spinImpulse = Vec3(1f, 0.5f, 1f),
            scatterByPart = true
        )
        val telemetry = PhysicsSandboxEngine.computeTelemetry(tossed, cfg)
        assertTrue("Speed should increase after toss impulse", telemetry.speedMs > 1.0f)
    }

    @Test
    fun seamlessTextureBlendingAndSectionAssignment() {
        val width = 32
        val height = 32
        val raw = IntArray(width * height) { idx ->
            val x = idx % width
            val y = idx / width
            val r = (x * 7).coerceIn(0, 255)
            val g = (y * 7).coerceIn(0, 255)
            val b = ((x + y) * 3).coerceIn(0, 255)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val blended = SeamlessTextureProcessor.applyToroidalSeamlessBlend(raw, width, height, 0.125f)
        assertEquals(raw.size, blended.size)

        // Leftmost (x = 0) and rightmost (x = width - 1) border pixels should match closely across the seam
        for (y in 0 until height) {
            val left = blended[y * width]
            val right = blended[y * width + (width - 1)]
            val dr = kotlin.math.abs(((left ushr 16) and 0xFF) - ((right ushr 16) and 0xFF))
            val dg = kotlin.math.abs(((left ushr 8) and 0xFF) - ((right ushr 8) and 0xFF))
            val db = kotlin.math.abs((left and 0xFF) - (right and 0xFF))
            assertTrue("Horizontal seam diff at y=$y should be <= 1, was ($dr,$dg,$db)", dr <= 1 && dg <= 1 && db <= 1)
        }

        // Top (y = 0) and bottom (y = height - 1) border pixels should match closely across the seam
        for (x in 0 until width) {
            val top = blended[x]
            val bottom = blended[(height - 1) * width + x]
            val dr = kotlin.math.abs(((top ushr 16) and 0xFF) - ((bottom ushr 16) and 0xFF))
            val dg = kotlin.math.abs(((top ushr 8) and 0xFF) - ((bottom ushr 8) and 0xFF))
            val db = kotlin.math.abs((top and 0xFF) - (bottom and 0xFF))
            assertTrue("Vertical seam diff at x=$x should be <= 1, was ($dr,$dg,$db)", dr <= 1 && dg <= 1 && db <= 1)
        }

        // Section-level CustomTextureMap assignment leaves other sections untouched
        val baseMesh = MeshBuilder.compile(sampleBlueprint())
        val tex = CustomTextureMap(
            id = "tex_test_1",
            prompt = "Brushed Titanium",
            width = width,
            height = height,
            argbPixels = blended,
            pngBytes = byteArrayOf(1, 2, 3, 4),
            tileScale = 3.0f
        )
        val updatedMats = baseMesh.materials.mapIndexed { idx, mat ->
            if (idx == 0) mat.copy(customTexture = tex) else mat
        }
        val texturedMesh = baseMesh.copy(materials = updatedMats)
        assertEquals(tex, texturedMesh.materials[0].customTexture)
        assertEquals(null, texturedMesh.materials[1].customTexture)
    }

    @Test
    fun arProjectionMultipliesMatricesAndProjectsPoints() {
        val identity = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
        val moved = ArProjection.multiply(ArProjection.translation(2f, 3f, -4f), identity)
        assertEquals(2f, moved[12], 0.0001f)
        assertEquals(3f, moved[13], 0.0001f)
        assertEquals(-4f, moved[14], 0.0001f)

        val scaled = ArProjection.multiply(ArProjection.scale(2f), ArProjection.translation(1f, 0f, 0f))
        assertEquals(2f, scaled[12], 0.0001f)
        assertEquals(2f, scaled[0], 0.0001f)

        val center = ArProjection.project(identity, 0f, 0f, 0.5f, 200f, 100f)
        assertEquals(100f, center[0], 0.0001f)
        assertEquals(50f, center[1], 0.0001f)
        assertEquals(0.5f, center[2], 0.0001f)
        assertEquals(1f, center[3], 0.0001f)

        // A point behind the camera must report w <= 0 so callers can skip it.
        val behindMatrix = identity.copyOf()
        behindMatrix[15] = -1f
        val behind = ArProjection.project(behindMatrix, 0f, 0f, 0f, 100f, 100f)
        assertTrue(behind[3] <= 0f)

        val normal = ArProjection.rotateNormalY(0f, 1f, 0f, 1.5707964f)
        assertEquals(0f, normal[0], 0.0001f)
        assertEquals(1f, normal[1], 0.0001f)
        assertEquals(0f, normal[2], 0.0001f)
    }

    @Test
    fun textureUpscalerEnlargesSeamlessTextureOnDevice() {
        val size = 64
        // A smooth horizontal cosine tile: the left and right columns match exactly.
        val pixels = IntArray(size * size) { i ->
            val x = i % size
            val y = i / size
            val r = (128 + 100 * kotlin.math.cos(2.0 * Math.PI * x / size))
                .roundToInt().coerceIn(0, 255)
            val g = (128 + 100 * kotlin.math.cos(2.0 * Math.PI * y / size))
                .roundToInt().coerceIn(0, 255)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or 90
        }
        val texture = CustomTextureMap(
            id = "base",
            prompt = "test tile",
            width = size,
            height = size,
            argbPixels = pixels,
            tileScale = 2f
        )

        val doubled = TextureUpscaler.upscale(texture, 2)
        assertEquals(128, doubled.width)
        assertEquals(128, doubled.height)
        assertEquals(128 * 128, doubled.argbPixels.size)
        assertTrue(doubled.id != texture.id)
        assertEquals(2f, doubled.tileScale)
        assertTrue("Upscaled pixels must stay opaque", doubled.argbPixels.all { (it ushr 24) == 0xFF })

        val quadrupled = TextureUpscaler.upscale(texture, 4)
        assertEquals(256, quadrupled.width)
        assertEquals(256 * 256, quadrupled.argbPixels.size)

        // The wrap seam must stay as smooth as an interior column pair.
        fun meanRedGap(t: CustomTextureMap, xa: Int, xb: Int): Float {
            var sum = 0
            for (y in 0 until t.height) {
                val a = t.argbPixels[y * t.width + xa] ushr 16 and 0xFF
                val b = t.argbPixels[y * t.width + xb] ushr 16 and 0xFF
                sum += kotlin.math.abs(a - b)
            }
            return sum.toFloat() / t.height
        }
        for (variant in listOf(doubled, quadrupled)) {
            val seam = meanRedGap(variant, 0, variant.width - 1)
            val interior = meanRedGap(variant, variant.width / 2 - 1, variant.width / 2)
            assertTrue(
                "Wrap seam (${seam}) should not be worse than interior (${interior}) at ${variant.width}px",
                seam <= interior + 1f
            )
        }

        // Transparency must survive the sharpen pass.
        val faded = texture.copy(
            argbPixels = texture.argbPixels.map { (0x80 shl 24) or (it and 0xFFFFFF) }.toIntArray()
        )
        assertTrue(
            "Alpha must be preserved",
            TextureUpscaler.upscale(faded, 2).argbPixels.all { (it ushr 24) == 0x80 }
        )

        // Size cap: no upscale past MAX_DIMENSION, and a padded source is left alone.
        val medium = texture.copy(width = 512, height = 256, argbPixels = IntArray(0))
        assertEquals(2, TextureUpscaler.effectiveFactor(medium, 2))
        assertEquals(2, TextureUpscaler.effectiveFactor(medium, 4))
        assertEquals(1, TextureUpscaler.effectiveFactor(texture.copy(width = 1024, height = 1024), 2))
        assertTrue(TextureUpscaler.upscale(medium, 2) === medium)
    }

    @Test
    fun lodChainGenerationReducesPolygonsAndPreservesValidity() {
        val highDetailBlueprint = sampleBlueprint().copy(detailLevel = DetailLevel.HIGH_DETAIL)
        val sourceMesh = UvUnwrapEngine.paintVertices(
            mesh = MeshBuilder.compile(highDetailBlueprint),
            hitWeights = mapOf(0 to 1.0f, 1 to 1.0f, 2 to 1.0f),
            brushArgb = 0xFF22D3EE.toInt(),
            isEraser = false
        )

        val variants = LodGeneratorEngine.generateLodChain(
            sourceMesh = sourceMesh,
            config = LodGenerationConfig(
                customRatio = 0.35f,
                cullTinyDetailsOnLowLod = true,
                preserveHardEdges = true
            )
        )

        assertEquals(4, variants.size)
        val lod0 = variants.first { it.tier == LodTier.LOD0 }
        val lod1 = variants.first { it.tier == LodTier.LOD1 }
        val lod2 = variants.first { it.tier == LodTier.LOD2 }
        val lod3 = variants.first { it.tier == LodTier.LOD3 }

        assertEquals(sourceMesh.triangleCount, lod0.mesh.triangleCount)
        assertTrue(
            "LOD1 (${lod1.mesh.triangleCount}) should have fewer triangles than LOD0 (${lod0.mesh.triangleCount})",
            lod1.mesh.triangleCount < lod0.mesh.triangleCount
        )
        assertTrue(
            "LOD2 (${lod2.mesh.triangleCount}) should have fewer triangles than LOD1 (${lod1.mesh.triangleCount})",
            lod2.mesh.triangleCount < lod1.mesh.triangleCount
        )
        assertTrue(
            "LOD3 (${lod3.mesh.triangleCount}) should have fewer triangles than LOD2 (${lod2.mesh.triangleCount})",
            lod3.mesh.triangleCount < lod2.mesh.triangleCount
        )
        assertTrue("LOD3 should achieve at least 70% triangle reduction", lod3.reductionPercent >= 70)

        for (variant in variants) {
            val m = variant.mesh
            assertEquals(m.vertices.size, m.normals.size)
            assertEquals(m.vertices.size, m.uvs.size)
            assertTrue("LOD ${variant.tier} should remain non-empty", m.triangleCount > 0 && m.groups.isNotEmpty())
            assertTrue(
                "All triangle indices must remain in bounds for ${variant.tier}",
                m.triangles.all { t ->
                    t.i0 in m.vertices.indices &&
                        t.i1 in m.vertices.indices &&
                        t.i2 in m.vertices.indices &&
                        t.materialIndex in m.materials.indices
                }
            )
            val obj = ModelExporter.buildObj(m, "lod.mtl")
            assertTrue("LOD ${variant.tier} should export valid OBJ faces", obj.contains("f "))
        }
    }
}
