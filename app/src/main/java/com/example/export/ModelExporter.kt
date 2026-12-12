package com.example.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.mesh.LodGeneratorEngine
import com.example.model.CompiledMesh
import com.example.model.ExportFormat
import com.example.model.LodGenerationConfig
import com.example.model.LodVariant
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ExportResult(
    val fileName: String,
    val format: ExportFormat,
    val displayLocation: String,
    val byteSize: Int,
    val shareUri: Uri
)

object ModelExporter {

    fun buildSlug(title: String): String {
        return title.trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifEmpty { "polyforge_model" }
            .take(36)
    }

    fun buildFileName(title: String, format: ExportFormat): String {
        val slug = buildSlug(title)
        return when (format) {
            ExportFormat.ALL_BUNDLE -> "${slug}_all_formats.zip"
            ExportFormat.LOD_BUNDLE -> "${slug}_mobile_lods.zip"
            else -> "${slug}.${format.extension}"
        }
    }

    fun exportBytes(mesh: CompiledMesh, format: ExportFormat): ByteArray {
        val slug = buildSlug(mesh.title)
        return when (format) {
            ExportFormat.OBJ -> buildObj(mesh, "${slug}.mtl").toByteArray(Charsets.UTF_8)
            ExportFormat.FBX -> buildFbxAscii(mesh).toByteArray(Charsets.UTF_8)
            ExportFormat.GLTF -> buildGltfEmbedded(mesh).toByteArray(Charsets.UTF_8)
            ExportFormat.GLB -> buildGlbBinary(mesh)
            ExportFormat.STL -> buildStlAscii(mesh).toByteArray(Charsets.UTF_8)
            ExportFormat.ALL_BUNDLE -> buildAllFormatsZip(mesh, slug)
            ExportFormat.LOD_BUNDLE -> buildLodPackZip(LodGeneratorEngine.generateLodChain(mesh), mesh.title, slug)
        }
    }

    fun saveToDownloads(
        context: Context,
        mesh: CompiledMesh,
        format: ExportFormat
    ): ExportResult {
        val slug = buildSlug(mesh.title)
        val fileName = buildFileName(mesh.title, format)
        val bytes = exportBytes(mesh, format)

        val cacheDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val cacheFile = File(cacheDir, fileName)
        cacheFile.writeBytes(bytes)
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            cacheFile
        )

        writeBytesToDownloads(context, fileName, format.mimeType, bytes)

        // When exporting OBJ, also write the companion .mtl material support file!
        if (format == ExportFormat.OBJ) {
            val mtlName = "${slug}.mtl"
            val mtlBytes = buildMtl(mesh).toByteArray(Charsets.UTF_8)
            File(cacheDir, mtlName).writeBytes(mtlBytes)
            writeBytesToDownloads(context, mtlName, "text/plain", mtlBytes)
        }

        val location = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (format == ExportFormat.OBJ) {
                "Downloads/PolyForge3D/$fileName (+ ${slug}.mtl)"
            } else {
                "Downloads/PolyForge3D/$fileName"
            }
        } else {
            File(
                File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "PolyForge3D"),
                fileName
            ).absolutePath
        }

        return ExportResult(
            fileName = fileName,
            format = format,
            displayLocation = location,
            byteSize = bytes.size,
            shareUri = shareUri
        )
    }

    fun saveLodChainToDownloads(
        context: Context,
        variants: List<LodVariant>,
        modelTitle: String
    ): ExportResult {
        val slug = buildSlug(modelTitle)
        val fileName = "${slug}_mobile_lods.zip"
        val bytes = buildLodPackZip(variants, modelTitle, slug)

        val cacheDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val cacheFile = File(cacheDir, fileName)
        cacheFile.writeBytes(bytes)
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            cacheFile
        )

        writeBytesToDownloads(context, fileName, ExportFormat.LOD_BUNDLE.mimeType, bytes)

        val location = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "Downloads/PolyForge3D/$fileName"
        } else {
            File(
                File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "PolyForge3D"),
                fileName
            ).absolutePath
        }

        return ExportResult(
            fileName = fileName,
            format = ExportFormat.LOD_BUNDLE,
            displayLocation = location,
            byteSize = bytes.size,
            shareUri = shareUri
        )
    }

    private fun writeBytesToDownloads(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PolyForge3D")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create download entry for $fileName")
            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
            } ?: throw IllegalStateException("Could not open download output stream for $fileName")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val outDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "PolyForge3D").apply { mkdirs() }
            val outFile = File(outDir, fileName)
            outFile.writeBytes(bytes)
        }
    }

    fun writeToUri(context: Context, uri: Uri, mesh: CompiledMesh, format: ExportFormat): Int {
        val bytes = exportBytes(mesh, format)
        context.contentResolver.openOutputStream(uri)?.use { out: OutputStream ->
            out.write(bytes)
        } ?: throw IllegalStateException("Unable to open selected output file")
        return bytes.size
    }

    fun writeLodPackToUri(
        context: Context,
        uri: Uri,
        variants: List<LodVariant>,
        modelTitle: String
    ): Int {
        val slug = buildSlug(modelTitle)
        val bytes = buildLodPackZip(variants, modelTitle, slug)
        context.contentResolver.openOutputStream(uri)?.use { out: OutputStream ->
            out.write(bytes)
        } ?: throw IllegalStateException("Unable to open selected output file")
        return bytes.size
    }

    fun createShareIntent(context: Context, result: ExportResult): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = result.format.mimeType
            putExtra(Intent.EXTRA_STREAM, result.shareUri)
            putExtra(Intent.EXTRA_SUBJECT, "PolyForge 3D Model: ${result.fileName}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun buildMtl(mesh: CompiledMesh): String {
        val sb = StringBuilder(4096)
        sb.appendLine("# Material Template Library generated by PolyForge 3D")
        sb.appendLine("# Compatible with Blender, Unity, Unreal Engine, and FreeBuff AI")
        sb.appendLine()
        for (mat in mesh.materials) {
            sb.appendLine("newmtl ${mat.name}")
            sb.appendLine(String.format(Locale.US, "Ka %.4f %.4f %.4f", mat.r * 0.25f, mat.g * 0.25f, mat.b * 0.25f))
            sb.appendLine(String.format(Locale.US, "Kd %.4f %.4f %.4f", mat.r, mat.g, mat.b))
            val spec = 0.2f + 0.6f * mat.metallic
            sb.appendLine(String.format(Locale.US, "Ks %.4f %.4f %.4f", spec, spec, spec))
            if (mat.emissive) {
                sb.appendLine(String.format(Locale.US, "Ke %.4f %.4f %.4f", mat.r, mat.g, mat.b))
            } else {
                sb.appendLine("Ke 0.0000 0.0000 0.0000")
            }
            val shininess = ((1f - mat.roughness) * 96f + 8f).coerceIn(4f, 128f)
            sb.appendLine(String.format(Locale.US, "Ns %.2f", shininess))
            sb.appendLine("d 1.0000")
            sb.appendLine("illum 2")
            sb.appendLine()
        }
        return sb.toString()
    }

    fun buildObj(mesh: CompiledMesh, mtlFileName: String? = null): String {
        val sb = StringBuilder(32_768)
        sb.appendLine("# Generated by PolyForge 3D (FreeBuff AI & Engine-Ready)")
        sb.appendLine("# Title: ${mesh.title}")
        sb.appendLine("# Vertices: ${mesh.vertexCount}, Triangles: ${mesh.triangleCount}")
        if (mtlFileName != null) {
            sb.appendLine("mtllib $mtlFileName")
        }
        sb.appendLine()

        val hasVertexColors = mesh.vertexColors.size == mesh.vertices.size && mesh.vertexColors.any { it != 0 }
        val fallbackVertColors = if (hasVertexColors) {
            IntArray(mesh.vertices.size).apply {
                for (group in mesh.groups) {
                    val matArgb = mesh.materials.getOrNull(group.materialIndex)?.colorArgb ?: 0xFF22D3EE.toInt()
                    val vEnd = (group.startVertex + group.vertexCount).coerceAtMost(mesh.vertices.size)
                    for (vi in group.startVertex until vEnd) {
                        this[vi] = matArgb
                    }
                }
            }
        } else {
            null
        }

        mesh.vertices.forEachIndexed { vi, v ->
            if (hasVertexColors && fallbackVertColors != null) {
                val c = mesh.vertexColors[vi].let { if (it != 0) it else fallbackVertColors[vi] }
                val r = ((c ushr 16) and 0xFF) / 255f
                val g = ((c ushr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                sb.appendLine(String.format(Locale.US, "v %.5f %.5f %.5f %.4f %.4f %.4f", v.x, v.y, v.z, r, g, b))
            } else {
                sb.appendLine(String.format(Locale.US, "v %.5f %.5f %.5f", v.x, v.y, v.z))
            }
        }
        sb.appendLine()
        for (uv in mesh.uvs) {
            sb.appendLine(String.format(Locale.US, "vt %.5f %.5f", uv.u, uv.v))
        }
        sb.appendLine()
        for (n in mesh.normals) {
            sb.appendLine(String.format(Locale.US, "vn %.5f %.5f %.5f", n.x, n.y, n.z))
        }
        sb.appendLine()

        for (group in mesh.groups) {
            val mat = mesh.materials.getOrNull(group.materialIndex)
            sb.appendLine("o ${group.name}")
            sb.appendLine("g ${group.name}")
            if (mat != null) {
                sb.appendLine("usemtl ${mat.name}")
            }
            val end = group.startTriangle + group.triangleCount
            for (ti in group.startTriangle until end) {
                val t = mesh.triangles[ti]
                val v0 = t.i0 + 1; val v1 = t.i1 + 1; val v2 = t.i2 + 1
                val vt0 = t.uv0 + 1; val vt1 = t.uv1 + 1; val vt2 = t.uv2 + 1
                val vn0 = t.n0 + 1; val vn1 = t.n1 + 1; val vn2 = t.n2 + 1
                sb.appendLine("f $v0/$vt0/$vn0 $v1/$vt1/$vn1 $v2/$vt2/$vn2")
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    private fun buildGltfCore(mesh: CompiledMesh, embedDataUri: Boolean): Pair<JSONObject, ByteArray> {
        val byteStream = ByteArrayOutputStream()
        val bufferViews = JSONArray()
        val accessors = JSONArray()
        val materialsArr = JSONArray()
        val meshesArr = JSONArray()
        val nodesArr = JSONArray()
        val sceneNodes = JSONArray()

        val imagesArr = JSONArray()
        val samplersArr = JSONArray()
        val texturesArr = JSONArray()
        val textureIndexById = mutableMapOf<String, Int>()

        fun align4() {
            while (byteStream.size() % 4 != 0) byteStream.write(0)
        }

        val hasAnyCustomTexture = mesh.materials.any { it.customTexture?.pngBytes?.isNotEmpty() == true }
        if (hasAnyCustomTexture) {
            samplersArr.put(JSONObject().apply {
                put("magFilter", 9729)
                put("minFilter", 9987)
                put("wrapS", 10497)
                put("wrapT", 10497)
            })
        }

        for (mat in mesh.materials) {
            val customTex = mat.customTexture
            val png = customTex?.pngBytes
            val texIndex = if (customTex != null && png != null && png.isNotEmpty()) {
                textureIndexById.getOrPut(customTex.id) {
                    align4()
                    val imgOffset = byteStream.size()
                    byteStream.write(png)
                    val imgViewIdx = bufferViews.length()
                    bufferViews.put(JSONObject().apply {
                        put("buffer", 0)
                        put("byteOffset", imgOffset)
                        put("byteLength", png.size)
                    })
                    val imgIdx = imagesArr.length()
                    imagesArr.put(JSONObject().apply {
                        put("name", customTex.prompt.take(32))
                        put("mimeType", "image/png")
                        put("bufferView", imgViewIdx)
                    })
                    val tIdx = texturesArr.length()
                    texturesArr.put(JSONObject().apply {
                        put("sampler", 0)
                        put("source", imgIdx)
                    })
                    tIdx
                }
            } else {
                null
            }

            val pbr = JSONObject().apply {
                if (texIndex != null) {
                    put("baseColorFactor", JSONArray(listOf(1.0, 1.0, 1.0, 1.0)))
                    put("baseColorTexture", JSONObject().apply {
                        put("index", texIndex)
                    })
                } else {
                    put("baseColorFactor", JSONArray(listOf(mat.r.toDouble(), mat.g.toDouble(), mat.b.toDouble(), 1.0)))
                }
                put("metallicFactor", mat.metallic.toDouble())
                put("roughnessFactor", mat.roughness.toDouble())
            }
            val matObj = JSONObject().apply {
                put("name", mat.name)
                put("pbrMetallicRoughness", pbr)
                if (mat.emissive) {
                    put("emissiveFactor", JSONArray(listOf(mat.r.toDouble(), mat.g.toDouble(), mat.b.toDouble())))
                }
            }
            materialsArr.put(matObj)
        }

        for ((gIdx, group) in mesh.groups.withIndex()) {
            val localVertCount = group.vertexCount
            val localTriCount = group.triangleCount
            if (localVertCount == 0 || localTriCount == 0) continue

            align4()
            val posOffset = byteStream.size()
            val posBuf = ByteBuffer.allocate(localVertCount * 12).order(ByteOrder.LITTLE_ENDIAN)
            var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
            for (vi in group.startVertex until group.startVertex + localVertCount) {
                val v = mesh.vertices[vi]
                posBuf.putFloat(v.x); posBuf.putFloat(v.y); posBuf.putFloat(v.z)
                if (v.x < minX) minX = v.x; if (v.y < minY) minY = v.y; if (v.z < minZ) minZ = v.z
                if (v.x > maxX) maxX = v.x; if (v.y > maxY) maxY = v.y; if (v.z > maxZ) maxZ = v.z
            }
            byteStream.write(posBuf.array())
            val posViewIdx = bufferViews.length()
            bufferViews.put(JSONObject().apply {
                put("buffer", 0)
                put("byteOffset", posOffset)
                put("byteLength", localVertCount * 12)
                put("target", 34962)
            })
            val posAccIdx = accessors.length()
            accessors.put(JSONObject().apply {
                put("bufferView", posViewIdx)
                put("componentType", 5126)
                put("count", localVertCount)
                put("type", "VEC3")
                put("min", JSONArray(listOf(minX.toDouble(), minY.toDouble(), minZ.toDouble())))
                put("max", JSONArray(listOf(maxX.toDouble(), maxY.toDouble(), maxZ.toDouble())))
            })

            align4()
            val normOffset = byteStream.size()
            val normBuf = ByteBuffer.allocate(localVertCount * 12).order(ByteOrder.LITTLE_ENDIAN)
            for (vi in group.startVertex until group.startVertex + localVertCount) {
                val n = mesh.normals[vi]
                normBuf.putFloat(n.x); normBuf.putFloat(n.y); normBuf.putFloat(n.z)
            }
            byteStream.write(normBuf.array())
            val normViewIdx = bufferViews.length()
            bufferViews.put(JSONObject().apply {
                put("buffer", 0)
                put("byteOffset", normOffset)
                put("byteLength", localVertCount * 12)
                put("target", 34962)
            })
            val normAccIdx = accessors.length()
            accessors.put(JSONObject().apply {
                put("bufferView", normViewIdx)
                put("componentType", 5126)
                put("count", localVertCount)
                put("type", "VEC3")
            })

            align4()
            val uvOffset = byteStream.size()
            val uvBuf = ByteBuffer.allocate(localVertCount * 8).order(ByteOrder.LITTLE_ENDIAN)
            val uvTileScale = mesh.materials.getOrNull(group.materialIndex)?.customTexture?.tileScale ?: 1.0f
            for (vi in group.startVertex until group.startVertex + localVertCount) {
                val uv = mesh.uvs[vi]
                uvBuf.putFloat(uv.u * uvTileScale); uvBuf.putFloat(uv.v * uvTileScale)
            }
            byteStream.write(uvBuf.array())
            val uvViewIdx = bufferViews.length()
            bufferViews.put(JSONObject().apply {
                put("buffer", 0)
                put("byteOffset", uvOffset)
                put("byteLength", localVertCount * 8)
                put("target", 34962)
            })
            val uvAccIdx = accessors.length()
            accessors.put(JSONObject().apply {
                put("bufferView", uvViewIdx)
                put("componentType", 5126)
                put("count", localVertCount)
                put("type", "VEC2")
            })

            val hasPaintedColors = mesh.vertexColors.size == mesh.vertices.size && mesh.vertexColors.any { it != 0 }
            val colorAccIdx = if (hasPaintedColors) {
                align4()
                val colOffset = byteStream.size()
                val colBuf = ByteBuffer.allocate(localVertCount * 16).order(ByteOrder.LITTLE_ENDIAN)
                val mat = mesh.materials.getOrNull(group.materialIndex)
                val matArgb = mat?.colorArgb ?: 0xFF22D3EE.toInt()
                for (vi in group.startVertex until group.startVertex + localVertCount) {
                    val c = mesh.vertexColors[vi].let { if (it != 0) it else matArgb }
                    colBuf.putFloat(((c ushr 16) and 0xFF) / 255f)
                    colBuf.putFloat(((c ushr 8) and 0xFF) / 255f)
                    colBuf.putFloat((c and 0xFF) / 255f)
                    colBuf.putFloat(1.0f)
                }
                byteStream.write(colBuf.array())
                val colViewIdx = bufferViews.length()
                bufferViews.put(JSONObject().apply {
                    put("buffer", 0)
                    put("byteOffset", colOffset)
                    put("byteLength", localVertCount * 16)
                    put("target", 34962)
                })
                val idx = accessors.length()
                accessors.put(JSONObject().apply {
                    put("bufferView", colViewIdx)
                    put("componentType", 5126)
                    put("count", localVertCount)
                    put("type", "VEC4")
                })
                idx
            } else {
                null
            }

            align4()
            val idxOffset = byteStream.size()
            val idxBuf = ByteBuffer.allocate(localTriCount * 12).order(ByteOrder.LITTLE_ENDIAN)
            for (ti in group.startTriangle until group.startTriangle + localTriCount) {
                val t = mesh.triangles[ti]
                idxBuf.putInt(t.i0 - group.startVertex)
                idxBuf.putInt(t.i1 - group.startVertex)
                idxBuf.putInt(t.i2 - group.startVertex)
            }
            byteStream.write(idxBuf.array())
            val idxViewIdx = bufferViews.length()
            bufferViews.put(JSONObject().apply {
                put("buffer", 0)
                put("byteOffset", idxOffset)
                put("byteLength", localTriCount * 12)
                put("target", 34963)
            })
            val idxAccIdx = accessors.length()
            accessors.put(JSONObject().apply {
                put("bufferView", idxViewIdx)
                put("componentType", 5125)
                put("count", localTriCount * 3)
                put("type", "SCALAR")
            })

            val prim = JSONObject().apply {
                put("attributes", JSONObject().apply {
                    put("POSITION", posAccIdx)
                    put("NORMAL", normAccIdx)
                    put("TEXCOORD_0", uvAccIdx)
                    if (colorAccIdx != null) {
                        put("COLOR_0", colorAccIdx)
                    }
                })
                put("indices", idxAccIdx)
                put("material", group.materialIndex)
            }

            val meshIdx = meshesArr.length()
            meshesArr.put(JSONObject().apply {
                put("name", group.name)
                put("primitives", JSONArray().put(prim))
            })

            val nodeIdx = nodesArr.length()
            nodesArr.put(JSONObject().apply {
                put("name", "${group.name}_node_$gIdx")
                put("mesh", meshIdx)
            })
            sceneNodes.put(nodeIdx)
        }

        align4()
        val rawBytes = byteStream.toByteArray()
        val bufferObj = JSONObject().apply {
            put("byteLength", rawBytes.size)
            if (embedDataUri) {
                val base64 = Base64.encodeToString(rawBytes, Base64.NO_WRAP)
                put("uri", "data:application/octet-stream;base64,$base64")
            }
        }

        val root = JSONObject().apply {
            put("asset", JSONObject().apply {
                put("version", "2.0")
                put("generator", "PolyForge 3D (FreeBuff AI Compatible)")
            })
            put("scene", 0)
            put("scenes", JSONArray().put(JSONObject().apply {
                put("name", mesh.title)
                put("nodes", sceneNodes)
            }))
            put("nodes", nodesArr)
            put("meshes", meshesArr)
            put("materials", materialsArr)
            if (texturesArr.length() > 0) {
                put("textures", texturesArr)
                put("images", imagesArr)
                put("samplers", samplersArr)
            }
            put("buffers", JSONArray().put(bufferObj))
            put("bufferViews", bufferViews)
            put("accessors", accessors)
        }

        return root to rawBytes
    }

    fun buildGltfEmbedded(mesh: CompiledMesh): String {
        val (root, _) = buildGltfCore(mesh, embedDataUri = true)
        return root.toString(2)
    }

    fun buildGlbBinary(mesh: CompiledMesh): ByteArray {
        val (root, binBytes) = buildGltfCore(mesh, embedDataUri = false)
        val jsonRaw = root.toString().toByteArray(Charsets.UTF_8)
        val jsonPad = (4 - (jsonRaw.size % 4)) % 4
        val jsonChunkLen = jsonRaw.size + jsonPad
        val binPad = (4 - (binBytes.size % 4)) % 4
        val binChunkLen = binBytes.size + binPad

        val totalLen = 12 + 8 + jsonChunkLen + 8 + binChunkLen
        val buf = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)
        // GLB Header
        buf.putInt(0x46546C67) // 'glTF'
        buf.putInt(2)
        buf.putInt(totalLen)
        // JSON Chunk
        buf.putInt(jsonChunkLen)
        buf.putInt(0x4E4F534A) // 'JSON'
        buf.put(jsonRaw)
        repeat(jsonPad) { buf.put(0x20.toByte()) }
        // BIN Chunk
        buf.putInt(binChunkLen)
        buf.putInt(0x004E4942) // 'BIN\0'
        buf.put(binBytes)
        repeat(binPad) { buf.put(0x00.toByte()) }

        return buf.array()
    }

    fun buildStlAscii(mesh: CompiledMesh): String {
        val slug = buildSlug(mesh.title)
        val sb = StringBuilder(32_768)
        sb.appendLine("solid $slug")
        for (tri in mesh.triangles) {
            val v0 = mesh.vertices[tri.i0]
            val v1 = mesh.vertices[tri.i1]
            val v2 = mesh.vertices[tri.i2]
            val n = (v1 - v0).cross(v2 - v0).normalized()
            sb.appendLine(String.format(Locale.US, "  facet normal %.6f %.6f %.6f", n.x, n.y, n.z))
            sb.appendLine("    outer loop")
            sb.appendLine(String.format(Locale.US, "      vertex %.6f %.6f %.6f", v0.x, v0.y, v0.z))
            sb.appendLine(String.format(Locale.US, "      vertex %.6f %.6f %.6f", v1.x, v1.y, v1.z))
            sb.appendLine(String.format(Locale.US, "      vertex %.6f %.6f %.6f", v2.x, v2.y, v2.z))
            sb.appendLine("    endloop")
            sb.appendLine("  endfacet")
        }
        sb.appendLine("endsolid $slug")
        return sb.toString()
    }

    fun buildFreeBuffManifest(mesh: CompiledMesh, slug: String): String {
        val root = JSONObject().apply {
            put("schema", "freebuff-3d-asset/v1")
            put("generator", "PolyForge 3D")
            put("title", mesh.title)
            put("description", mesh.description)
            put("stats", JSONObject().apply {
                put("vertices", mesh.vertexCount)
                put("triangles", mesh.triangleCount)
                put("parts", mesh.partCount)
                put("boundingRadius", mesh.boundingRadius.toDouble())
            })
            put("files", JSONObject().apply {
                put("obj", "${slug}.obj")
                put("mtl", "${slug}.mtl")
                put("fbx", "${slug}.fbx")
                put("gltf", "${slug}.gltf")
                put("glb", "${slug}.glb")
                put("stl", "${slug}.stl")
            })
            put("materials", JSONArray().apply {
                mesh.materials.forEach { mat ->
                    put(JSONObject().apply {
                        put("name", mat.name)
                        put("rgba", JSONArray(listOf(mat.r.toDouble(), mat.g.toDouble(), mat.b.toDouble(), 1.0)))
                        put("metallic", mat.metallic.toDouble())
                        put("roughness", mat.roughness.toDouble())
                        put("emissive", mat.emissive)
                        put("shaderStyle", mat.shaderStyle.name)
                        put("texturePattern", mat.texturePattern.name)
                    })
                }
            })
        }
        return root.toString(2)
    }

    private fun buildAllFormatsZip(mesh: CompiledMesh, slug: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun addEntry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            addEntry("${slug}.obj", buildObj(mesh, "${slug}.mtl").toByteArray(Charsets.UTF_8))
            addEntry("${slug}.mtl", buildMtl(mesh).toByteArray(Charsets.UTF_8))
            addEntry("${slug}.fbx", buildFbxAscii(mesh).toByteArray(Charsets.UTF_8))
            addEntry("${slug}.gltf", buildGltfEmbedded(mesh).toByteArray(Charsets.UTF_8))
            addEntry("${slug}.glb", buildGlbBinary(mesh))
            addEntry("${slug}.stl", buildStlAscii(mesh).toByteArray(Charsets.UTF_8))
            addEntry("freebuff_manifest.json", buildFreeBuffManifest(mesh, slug).toByteArray(Charsets.UTF_8))
        }
        return out.toByteArray()
    }

    fun buildLodManifest(
        variants: List<LodVariant>,
        modelTitle: String,
        slug: String
    ): String {
        val root = JSONObject().apply {
            put("schema", "polyforge-mobile-lod/v1")
            put("title", modelTitle)
            put("lodCount", variants.size)
            put("lods", JSONArray().apply {
                variants.forEach { variant ->
                    val code = variant.tier.code
                    put(JSONObject().apply {
                        put("tier", code)
                        put("label", variant.tier.label)
                        put("glb", "${slug}_${code}.glb")
                        put("obj", "${slug}_${code}.obj")
                        put("screenRelativeTransitionHeight", variant.tier.screenTransitionHeight.toDouble())
                        put("distanceHint", variant.tier.mobileDistanceHint)
                        put("triangles", variant.mesh.triangleCount)
                        put("vertices", variant.mesh.vertexCount)
                        put("reductionPercent", variant.reductionPercent)
                        put("estimatedKb", variant.estimatedMemoryKb.toDouble())
                    })
                }
            })
        }
        return root.toString(2)
    }

    fun buildLodPackZip(
        variants: List<LodVariant>,
        modelTitle: String,
        slug: String
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val firstMesh = variants.firstOrNull()?.mesh
        ZipOutputStream(out).use { zip ->
            fun addEntry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            if (firstMesh != null) {
                addEntry("${slug}.mtl", buildMtl(firstMesh).toByteArray(Charsets.UTF_8))
            }
            for (variant in variants) {
                val code = variant.tier.code
                addEntry("${slug}_${code}.obj", buildObj(variant.mesh, "${slug}.mtl").toByteArray(Charsets.UTF_8))
                addEntry("${slug}_${code}.glb", buildGlbBinary(variant.mesh))
            }
            addEntry("lod_manifest.json", buildLodManifest(variants, modelTitle, slug).toByteArray(Charsets.UTF_8))
        }
        return out.toByteArray()
    }

    fun buildFbxAscii(mesh: CompiledMesh): String {
        val sb = StringBuilder(48_000)
        sb.appendLine("; FBX 7.4.0 project file")
        sb.appendLine("; Generated by PolyForge 3D (FreeBuff AI & Engine-Ready)")
        sb.appendLine("FBXHeaderExtension:  {")
        sb.appendLine("    FBXHeaderVersion: 1003")
        sb.appendLine("    FBXVersion: 7400")
        sb.appendLine("    Creator: \"PolyForge 3D Studio\"")
        sb.appendLine("}")
        sb.appendLine("GlobalSettings:  {")
        sb.appendLine("    Version: 1000")
        sb.appendLine("    Properties70:  {")
        sb.appendLine("        P: \"UpAxis\", \"int\", \"Integer\", \"\",1")
        sb.appendLine("        P: \"FrontAxis\", \"int\", \"Integer\", \"\",2")
        sb.appendLine("        P: \"CoordAxis\", \"int\", \"Integer\", \"\",0")
        sb.appendLine("        P: \"UnitScaleFactor\", \"double\", \"Number\", \"\",100")
        sb.appendLine("    }")
        sb.appendLine("}")
        sb.appendLine("Definitions:  {")
        sb.appendLine("    Version: 100")
        sb.appendLine("    ObjectType: \"Geometry\" { Count: ${mesh.groups.size} }")
        sb.appendLine("    ObjectType: \"Model\" { Count: ${mesh.groups.size} }")
        sb.appendLine("    ObjectType: \"Material\" { Count: ${mesh.materials.size} }")
        sb.appendLine("}")
        sb.appendLine("Objects:  {")

        val connections = StringBuilder()

        mesh.groups.forEachIndexed { idx, group ->
            val geomId = 10_000L + idx * 10L
            val modelId = 20_000L + idx * 10L
            val matId = 30_000L + group.materialIndex * 10L
            val mat = mesh.materials[group.materialIndex]

            sb.appendLine("    Geometry: $geomId, \"Geometry::${group.name}\", \"Mesh\" {")
            sb.append("        Vertices: *${group.vertexCount * 3} { a: ")
            val vEnd = group.startVertex + group.vertexCount
            for (vi in group.startVertex until vEnd) {
                val v = mesh.vertices[vi]
                sb.append(String.format(Locale.US, "%.4f,%.4f,%.4f", v.x, v.y, v.z))
                if (vi < vEnd - 1) sb.append(",")
            }
            sb.appendLine(" }")

            sb.append("        PolygonVertexIndex: *${group.triangleCount * 3} { a: ")
            val tEnd = group.startTriangle + group.triangleCount
            for (ti in group.startTriangle until tEnd) {
                val t = mesh.triangles[ti]
                val a = t.i0 - group.startVertex
                val b = t.i1 - group.startVertex
                val c = -(t.i2 - group.startVertex) - 1
                sb.append("$a,$b,$c")
                if (ti < tEnd - 1) sb.append(",")
            }
            sb.appendLine(" }")

            sb.appendLine("        LayerElementNormal: 0 {")
            sb.appendLine("            Version: 102")
            sb.appendLine("            MappingInformationType: \"ByVertice\"")
            sb.appendLine("            ReferenceInformationType: \"Direct\"")
            sb.append("            Normals: *${group.vertexCount * 3} { a: ")
            for (vi in group.startVertex until vEnd) {
                val n = mesh.normals[vi]
                sb.append(String.format(Locale.US, "%.4f,%.4f,%.4f", n.x, n.y, n.z))
                if (vi < vEnd - 1) sb.append(",")
            }
            sb.appendLine(" }")
            sb.appendLine("        }")

            sb.appendLine("        LayerElementUV: 0 {")
            sb.appendLine("            Version: 101")
            sb.appendLine("            MappingInformationType: \"ByVertice\"")
            sb.appendLine("            ReferenceInformationType: \"Direct\"")
            sb.append("            UV: *${group.vertexCount * 2} { a: ")
            for (vi in group.startVertex until vEnd) {
                val uv = mesh.uvs[vi]
                sb.append(String.format(Locale.US, "%.4f,%.4f", uv.u, uv.v))
                if (vi < vEnd - 1) sb.append(",")
            }
            sb.appendLine(" }")
            sb.appendLine("        }")

            sb.appendLine("    }")

            sb.appendLine("    Model: $modelId, \"Model::${group.name}\", \"Mesh\" {")
            sb.appendLine("        Version: 232")
            sb.appendLine("        Shading: T")
            sb.appendLine("        Culling: \"CullingOff\"")
            sb.appendLine("    }")

            sb.appendLine("    Material: $matId, \"Material::${mat.name}\", \"\" {")
            sb.appendLine("        Version: 102")
            sb.appendLine("        ShadingModel: \"phong\"")
            sb.appendLine("        Properties70:  {")
            sb.appendLine(String.format(Locale.US, "            P: \"DiffuseColor\", \"Color\", \"\", \"A\",%.3f,%.3f,%.3f", mat.r, mat.g, mat.b))
            sb.appendLine("        }")
            sb.appendLine("    }")

            connections.appendLine("    C: \"OO\",$modelId,0")
            connections.appendLine("    C: \"OO\",$geomId,$modelId")
            connections.appendLine("    C: \"OO\",$matId,$modelId")
        }

        sb.appendLine("}")
        sb.appendLine("Connections:  {")
        sb.append(connections.toString())
        sb.appendLine("}")
        return sb.toString()
    }
}
