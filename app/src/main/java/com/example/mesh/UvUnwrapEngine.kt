package com.example.mesh

import com.example.model.CompiledMesh
import com.example.model.TriangleFace
import com.example.model.UvUnwrapMethod
import com.example.model.Vec2
import com.example.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object UvUnwrapEngine {

    /**
     * Automatically unwraps every part group into non-overlapping [0..1] UV atlas islands
     * using the chosen projection method, preserving 1-to-1 per-vertex UV indexing for
     * OBJ, FBX, glTF, and GLB compatibility.
     */
    fun unwrap(
        mesh: CompiledMesh,
        method: UvUnwrapMethod,
        paddingRatio: Float = 0.06f
    ): CompiledMesh {
        if (mesh.vertices.isEmpty()) return mesh

        val newUvs = MutableList(mesh.vertices.size) { Vec2(0.5f, 0.5f) }
        val groupCount = mesh.groups.size.coerceAtLeast(1)
        val cols = ceil(sqrt(groupCount.toDouble())).toInt().coerceAtLeast(1)
        val rows = ceil(groupCount.toDouble() / cols).toInt().coerceAtLeast(1)
        val cellW = 1f / cols.toFloat()
        val cellH = 1f / rows.toFloat()
        val padX = cellW * paddingRatio.coerceIn(0.01f, 0.2f)
        val padY = cellH * paddingRatio.coerceIn(0.01f, 0.2f)
        val usableW = (cellW - 2f * padX).coerceAtLeast(0.01f)
        val usableH = (cellH - 2f * padY).coerceAtLeast(0.01f)

        val groupsToProcess = if (mesh.groups.isEmpty()) {
            listOf(
                com.example.model.MeshGroup(
                    name = "mesh",
                    materialIndex = 0,
                    startVertex = 0,
                    vertexCount = mesh.vertices.size,
                    startTriangle = 0,
                    triangleCount = mesh.triangles.size
                )
            )
        } else {
            mesh.groups
        }

        groupsToProcess.forEachIndexed { gIdx, group ->
            val vStart = group.startVertex.coerceIn(0, mesh.vertices.size)
            val vEnd = (group.startVertex + group.vertexCount).coerceIn(vStart, mesh.vertices.size)
            if (vStart >= vEnd) return@forEachIndexed

            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY

            for (vi in vStart until vEnd) {
                val p = mesh.vertices[vi]
                minX = min(minX, p.x); minY = min(minY, p.y); minZ = min(minZ, p.z)
                maxX = max(maxX, p.x); maxY = max(maxY, p.y); maxZ = max(maxZ, p.z)
            }

            val spanX = (maxX - minX).coerceAtLeast(1e-4f)
            val spanY = (maxY - minY).coerceAtLeast(1e-4f)
            val spanZ = (maxZ - minZ).coerceAtLeast(1e-4f)
            val cx = (minX + maxX) * 0.5f
            val cy = (minY + maxY) * 0.5f
            val cz = (minZ + maxZ) * 0.5f

            val col = gIdx % cols
            val row = gIdx / cols
            val uOrigin = col * cellW + padX
            val vOrigin = row * cellH + padY

            for (vi in vStart until vEnd) {
                val p = mesh.vertices[vi]
                val n = mesh.normals.getOrNull(vi) ?: Vec3(0f, 1f, 0f)
                val nx = (p.x - minX) / spanX
                val ny = (p.y - minY) / spanY
                val nz = (p.z - minZ) / spanZ

                val (uLocal, vLocal) = when (method) {
                    UvUnwrapMethod.SMART_ATLAS -> {
                        val ax = abs(n.x)
                        val ay = abs(n.y)
                        val az = abs(n.z)
                        when {
                            ay >= ax && ay >= az -> nx to nz
                            ax >= ay && ax >= az -> nz to ny
                            else -> nx to ny
                        }
                    }
                    UvUnwrapMethod.PLANAR_XY -> {
                        nx to ny
                    }
                    UvUnwrapMethod.CYLINDRICAL -> {
                        val dx = p.x - cx
                        val dz = p.z - cz
                        val uCyl = (atan2(dz.toDouble(), dx.toDouble()).toFloat() / (2f * PI.toFloat()) + 0.5f)
                        uCyl to ny
                    }
                    UvUnwrapMethod.SPHERICAL -> {
                        val d = Vec3(p.x - cx, p.y - cy, p.z - cz)
                        val len = d.length().coerceAtLeast(1e-4f)
                        val uSph = (atan2(d.z.toDouble(), d.x.toDouble()).toFloat() / (2f * PI.toFloat()) + 0.5f)
                        val cosLat = (d.y / len).coerceIn(-1f, 1f)
                        val vSph = 1f - (acos(cosLat.toDouble()).toFloat() / PI.toFloat())
                        uSph to vSph
                    }
                }

                val uPacked = (uOrigin + uLocal.coerceIn(0f, 1f) * usableW).coerceIn(0f, 1f)
                val vPacked = (vOrigin + vLocal.coerceIn(0f, 1f) * usableH).coerceIn(0f, 1f)
                newUvs[vi] = Vec2(uPacked, vPacked)
            }
        }

        val updatedTriangles = mesh.triangles.map { tri ->
            TriangleFace(
                i0 = tri.i0,
                i1 = tri.i1,
                i2 = tri.i2,
                n0 = tri.n0,
                n1 = tri.n1,
                n2 = tri.n2,
                uv0 = tri.i0,
                uv1 = tri.i1,
                uv2 = tri.i2,
                materialIndex = tri.materialIndex
            )
        }

        var uvAreaSum = 0f
        for (tri in updatedTriangles) {
            val a = newUvs[tri.uv0]
            val b = newUvs[tri.uv1]
            val c = newUvs[tri.uv2]
            val crossArea = abs((b.u - a.u) * (c.v - a.v) - (c.u - a.u) * (b.v - a.v)) * 0.5f
            uvAreaSum += crossArea
        }
        val coveragePct = (uvAreaSum * 100f).coerceIn(0f, 100f)

        return mesh.copy(
            uvs = newUvs,
            triangles = updatedTriangles,
            uvMethod = method,
            uvCoveragePercent = coveragePct
        )
    }

    fun paintVertices(
        mesh: CompiledMesh,
        hitWeights: Map<Int, Float>,
        brushArgb: Int,
        isEraser: Boolean
    ): CompiledMesh {
        if (hitWeights.isEmpty() || mesh.vertices.isEmpty()) return mesh
        val colors = if (mesh.vertexColors.size == mesh.vertices.size) {
            mesh.vertexColors.toMutableList()
        } else {
            MutableList(mesh.vertices.size) { 0 }
        }

        val br = (brushArgb ushr 16) and 0xFF
        val bg = (brushArgb ushr 8) and 0xFF
        val bb = brushArgb and 0xFF

        val vertexMaterialRgb = lazy(LazyThreadSafetyMode.NONE) {
            IntArray(mesh.vertices.size).apply {
                for (group in mesh.groups) {
                    val matColor = mesh.materials.getOrNull(group.materialIndex)?.colorArgb ?: 0xFF22D3EE.toInt()
                    val vEnd = (group.startVertex + group.vertexCount).coerceAtMost(mesh.vertices.size)
                    for (vi in group.startVertex until vEnd) {
                        this[vi] = matColor
                    }
                }
            }
        }

        for ((vi, rawWeight) in hitWeights) {
            if (vi !in colors.indices) continue
            val w = rawWeight.coerceIn(0f, 1f)
            if (w <= 0.01f) continue

            if (isEraser) {
                if (w >= 0.35f) {
                    colors[vi] = 0
                }
            } else {
                val baseArgb = if (colors[vi] != 0) colors[vi] else vertexMaterialRgb.value[vi]
                val sr = (baseArgb ushr 16) and 0xFF
                val sg = (baseArgb ushr 8) and 0xFF
                val sb = baseArgb and 0xFF

                val nr = (sr + (br - sr) * w).roundToInt().coerceIn(0, 255)
                val ng = (sg + (bg - sg) * w).roundToInt().coerceIn(0, 255)
                val nb = (sb + (bb - sb) * w).roundToInt().coerceIn(0, 255)
                colors[vi] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }

        return mesh.copy(vertexColors = colors)
    }

    fun fillVertexColors(
        mesh: CompiledMesh,
        partIndex: Int?,
        brushArgb: Int?
    ): CompiledMesh {
        if (mesh.vertices.isEmpty()) return mesh
        if (brushArgb == null && partIndex == null) {
            return mesh.copy(vertexColors = emptyList())
        }
        val colors = if (mesh.vertexColors.size == mesh.vertices.size) {
            mesh.vertexColors.toMutableList()
        } else {
            MutableList(mesh.vertices.size) { 0 }
        }
        val fillVal = brushArgb ?: 0
        if (partIndex == null) {
            for (i in colors.indices) colors[i] = fillVal
        } else {
            val group = mesh.groups.getOrNull(partIndex) ?: return mesh
            val vEnd = (group.startVertex + group.vertexCount).coerceAtMost(colors.size)
            for (vi in group.startVertex until vEnd) {
                colors[vi] = fillVal
            }
        }
        return mesh.copy(vertexColors = colors)
    }
}
