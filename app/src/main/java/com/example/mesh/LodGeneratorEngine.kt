package com.example.mesh

import com.example.model.CompiledMesh
import com.example.model.LodGenerationConfig
import com.example.model.LodTier
import com.example.model.LodVariant
import com.example.model.MeshGroup
import com.example.model.TriangleFace
import com.example.model.Vec2
import com.example.model.Vec3
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object LodGeneratorEngine {

    fun generateLodChain(
        sourceMesh: CompiledMesh,
        config: LodGenerationConfig = LodGenerationConfig()
    ): List<LodVariant> {
        val baseTris = sourceMesh.triangleCount.coerceAtLeast(1)
        return LodTier.entries.map { tier ->
            val meshForTier = if (tier == LodTier.LOD0) {
                sourceMesh
            } else {
                decimateMesh(
                    sourceMesh = sourceMesh,
                    targetRatio = tier.targetRatio,
                    config = config
                )
            }
            val reductionPct = if (tier == LodTier.LOD0) {
                0
            } else {
                (((baseTris - meshForTier.triangleCount).toFloat() / baseTris.toFloat()) * 100f)
                    .roundToInt()
                    .coerceIn(0, 99)
            }
            val estKb = (meshForTier.vertexCount * 32f + meshForTier.triangleCount * 12f) / 1024f
            LodVariant(
                tier = tier,
                mesh = meshForTier,
                reductionPercent = reductionPct,
                estimatedMemoryKb = estKb
            )
        }
    }

    fun decimateMesh(
        sourceMesh: CompiledMesh,
        targetRatio: Float,
        config: LodGenerationConfig = LodGenerationConfig()
    ): CompiledMesh {
        val clampedRatio = targetRatio.coerceIn(0.08f, 1.0f)
        if (clampedRatio >= 0.99f || sourceMesh.triangles.isEmpty()) {
            return sourceMesh
        }

        val hasPaintedColors = sourceMesh.vertexColors.size == sourceMesh.vertices.size &&
            sourceMesh.vertexColors.any { it != 0 }

        val sourceGroups = if (sourceMesh.groups.isEmpty()) {
            listOf(
                MeshGroup(
                    name = "mesh",
                    materialIndex = 0,
                    startVertex = 0,
                    vertexCount = sourceMesh.vertices.size,
                    startTriangle = 0,
                    triangleCount = sourceMesh.triangles.size
                )
            )
        } else {
            sourceMesh.groups
        }

        val totalSourceTris = sourceMesh.triangleCount.coerceAtLeast(1)
        val groupRadii = sourceGroups.map { computeGroupRadius(sourceMesh, it) }

        // Determine tiny detail parts eligible for culling on aggressive low-LOD tiers
        val culledFlags = BooleanArray(sourceGroups.size)
        if (config.cullTinyDetailsOnLowLod && clampedRatio <= 0.25f && sourceGroups.size > 2) {
            var remainingGroups = sourceGroups.size
            val sortedIndices = sourceGroups.indices.sortedBy { sourceGroups[it].triangleCount }
            for (gIdx in sortedIndices) {
                if (remainingGroups <= 2) break
                val grp = sourceGroups[gIdx]
                val triShare = grp.triangleCount.toFloat() / totalSourceTris.toFloat()
                val radRatio = groupRadii[gIdx] / sourceMesh.boundingRadius.coerceAtLeast(1e-3f)
                if (triShare < 0.05f && radRatio < 0.20f) {
                    culledFlags[gIdx] = true
                    remainingGroups -= 1
                }
            }
        }

        val outVertices = ArrayList<Vec3>(sourceMesh.vertexCount)
        val outNormals = ArrayList<Vec3>(sourceMesh.vertexCount)
        val outUvs = ArrayList<Vec2>(sourceMesh.vertexCount)
        val outColors = if (hasPaintedColors) ArrayList<Int>(sourceMesh.vertexCount) else null
        val outTriangles = ArrayList<TriangleFace>(sourceMesh.triangleCount)
        val outGroups = ArrayList<MeshGroup>(sourceGroups.size)

        sourceGroups.forEachIndexed { gIdx, group ->
            if (culledFlags[gIdx]) return@forEachIndexed
            if (group.vertexCount <= 0 || group.triangleCount <= 0) return@forEachIndexed

            val decimated = decimateGroup(
                mesh = sourceMesh,
                group = group,
                targetRatio = clampedRatio,
                preserveHardEdges = config.preserveHardEdges,
                hasPaintedColors = hasPaintedColors
            )
            if (decimated.triangles.isEmpty() || decimated.vertices.isEmpty()) return@forEachIndexed

            val startVert = outVertices.size
            val startTri = outTriangles.size

            outVertices.addAll(decimated.vertices)
            outNormals.addAll(decimated.normals)
            outUvs.addAll(decimated.uvs)
            if (outColors != null) {
                outColors.addAll(decimated.vertexColors)
            }

            for (tri in decimated.triangles) {
                val a = startVert + tri.a
                val b = startVert + tri.b
                val c = startVert + tri.c
                outTriangles.add(
                    TriangleFace(
                        i0 = a,
                        i1 = b,
                        i2 = c,
                        n0 = a,
                        n1 = b,
                        n2 = c,
                        uv0 = a,
                        uv1 = b,
                        uv2 = c,
                        materialIndex = group.materialIndex
                    )
                )
            }

            outGroups.add(
                MeshGroup(
                    name = group.name,
                    materialIndex = group.materialIndex,
                    startVertex = startVert,
                    vertexCount = outVertices.size - startVert,
                    startTriangle = startTri,
                    triangleCount = outTriangles.size - startTri
                )
            )
        }

        if (outVertices.isEmpty() || outTriangles.isEmpty()) {
            return sourceMesh
        }

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        for (v in outVertices) {
            minX = min(minX, v.x); minY = min(minY, v.y); minZ = min(minZ, v.z)
            maxX = max(maxX, v.x); maxY = max(maxY, v.y); maxZ = max(maxZ, v.z)
        }

        val boundsMin = Vec3(minX, minY, minZ)
        val boundsMax = Vec3(maxX, maxY, maxZ)
        val center = Vec3(
            (minX + maxX) * 0.5f,
            (minY + maxY) * 0.5f,
            (minZ + maxZ) * 0.5f
        )
        var maxDistSq = 0.01f
        for (v in outVertices) {
            val d = v - center
            val dSq = d.dot(d)
            if (dSq > maxDistSq) maxDistSq = dSq
        }

        val finalColors = if (outColors != null && outColors.any { it != 0 }) outColors else emptyList()

        return sourceMesh.copy(
            vertices = outVertices,
            normals = outNormals,
            uvs = outUvs,
            triangles = outTriangles,
            groups = outGroups,
            boundsMin = boundsMin,
            boundsMax = boundsMax,
            center = center,
            boundingRadius = sqrt(maxDistSq),
            vertexColors = finalColors
        )
    }

    private data class LocalTri(val a: Int, val b: Int, val c: Int)

    private data class DecimatedGroupResult(
        val vertices: List<Vec3>,
        val normals: List<Vec3>,
        val uvs: List<Vec2>,
        val vertexColors: List<Int>,
        val triangles: List<LocalTri>
    )

    private fun computeGroupRadius(mesh: CompiledMesh, group: MeshGroup): Float {
        val vStart = group.startVertex.coerceIn(0, mesh.vertices.size)
        val vEnd = (group.startVertex + group.vertexCount).coerceIn(vStart, mesh.vertices.size)
        if (vStart >= vEnd) return 0f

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
        val dx = maxX - minX
        val dy = maxY - minY
        val dz = maxZ - minZ
        return sqrt(dx * dx + dy * dy + dz * dz) * 0.5f
    }

    private fun decimateGroup(
        mesh: CompiledMesh,
        group: MeshGroup,
        targetRatio: Float,
        preserveHardEdges: Boolean,
        hasPaintedColors: Boolean
    ): DecimatedGroupResult {
        val vStart = group.startVertex.coerceIn(0, mesh.vertices.size)
        val vEnd = (group.startVertex + group.vertexCount).coerceIn(vStart, mesh.vertices.size)
        val localCount = vEnd - vStart

        val tStart = group.startTriangle.coerceIn(0, mesh.triangles.size)
        val tEnd = (group.startTriangle + group.triangleCount).coerceIn(tStart, mesh.triangles.size)

        val rawTris = ArrayList<LocalTri>(tEnd - tStart)
        for (ti in tStart until tEnd) {
            val f = mesh.triangles[ti]
            val a = f.i0 - vStart
            val b = f.i1 - vStart
            val c = f.i2 - vStart
            if (a in 0 until localCount && b in 0 until localCount && c in 0 until localCount &&
                a != b && b != c && c != a
            ) {
                rawTris.add(LocalTri(a, b, c))
            }
        }

        if (rawTris.isEmpty() || localCount == 0) {
            return DecimatedGroupResult(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        }

        val verts = MutableList(localCount) { i -> mesh.vertices[vStart + i] }
        val norms = MutableList(localCount) { i -> mesh.normals.getOrElse(vStart + i) { Vec3(0f, 1f, 0f) } }
        val uvs = MutableList(localCount) { i -> mesh.uvs.getOrElse(vStart + i) { Vec2(0.5f, 0.5f) } }
        val colors = MutableList(localCount) { i ->
            if (hasPaintedColors) mesh.vertexColors.getOrElse(vStart + i) { 0 } else 0
        }

        val minTrisFloor = min(4, rawTris.size)
        val targetTris = (rawTris.size * targetRatio).roundToInt().coerceIn(minTrisFloor, rawTris.size)

        var working = DecimatedGroupResult(verts, norms, uvs, colors, rawTris)

        // Stage 1: Spatial grid clustering with binary search on grid resolution
        if (working.triangles.size > 48 && working.triangles.size > targetTris) {
            val useNormalOctants = preserveHardEdges && targetRatio >= 0.50f
            var lo = 2
            var hi = 48
            var best = clusterGroup(working, bins = 8, splitByNormalOctant = useNormalOctants)

            repeat(7) {
                if (lo > hi) return@repeat
                val mid = (lo + hi) ushr 1
                val candidate = clusterGroup(working, bins = mid, splitByNormalOctant = useNormalOctants)
                val cTris = candidate.triangles.size

                if (cTris >= minTrisFloor) {
                    val bestDiff = abs(best.triangles.size - targetTris)
                    val candDiff = abs(cTris - targetTris)
                    if (best.triangles.size < minTrisFloor ||
                        candDiff < bestDiff ||
                        (candDiff == bestDiff && cTris <= targetTris)
                    ) {
                        best = candidate
                    }
                }

                if (cTris > targetTris) {
                    hi = mid - 1
                } else if (cTris < targetTris) {
                    lo = mid + 1
                } else {
                    return@repeat
                }
            }

            if (best.triangles.size in minTrisFloor until working.triangles.size) {
                working = best
            }
        }

        // Stage 2: Weld duplicate positions & iteratively collapse shortest interior edges
        // until the group hits the target triangle budget (handles low-poly primitives cleanly).
        if (working.triangles.size > targetTris) {
            working = collapseShortestEdges(
                input = working,
                targetTris = targetTris,
                minTrisFloor = minTrisFloor
            )
        }

        return compactAndRecomputeNormals(
            input = working,
            smoothNormals = !preserveHardEdges || targetRatio < 0.50f
        )
    }

    private fun clusterGroup(
        input: DecimatedGroupResult,
        bins: Int,
        splitByNormalOctant: Boolean
    ): DecimatedGroupResult {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        for (v in input.vertices) {
            minX = min(minX, v.x); minY = min(minY, v.y); minZ = min(minZ, v.z)
            maxX = max(maxX, v.x); maxY = max(maxY, v.y); maxZ = max(maxZ, v.z)
        }

        val spanX = (maxX - minX).coerceAtLeast(1e-4f)
        val spanY = (maxY - minY).coerceAtLeast(1e-4f)
        val spanZ = (maxZ - minZ).coerceAtLeast(1e-4f)
        val b = bins.coerceIn(2, 64)

        val cellToCluster = HashMap<Long, Int>(input.vertices.size)
        val remap = IntArray(input.vertices.size)

        val sumPos = ArrayList<Vec3>()
        val sumNorm = ArrayList<Vec3>()
        val sumU = ArrayList<Float>()
        val sumV = ArrayList<Float>()
        val sumR = ArrayList<Int>()
        val sumG = ArrayList<Int>()
        val sumB = ArrayList<Int>()
        val colorCount = ArrayList<Int>()
        val counts = ArrayList<Int>()

        for (i in input.vertices.indices) {
            val p = input.vertices[i]
            val n = input.normals[i]
            val uv = input.uvs[i]

            val ix = floor(((p.x - minX) / spanX) * (b - 0.001f)).toInt().coerceIn(0, b - 1)
            val iy = floor(((p.y - minY) / spanY) * (b - 0.001f)).toInt().coerceIn(0, b - 1)
            val iz = floor(((p.z - minZ) / spanZ) * (b - 0.001f)).toInt().coerceIn(0, b - 1)
            val oct = if (splitByNormalOctant) {
                (if (n.x >= 0f) 1 else 0) or
                    (if (n.y >= 0f) 2 else 0) or
                    (if (n.z >= 0f) 4 else 0)
            } else {
                0
            }

            val key = (ix.toLong() shl 20) or (iy.toLong() shl 12) or (iz.toLong() shl 4) or oct.toLong()
            val cIdx = cellToCluster.getOrPut(key) {
                val id = sumPos.size
                sumPos.add(Vec3(0f, 0f, 0f))
                sumNorm.add(Vec3(0f, 0f, 0f))
                sumU.add(0f)
                sumV.add(0f)
                sumR.add(0)
                sumG.add(0)
                sumB.add(0)
                colorCount.add(0)
                counts.add(0)
                id
            }

            remap[i] = cIdx
            sumPos[cIdx] = sumPos[cIdx] + p
            sumNorm[cIdx] = sumNorm[cIdx] + n
            sumU[cIdx] += uv.u
            sumV[cIdx] += uv.v
            counts[cIdx] += 1

            val vc = input.vertexColors[i]
            if (vc != 0) {
                sumR[cIdx] += (vc ushr 16) and 0xFF
                sumG[cIdx] += (vc ushr 8) and 0xFF
                sumB[cIdx] += vc and 0xFF
                colorCount[cIdx] += 1
            }
        }

        val cCount = sumPos.size
        val outVerts = MutableList(cCount) { c ->
            val cnt = counts[c].coerceAtLeast(1).toFloat()
            sumPos[c] * (1f / cnt)
        }
        val outNorms = MutableList(cCount) { c -> sumNorm[c].normalized() }
        val outUvs = MutableList(cCount) { c ->
            val cnt = counts[c].coerceAtLeast(1).toFloat()
            Vec2(sumU[c] / cnt, sumV[c] / cnt)
        }
        val outCols = MutableList(cCount) { c ->
            val cc = colorCount[c]
            if (cc > 0) {
                (0xFF shl 24) or ((sumR[c] / cc) shl 16) or ((sumG[c] / cc) shl 8) or (sumB[c] / cc)
            } else {
                0
            }
        }

        val seenTris = HashSet<Long>(input.triangles.size)
        val outTris = ArrayList<LocalTri>(input.triangles.size)
        for (tri in input.triangles) {
            val a = remap[tri.a]
            val bIdx = remap[tri.b]
            val c = remap[tri.c]
            if (a != bIdx && bIdx != c && c != a) {
                // Deduplicate identical collapsed triangles (canonical sorted vertex key)
                val minV = min(a, min(bIdx, c))
                val maxV = max(a, max(bIdx, c))
                val midV = a + bIdx + c - minV - maxV
                val triKey = (minV.toLong() shl 40) or (midV.toLong() shl 20) or maxV.toLong()
                if (seenTris.add(triKey)) {
                    outTris.add(LocalTri(a, bIdx, c))
                }
            }
        }

        return DecimatedGroupResult(outVerts, outNorms, outUvs, outCols, outTris)
    }

    private fun collapseShortestEdges(
        input: DecimatedGroupResult,
        targetTris: Int,
        minTrisFloor: Int
    ): DecimatedGroupResult {
        // First weld co-located positions so seams & box corners can collapse across faces
        val verts = input.vertices.toMutableList()
        val norms = input.normals.toMutableList()
        val uvs = input.uvs.toMutableList()
        val colors = input.vertexColors.toMutableList()

        val posMap = HashMap<Long, Int>(verts.size)
        val weldRemap = IntArray(verts.size)
        for (i in verts.indices) {
            val p = verts[i]
            val qx = (p.x * 2000f).roundToInt().toLong()
            val qy = (p.y * 2000f).roundToInt().toLong()
            val qz = (p.z * 2000f).roundToInt().toLong()
            val key = (qx shl 40) xor (qy shl 20) xor qz
            val canonical = posMap.getOrPut(key) { i }
            weldRemap[i] = canonical
            if (canonical != i && colors[canonical] == 0 && colors[i] != 0) {
                colors[canonical] = colors[i]
            }
        }

        val activeTris = input.triangles.mapNotNull { t ->
            val a = weldRemap[t.a]
            val b = weldRemap[t.b]
            val c = weldRemap[t.c]
            if (a != b && b != c && c != a) LocalTri(a, b, c) else null
        }.toMutableList()

        if (activeTris.size <= minTrisFloor) {
            return DecimatedGroupResult(verts, norms, uvs, colors, activeTris)
        }

        val maxPasses = activeTris.size * 2
        var pass = 0
        while (activeTris.size > targetTris && activeTris.size > minTrisFloor && pass < maxPasses) {
            pass += 1
            var bestU = -1
            var bestV = -1
            var bestCost = Float.POSITIVE_INFINITY

            for (t in activeTris) {
                val e0 = edgeCost(verts[t.a], verts[t.b], norms[t.a], norms[t.b])
                if (e0 < bestCost) {
                    bestCost = e0; bestU = t.a; bestV = t.b
                }
                val e1 = edgeCost(verts[t.b], verts[t.c], norms[t.b], norms[t.c])
                if (e1 < bestCost) {
                    bestCost = e1; bestU = t.b; bestV = t.c
                }
                val e2 = edgeCost(verts[t.c], verts[t.a], norms[t.c], norms[t.a])
                if (e2 < bestCost) {
                    bestCost = e2; bestU = t.c; bestV = t.a
                }
            }

            if (bestU < 0 || bestV < 0 || bestU == bestV) break

            // Merge bestV -> bestU
            verts[bestU] = (verts[bestU] + verts[bestV]) * 0.5f
            norms[bestU] = (norms[bestU] + norms[bestV]).normalized()
            uvs[bestU] = Vec2(
                (uvs[bestU].u + uvs[bestV].u) * 0.5f,
                (uvs[bestU].v + uvs[bestV].v) * 0.5f
            )
            colors[bestU] = blendColors(colors[bestU], colors[bestV])

            var writeIdx = 0
            for (readIdx in 0 until activeTris.size) {
                val t = activeTris[readIdx]
                val a = if (t.a == bestV) bestU else t.a
                val b = if (t.b == bestV) bestU else t.b
                val c = if (t.c == bestV) bestU else t.c
                if (a != b && b != c && c != a) {
                    activeTris[writeIdx++] = LocalTri(a, b, c)
                }
            }
            while (activeTris.size > writeIdx) {
                activeTris.removeAt(activeTris.lastIndex)
            }
        }

        return DecimatedGroupResult(verts, norms, uvs, colors, activeTris)
    }

    private fun edgeCost(pA: Vec3, pB: Vec3, nA: Vec3, nB: Vec3): Float {
        val d = pA - pB
        val len = d.length()
        val curvaturePenalty = 1f + (1f - nA.dot(nB)).coerceIn(0f, 1.5f) * 0.35f
        return len * curvaturePenalty
    }

    private fun blendColors(c1: Int, c2: Int): Int {
        if (c1 == 0) return c2
        if (c2 == 0) return c1
        val r = (((c1 ushr 16) and 0xFF) + ((c2 ushr 16) and 0xFF)) / 2
        val g = (((c1 ushr 8) and 0xFF) + ((c2 ushr 8) and 0xFF)) / 2
        val b = ((c1 and 0xFF) + (c2 and 0xFF)) / 2
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun compactAndRecomputeNormals(
        input: DecimatedGroupResult,
        smoothNormals: Boolean
    ): DecimatedGroupResult {
        val used = IntArray(input.vertices.size) { -1 }
        val newVerts = ArrayList<Vec3>()
        val newNorms = ArrayList<Vec3>()
        val newUvs = ArrayList<Vec2>()
        val newCols = ArrayList<Int>()
        val newTris = ArrayList<LocalTri>(input.triangles.size)

        fun mapVert(oldIdx: Int): Int {
            val existing = used[oldIdx]
            if (existing >= 0) return existing
            val id = newVerts.size
            used[oldIdx] = id
            newVerts.add(input.vertices[oldIdx])
            newNorms.add(input.normals[oldIdx])
            newUvs.add(input.uvs[oldIdx])
            newCols.add(input.vertexColors[oldIdx])
            return id
        }

        for (tri in input.triangles) {
            val a = mapVert(tri.a)
            val b = mapVert(tri.b)
            val c = mapVert(tri.c)
            if (a != b && b != c && c != a) {
                newTris.add(LocalTri(a, b, c))
            }
        }

        if (smoothNormals && newVerts.isNotEmpty() && newTris.isNotEmpty()) {
            val accum = MutableList(newVerts.size) { Vec3(0f, 0f, 0f) }
            for (t in newTris) {
                val v0 = newVerts[t.a]
                val v1 = newVerts[t.b]
                val v2 = newVerts[t.c]
                val faceCross = (v1 - v0).cross(v2 - v0)
                accum[t.a] = accum[t.a] + faceCross
                accum[t.b] = accum[t.b] + faceCross
                accum[t.c] = accum[t.c] + faceCross
            }
            for (i in newNorms.indices) {
                val n = accum[i]
                if (n.length() > 1e-6f) {
                    newNorms[i] = n.normalized()
                }
            }
        }

        return DecimatedGroupResult(newVerts, newNorms, newUvs, newCols, newTris)
    }
}
