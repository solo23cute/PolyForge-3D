package com.example.mesh

import com.example.model.BlueprintPart
import com.example.model.CompiledMesh
import com.example.model.DetailLevel
import com.example.model.MaterialSpec
import com.example.model.MeshGroup
import com.example.model.ModelBlueprint
import com.example.model.PrimitiveShape
import com.example.model.ShaderStyle
import com.example.model.SurfaceTexturePattern
import com.example.model.TriangleFace
import com.example.model.Vec2
import com.example.model.Vec3
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object MeshBuilder {

    fun compile(blueprint: ModelBlueprint): CompiledMesh {
        val vertices = ArrayList<Vec3>()
        val normals = ArrayList<Vec3>()
        val uvs = ArrayList<Vec2>()
        val triangles = ArrayList<TriangleFace>()
        val materials = ArrayList<MaterialSpec>()
        val groups = ArrayList<MeshGroup>()

        val segMult = blueprint.detailLevel.segmentMultiplier

        blueprint.parts.forEachIndexed { index, part ->
            val matIndex = materials.size
            val argb = parseColorHex(part.colorHex)
            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val sanitizedName = sanitizeIdentifier(part.name, "part_$index")

            materials.add(
                MaterialSpec(
                    name = "${sanitizedName}_mat",
                    colorArgb = argb,
                    r = r,
                    g = g,
                    b = b,
                    metallic = part.metallic.coerceIn(0f, 1f),
                    roughness = part.roughness.coerceIn(0.05f, 1f),
                    emissive = part.emissive,
                    shaderStyle = part.shaderStyle,
                    texturePattern = part.texturePattern
                )
            )

            val startVert = vertices.size
            val startTri = triangles.size

            val localGeom = generatePrimitive(part.shape, segMult)
            val rot = eulerDegToMatrix(part.rotationDeg)
            val safeScale = Vec3(
                x = if (kotlin.math.abs(part.scale.x) < 0.02f) 0.02f else part.scale.x,
                y = if (kotlin.math.abs(part.scale.y) < 0.02f) 0.02f else part.scale.y,
                z = if (kotlin.math.abs(part.scale.z) < 0.02f) 0.02f else part.scale.z
            )
            val invScale = Vec3(1f / safeScale.x, 1f / safeScale.y, 1f / safeScale.z)

            for (v in localGeom.vertices) {
                val scaled = Vec3(v.x * safeScale.x, v.y * safeScale.y, v.z * safeScale.z)
                val rotated = rotateVec(rot, scaled)
                vertices.add(rotated + part.position)
            }

            for (n in localGeom.normals) {
                val nScaled = Vec3(n.x * invScale.x, n.y * invScale.y, n.z * invScale.z)
                val nRot = rotateVec(rot, nScaled).normalized()
                normals.add(nRot)
            }

            uvs.addAll(localGeom.uvs)

            for (tri in localGeom.indices) {
                val a = startVert + tri.first
                val bIdx = startVert + tri.second
                val c = startVert + tri.third
                triangles.add(
                    TriangleFace(
                        i0 = a,
                        i1 = bIdx,
                        i2 = c,
                        n0 = a,
                        n1 = bIdx,
                        n2 = c,
                        uv0 = a,
                        uv1 = bIdx,
                        uv2 = c,
                        materialIndex = matIndex
                    )
                )
            }

            groups.add(
                MeshGroup(
                    name = sanitizedName,
                    materialIndex = matIndex,
                    startVertex = startVert,
                    vertexCount = vertices.size - startVert,
                    startTriangle = startTri,
                    triangleCount = triangles.size - startTri
                )
            )
        }

        if (vertices.isEmpty()) {
            val fallback = generatePrimitive(PrimitiveShape.ICOSAHEDRON, 1)
            vertices.addAll(fallback.vertices)
            normals.addAll(fallback.normals)
            uvs.addAll(fallback.uvs)
            materials.add(MaterialSpec("default_mat", 0xFF22D3EE.toInt(), 0.13f, 0.83f, 0.93f, 0.2f, 0.4f, false))
            fallback.indices.forEach {
                triangles.add(TriangleFace(it.first, it.second, it.third, it.first, it.second, it.third, it.first, it.second, it.third, 0))
            }
            groups.add(MeshGroup("core", 0, 0, vertices.size, 0, triangles.size))
        }

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        for (v in vertices) {
            minX = min(minX, v.x)
            minY = min(minY, v.y)
            minZ = min(minZ, v.z)
            maxX = max(maxX, v.x)
            maxY = max(maxY, v.y)
            maxZ = max(maxZ, v.z)
        }

        val boundsMin = Vec3(minX, minY, minZ)
        val boundsMax = Vec3(maxX, maxY, maxZ)
        val center = Vec3(
            (minX + maxX) * 0.5f,
            (minY + maxY) * 0.5f,
            (minZ + maxZ) * 0.5f
        )

        var maxDistSq = 0.01f
        for (v in vertices) {
            val d = v - center
            val dSq = d.dot(d)
            if (dSq > maxDistSq) maxDistSq = dSq
        }

        return CompiledMesh(
            title = blueprint.title,
            description = blueprint.description,
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            triangles = triangles,
            materials = materials,
            groups = groups,
            boundsMin = boundsMin,
            boundsMax = boundsMax,
            center = center,
            boundingRadius = sqrt(maxDistSq)
        )
    }

    private data class RawGeom(
        val vertices: List<Vec3>,
        val normals: List<Vec3>,
        val uvs: List<Vec2>,
        val indices: List<Triple<Int, Int, Int>>
    )

    private fun generatePrimitive(shape: PrimitiveShape, segMult: Int): RawGeom {
        return when (shape) {
            PrimitiveShape.BOX -> buildBox()
            PrimitiveShape.SPHERE -> buildSphere(rings = 6 * segMult + 4, sectors = 8 * segMult + 6)
            PrimitiveShape.CYLINDER -> buildCylinder(sectors = 8 * segMult + 6)
            PrimitiveShape.CONE -> buildCone(sectors = 8 * segMult + 6)
            PrimitiveShape.TORUS -> buildTorus(majorSeg = 10 * segMult + 8, minorSeg = 6 * segMult + 4)
            PrimitiveShape.CAPSULE -> buildCapsule(rings = 4 * segMult + 3, sectors = 8 * segMult + 6)
            PrimitiveShape.PRISM -> buildCylinder(sectors = 6)
            PrimitiveShape.PYRAMID -> buildCone(sectors = 4)
            PrimitiveShape.ICOSAHEDRON -> buildIcosahedron()
        }
    }

    private fun buildBox(): RawGeom {
        val verts = ArrayList<Vec3>()
        val norms = ArrayList<Vec3>()
        val uvs = ArrayList<Vec2>()
        val idx = ArrayList<Triple<Int, Int, Int>>()

        fun addQuad(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, n: Vec3) {
            val base = verts.size
            verts.add(p0); verts.add(p1); verts.add(p2); verts.add(p3)
            repeat(4) { norms.add(n) }
            uvs.add(Vec2(0f, 0f)); uvs.add(Vec2(1f, 0f)); uvs.add(Vec2(1f, 1f)); uvs.add(Vec2(0f, 1f))
            idx.add(Triple(base, base + 1, base + 2))
            idx.add(Triple(base, base + 2, base + 3))
        }

        val h = 0.5f
        addQuad(Vec3(-h, -h, h), Vec3(h, -h, h), Vec3(h, h, h), Vec3(-h, h, h), Vec3(0f, 0f, 1f))
        addQuad(Vec3(h, -h, -h), Vec3(-h, -h, -h), Vec3(-h, h, -h), Vec3(h, h, -h), Vec3(0f, 0f, -1f))
        addQuad(Vec3(-h, h, h), Vec3(h, h, h), Vec3(h, h, -h), Vec3(-h, h, -h), Vec3(0f, 1f, 0f))
        addQuad(Vec3(-h, -h, -h), Vec3(h, -h, -h), Vec3(h, -h, h), Vec3(-h, -h, h), Vec3(0f, -1f, 0f))
        addQuad(Vec3(h, -h, h), Vec3(h, -h, -h), Vec3(h, h, -h), Vec3(h, h, h), Vec3(1f, 0f, 0f))
        addQuad(Vec3(-h, -h, -h), Vec3(-h, -h, h), Vec3(-h, h, h), Vec3(-h, h, -h), Vec3(-1f, 0f, 0f))

        return RawGeom(verts, norms, uvs, idx)
    }

    private fun buildSphere(rings: Int, sectors: Int): RawGeom {
        val verts = ArrayList<Vec3>()
        val norms = ArrayList<Vec3>()
        val uvs = ArrayList<Vec2>()
        val idx = ArrayList<Triple<Int, Int, Int>>()

        val r = 0.5f
        for (i in 0..rings) {
            val v = i.toFloat() / rings
            val phi = v * PI.toFloat()
            for (j in 0..sectors) {
                val u = j.toFloat() / sectors
                val theta = u * 2f * PI.toFloat()
                val nx = sin(phi) * cos(theta)
                val ny = cos(phi)
                val nz = sin(phi) * sin(theta)
                verts.add(Vec3(nx * r, ny * r, nz * r))
                norms.add(Vec3(nx, ny, nz).normalized())
                uvs.add(Vec2(u, v))
            }
        }

        val stride = sectors + 1
        for (i in 0 until rings) {
            for (j in 0 until sectors) {
                val a = i * stride + j
                val b = (i + 1) * stride + j
                val c = (i + 1) * stride + (j + 1)
                val d = i * stride + (j + 1)
                if (i != 0) idx.add(Triple(a, b, d))
                if (i != rings - 1) idx.add(Triple(b, c, d))
            }
        }
        return RawGeom(verts, norms, uvs, idx)
    }

    private fun buildCylinder(sectors: Int): RawGeom {
        val verts = ArrayList<Vec3>()
        val norms = ArrayList<Vec3>()
        val uvs = ArrayList<Vec2>()
        val idx = ArrayList<Triple<Int, Int, Int>>()

        val r = 0.5f
        val h = 0.5f
        for (j in 0..sectors) {
            val u = j.toFloat() / sectors
            val theta = u * 2f * PI.toFloat()
            val cx = cos(theta)
            val cz = sin(theta)
            verts.add(Vec3(cx * r, -h, cz * r))
            norms.add(Vec3(cx, 0f, cz))
            uvs.add(Vec2(u, 0f))

            verts.add(Vec3(cx * r, h, cz * r))
            norms.add(Vec3(cx, 0f, cz))
            uvs.add(Vec2(u, 1f))
        }
        for (j in 0 until sectors) {
            val b0 = j * 2
            val t0 = b0 + 1
            val b1 = b0 + 2
            val t1 = b0 + 3
            idx.add(Triple(b0, t0, t1))
            idx.add(Triple(b0, t1, b1))
        }

        // Top cap
        val topCenter = verts.size
        verts.add(Vec3(0f, h, 0f)); norms.add(Vec3(0f, 1f, 0f)); uvs.add(Vec2(0.5f, 0.5f))
        for (j in 0 until sectors) {
            val a = j.toFloat() / sectors * 2f * PI.toFloat()
            val b = (j + 1).toFloat() / sectors * 2f * PI.toFloat()
            val v1 = verts.size
            verts.add(Vec3(cos(a) * r, h, sin(a) * r)); norms.add(Vec3(0f, 1f, 0f)); uvs.add(Vec2(0.5f + 0.5f * cos(a), 0.5f + 0.5f * sin(a)))
            val v2 = verts.size
            verts.add(Vec3(cos(b) * r, h, sin(b) * r)); norms.add(Vec3(0f, 1f, 0f)); uvs.add(Vec2(0.5f + 0.5f * cos(b), 0.5f + 0.5f * sin(b)))
            idx.add(Triple(topCenter, v2, v1))
        }

        // Bottom cap
        val botCenter = verts.size
        verts.add(Vec3(0f, -h, 0f)); norms.add(Vec3(0f, -1f, 0f)); uvs.add(Vec2(0.5f, 0.5f))
        for (j in 0 until sectors) {
            val a = j.toFloat() / sectors * 2f * PI.toFloat()
            val b = (j + 1).toFloat() / sectors * 2f * PI.toFloat()
            val v1 = verts.size
            verts.add(Vec3(cos(a) * r, -h, sin(a) * r)); norms.add(Vec3(0f, -1f, 0f)); uvs.add(Vec2(0.5f + 0.5f * cos(a), 0.5f + 0.5f * sin(a)))
            val v2 = verts.size
            verts.add(Vec3(cos(b) * r, -h, sin(b) * r)); norms.add(Vec3(0f, -1f, 0f)); uvs.add(Vec2(0.5f + 0.5f * cos(b), 0.5f + 0.5f * sin(b)))
            idx.add(Triple(botCenter, v1, v2))
        }

        return RawGeom(verts, norms, uvs, idx)
    }

    private fun buildCone(sectors: Int): RawGeom {
        val verts = ArrayList<Vec3>()
        val norms = ArrayList<Vec3>()
        val uvs = ArrayList<Vec2>()
        val idx = ArrayList<Triple<Int, Int, Int>>()

        val r = 0.5f
        val h = 0.5f
        val slope = r / (2f * h)

        for (j in 0 until sectors) {
            val a0 = j.toFloat() / sectors * 2f * PI.toFloat()
            val a1 = (j + 1).toFloat() / sectors * 2f * PI.toFloat()
            val amid = (a0 + a1) * 0.5f

            val p0 = Vec3(cos(a0) * r, -h, sin(a0) * r)
            val p1 = Vec3(cos(a1) * r, -h, sin(a1) * r)
            val apex = Vec3(0f, h, 0f)
            val n0 = Vec3(cos(a0), slope, sin(a0)).normalized()
            val n1 = Vec3(cos(a1), slope, sin(a1)).normalized()
            val nApex = Vec3(cos(amid), slope, sin(amid)).normalized()

            val base = verts.size
            verts.add(p0); norms.add(n0); uvs.add(Vec2(j.toFloat() / sectors, 0f))
            verts.add(apex); norms.add(nApex); uvs.add(Vec2((j + 0.5f) / sectors, 1f))
            verts.add(p1); norms.add(n1); uvs.add(Vec2((j + 1f) / sectors, 0f))
            idx.add(Triple(base, base + 1, base + 2))
        }

        val botCenter = verts.size
        verts.add(Vec3(0f, -h, 0f)); norms.add(Vec3(0f, -1f, 0f)); uvs.add(Vec2(0.5f, 0.5f))
        for (j in 0 until sectors) {
            val a0 = j.toFloat() / sectors * 2f * PI.toFloat()
            val a1 = (j + 1).toFloat() / sectors * 2f * PI.toFloat()
            val v1 = verts.size
            verts.add(Vec3(cos(a0) * r, -h, sin(a0) * r)); norms.add(Vec3(0f, -1f, 0f)); uvs.add(Vec2(0.5f + 0.5f * cos(a0), 0.5f + 0.5f * sin(a0)))
            val v2 = verts.size
            verts.add(Vec3(cos(a1) * r, -h, sin(a1) * r)); norms.add(Vec3(0f, -1f, 0f)); uvs.add(Vec2(0.5f + 0.5f * cos(a1), 0.5f + 0.5f * sin(a1)))
            idx.add(Triple(botCenter, v1, v2))
        }

        return RawGeom(verts, norms, uvs, idx)
    }

    private fun buildTorus(majorSeg: Int, minorSeg: Int): RawGeom {
        val verts = ArrayList<Vec3>()
        val norms = ArrayList<Vec3>()
        val uvs = ArrayList<Vec2>()
        val idx = ArrayList<Triple<Int, Int, Int>>()

        val majorR = 0.36f
        val minorR = 0.14f

        for (i in 0..majorSeg) {
            val u = i.toFloat() / majorSeg
            val theta = u * 2f * PI.toFloat()
            val cosT = cos(theta)
            val sinT = sin(theta)
            for (j in 0..minorSeg) {
                val v = j.toFloat() / minorSeg
                val phi = v * 2f * PI.toFloat()
                val cosP = cos(phi)
                val sinP = sin(phi)

                val x = (majorR + minorR * cosP) * cosT
                val y = minorR * sinP
                val z = (majorR + minorR * cosP) * sinT

                val nx = cosP * cosT
                val ny = sinP
                val nz = cosP * sinT

                verts.add(Vec3(x, y, z))
                norms.add(Vec3(nx, ny, nz).normalized())
                uvs.add(Vec2(u, v))
            }
        }

        val stride = minorSeg + 1
        for (i in 0 until majorSeg) {
            for (j in 0 until minorSeg) {
                val a = i * stride + j
                val b = (i + 1) * stride + j
                val c = (i + 1) * stride + (j + 1)
                val d = i * stride + (j + 1)
                idx.add(Triple(a, b, d))
                idx.add(Triple(b, c, d))
            }
        }
        return RawGeom(verts, norms, uvs, idx)
    }

    private fun buildCapsule(rings: Int, sectors: Int): RawGeom {
        val verts = ArrayList<Vec3>()
        val norms = ArrayList<Vec3>()
        val uvs = ArrayList<Vec2>()
        val idx = ArrayList<Triple<Int, Int, Int>>()

        val r = 0.32f
        val halfCyl = 0.25f
        val totalRings = rings * 2 + 1

        for (i in 0..totalRings) {
            val isTop = i <= rings
            val localFrac = if (isTop) i.toFloat() / rings * 0.5f else 0.5f + ((i - rings - 1).toFloat() / rings) * 0.5f
            val phi = localFrac * PI.toFloat()
            val yOffset = if (isTop) halfCyl else -halfCyl

            for (j in 0..sectors) {
                val u = j.toFloat() / sectors
                val theta = u * 2f * PI.toFloat()
                val nx = sin(phi) * cos(theta)
                val ny = cos(phi)
                val nz = sin(phi) * sin(theta)
                verts.add(Vec3(nx * r, ny * r + yOffset, nz * r))
                norms.add(Vec3(nx, ny, nz).normalized())
                uvs.add(Vec2(u, i.toFloat() / totalRings))
            }
        }

        val stride = sectors + 1
        for (i in 0 until totalRings) {
            for (j in 0 until sectors) {
                val a = i * stride + j
                val b = (i + 1) * stride + j
                val c = (i + 1) * stride + (j + 1)
                val d = i * stride + (j + 1)
                idx.add(Triple(a, b, d))
                idx.add(Triple(b, c, d))
            }
        }
        return RawGeom(verts, norms, uvs, idx)
    }

    private fun buildIcosahedron(): RawGeom {
        val t = ((1.0 + sqrt(5.0)) / 2.0).toFloat()
        val raw = listOf(
            Vec3(-1f, t, 0f), Vec3(1f, t, 0f), Vec3(-1f, -t, 0f), Vec3(1f, -t, 0f),
            Vec3(0f, -1f, t), Vec3(0f, 1f, t), Vec3(0f, -1f, -t), Vec3(0f, 1f, -t),
            Vec3(t, 0f, -1f), Vec3(t, 0f, 1f), Vec3(-t, 0f, -1f), Vec3(-t, 0f, 1f)
        ).map { it.normalized() * 0.5f }

        val faces = listOf(
            Triple(0, 11, 5), Triple(0, 5, 1), Triple(0, 1, 7), Triple(0, 7, 10), Triple(0, 10, 11),
            Triple(1, 5, 9), Triple(5, 11, 4), Triple(11, 10, 2), Triple(10, 7, 6), Triple(7, 1, 8),
            Triple(3, 9, 4), Triple(3, 4, 2), Triple(3, 2, 6), Triple(3, 6, 8), Triple(3, 8, 9),
            Triple(4, 9, 5), Triple(2, 4, 11), Triple(6, 2, 10), Triple(8, 6, 7), Triple(9, 8, 1)
        )

        val verts = ArrayList<Vec3>()
        val norms = ArrayList<Vec3>()
        val uvs = ArrayList<Vec2>()
        val idx = ArrayList<Triple<Int, Int, Int>>()

        for (f in faces) {
            val v0 = raw[f.first]
            val v1 = raw[f.second]
            val v2 = raw[f.third]
            val n = (v1 - v0).cross(v2 - v0).normalized()
            val base = verts.size
            verts.add(v0); verts.add(v1); verts.add(v2)
            norms.add(n); norms.add(n); norms.add(n)
            uvs.add(Vec2(0f, 0f)); uvs.add(Vec2(1f, 0f)); uvs.add(Vec2(0.5f, 1f))
            idx.add(Triple(base, base + 1, base + 2))
        }
        return RawGeom(verts, norms, uvs, idx)
    }

    private fun eulerDegToMatrix(deg: Vec3): FloatArray {
        val rx = deg.x * PI.toFloat() / 180f
        val ry = deg.y * PI.toFloat() / 180f
        val rz = deg.z * PI.toFloat() / 180f

        val cx = cos(rx); val sx = sin(rx)
        val cy = cos(ry); val sy = sin(ry)
        val cz = cos(rz); val sz = sin(rz)

        // Z * Y * X rotation
        return floatArrayOf(
            cy * cz, cz * sx * sy - cx * sz, cx * cz * sy + sx * sz,
            cy * sz, cx * cz + sx * sy * sz, cx * sy * sz - cz * sx,
            -sy, cy * sx, cx * cy
        )
    }

    private fun rotateVec(m: FloatArray, v: Vec3): Vec3 {
        return Vec3(
            m[0] * v.x + m[1] * v.y + m[2] * v.z,
            m[3] * v.x + m[4] * v.y + m[5] * v.z,
            m[6] * v.x + m[7] * v.y + m[8] * v.z
        )
    }

    fun parseColorHex(hex: String): Int {
        val cleaned = hex.trim().removePrefix("#")
        return try {
            when (cleaned.length) {
                6 -> (0xFF000000L or cleaned.toLong(16)).toInt()
                8 -> cleaned.toLong(16).toInt()
                else -> 0xFF22D3EE.toInt()
            }
        } catch (_: Exception) {
            0xFF22D3EE.toInt()
        }
    }

    private fun sanitizeIdentifier(raw: String, fallback: String): String {
        val clean = raw.trim().lowercase().replace(Regex("[^a-z0-9_]+"), "_").trim('_')
        return clean.ifEmpty { fallback }
    }
}

object BlueprintJsonCodec {
    fun toJson(blueprint: ModelBlueprint): String {
        val root = JSONObject()
        root.put("title", blueprint.title)
        root.put("description", blueprint.description)
        root.put("category", blueprint.category)
        root.put("detailLevel", blueprint.detailLevel.name)

        val partsArr = JSONArray()
        for (p in blueprint.parts) {
            val obj = JSONObject()
            obj.put("name", p.name)
            obj.put("shape", p.shape.wireName)
            obj.put("px", p.position.x.toDouble())
            obj.put("py", p.position.y.toDouble())
            obj.put("pz", p.position.z.toDouble())
            obj.put("rx", p.rotationDeg.x.toDouble())
            obj.put("ry", p.rotationDeg.y.toDouble())
            obj.put("rz", p.rotationDeg.z.toDouble())
            obj.put("sx", p.scale.x.toDouble())
            obj.put("sy", p.scale.y.toDouble())
            obj.put("sz", p.scale.z.toDouble())
            obj.put("colorHex", p.colorHex)
            obj.put("metallic", p.metallic.toDouble())
            obj.put("roughness", p.roughness.toDouble())
            obj.put("emissive", p.emissive)
            obj.put("shaderStyle", p.shaderStyle.name)
            obj.put("texturePattern", p.texturePattern.name)
            partsArr.put(obj)
        }
        root.put("parts", partsArr)
        return root.toString()
    }

    fun fromJson(jsonStr: String): ModelBlueprint {
        val root = JSONObject(jsonStr)
        val detail = runCatching {
            DetailLevel.valueOf(root.optString("detailLevel", DetailLevel.STYLIZED.name))
        }.getOrDefault(DetailLevel.STYLIZED)

        val partsArr = root.optJSONArray("parts") ?: JSONArray()
        val parts = (0 until partsArr.length()).map { i ->
            val obj = partsArr.getJSONObject(i)
            BlueprintPart(
                name = obj.optString("name", "part_$i"),
                shape = PrimitiveShape.fromString(obj.optString("shape", "box")),
                position = Vec3(
                    obj.optDouble("px", 0.0).toFloat(),
                    obj.optDouble("py", 0.0).toFloat(),
                    obj.optDouble("pz", 0.0).toFloat()
                ),
                rotationDeg = Vec3(
                    obj.optDouble("rx", 0.0).toFloat(),
                    obj.optDouble("ry", 0.0).toFloat(),
                    obj.optDouble("rz", 0.0).toFloat()
                ),
                scale = Vec3(
                    obj.optDouble("sx", 1.0).toFloat(),
                    obj.optDouble("sy", 1.0).toFloat(),
                    obj.optDouble("sz", 1.0).toFloat()
                ),
                colorHex = obj.optString("colorHex", "#22D3EE"),
                metallic = obj.optDouble("metallic", 0.2).toFloat(),
                roughness = obj.optDouble("roughness", 0.5).toFloat(),
                emissive = obj.optBoolean("emissive", false),
                shaderStyle = runCatching {
                    ShaderStyle.valueOf(obj.optString("shaderStyle", ShaderStyle.PBR_STANDARD.name))
                }.getOrDefault(ShaderStyle.PBR_STANDARD),
                texturePattern = runCatching {
                    SurfaceTexturePattern.valueOf(obj.optString("texturePattern", SurfaceTexturePattern.SMOOTH.name))
                }.getOrDefault(SurfaceTexturePattern.SMOOTH)
            )
        }

        return ModelBlueprint(
            title = root.optString("title", "Untitled 3D Model"),
            description = root.optString("description", ""),
            category = root.optString("category", "Character"),
            detailLevel = detail,
            parts = parts
        )
    }
}
