package com.example.model

import kotlin.math.sqrt

data class Vec2(val u: Float, val v: Float)

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)

    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z

    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun length(): Float = sqrt(x * x + y * y + z * z)

    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else Vec3(0f, 1f, 0f)
    }
}

enum class PrimitiveShape(val wireName: String) {
    BOX("box"),
    SPHERE("sphere"),
    CYLINDER("cylinder"),
    CONE("cone"),
    TORUS("torus"),
    CAPSULE("capsule"),
    PRISM("prism"),
    PYRAMID("pyramid"),
    ICOSAHEDRON("icosahedron");

    companion object {
        fun fromString(raw: String): PrimitiveShape {
            val clean = raw.trim().lowercase()
            return entries.firstOrNull { it.wireName == clean || it.name.lowercase() == clean }
                ?: BOX
        }
    }
}

enum class ModelCategory(val label: String) {
    CHARACTER("Character"),
    CREATURE("Creature"),
    PROP("Prop & Gear"),
    VEHICLE("Vehicle"),
    ARCHITECTURE("Architecture"),
    SCIFI("Sci-Fi")
}

enum class DetailLevel(val label: String, val segmentMultiplier: Int) {
    LOW_POLY("Low-Poly", 1),
    STYLIZED("Stylized", 2),
    HIGH_DETAIL("High-Detail", 3)
}

enum class ExportFormat(
    val extension: String,
    val displayName: String,
    val mimeType: String,
    val description: String
) {
    OBJ(
        extension = "obj",
        displayName = "Wavefront OBJ + MTL",
        mimeType = "text/plain",
        description = "Universal OBJ mesh with companion .mtl material library for Blender, Unity & FreeBuff AI"
    ),
    FBX(
        extension = "fbx",
        displayName = "Autodesk FBX",
        mimeType = "application/octet-stream",
        description = "Industry standard ASCII 7.4 scene hierarchy with materials, normals & UVs"
    ),
    GLTF(
        extension = "gltf",
        displayName = "glTF 2.0",
        mimeType = "model/gltf+json",
        description = "Modern PBR JSON + embedded buffers for web, Godot, Unity & FreeBuff AI"
    ),
    GLB(
        extension = "glb",
        displayName = "Binary glTF (.glb)",
        mimeType = "model/gltf-binary",
        description = "Compact single-file binary glTF 2.0 ready for Unreal, Three.js & FreeBuff AI"
    ),
    STL(
        extension = "stl",
        displayName = "STL Mesh",
        mimeType = "application/sla",
        description = "Watertight triangle mesh for 3D printing & CAD tools"
    ),
    ALL_BUNDLE(
        extension = "zip",
        displayName = "All Formats + Support Bundle",
        mimeType = "application/zip",
        description = "ZIP containing OBJ, MTL, FBX, glTF, GLB, STL & FreeBuff AI asset manifest"
    ),
    LOD_BUNDLE(
        extension = "zip",
        displayName = "Mobile Game LOD Pack (LOD0–LOD3)",
        mimeType = "application/zip",
        description = "ZIP containing LOD0–LOD3 .glb & .obj meshes plus lod_manifest.json for Unity, Unreal & Godot"
    )
}

enum class ViewportRenderMode(val label: String) {
    SHADED("Shaded"),
    SHADED_WIRE("Shaded + Wire"),
    WIREFRAME("Wireframe")
}

enum class ShaderStyle(val label: String) {
    PBR_STANDARD("PBR Standard"),
    TOON_CEL("Toon Cel"),
    HOLOGRAM("Hologram"),
    MATCAP_CLAY("Sculpt Clay"),
    CHROME_MIRROR("Chrome")
}

enum class SurfaceTexturePattern(val label: String) {
    SMOOTH("Smooth"),
    BRUSHED_METAL("Brushed"),
    CARBON_GRID("Carbon"),
    STONE_NOISE("Stone"),
    CIRCUIT_TECH("Tech Grid"),
    WOOD_GRAIN("Wood Grain")
}

enum class MaterialPreset(
    val label: String,
    val colorHex: String,
    val shaderStyle: ShaderStyle,
    val texturePattern: SurfaceTexturePattern,
    val metallic: Float,
    val roughness: Float,
    val emissive: Boolean = false
) {
    CHROME(
        label = "Chrome",
        colorHex = "#E2E8F0",
        shaderStyle = ShaderStyle.CHROME_MIRROR,
        texturePattern = SurfaceTexturePattern.SMOOTH,
        metallic = 0.98f,
        roughness = 0.08f
    ),
    GOLD(
        label = "Gold",
        colorHex = "#F59E0B",
        shaderStyle = ShaderStyle.CHROME_MIRROR,
        texturePattern = SurfaceTexturePattern.BRUSHED_METAL,
        metallic = 0.96f,
        roughness = 0.16f
    ),
    MATTE_PLASTIC(
        label = "Matte Plastic",
        colorHex = "#38BDF8",
        shaderStyle = ShaderStyle.PBR_STANDARD,
        texturePattern = SurfaceTexturePattern.SMOOTH,
        metallic = 0.04f,
        roughness = 0.86f
    ),
    WOOD(
        label = "Wood",
        colorHex = "#B4693E",
        shaderStyle = ShaderStyle.PBR_STANDARD,
        texturePattern = SurfaceTexturePattern.WOOD_GRAIN,
        metallic = 0.0f,
        roughness = 0.78f
    ),
    BRUSHED_STEEL(
        label = "Brushed Steel",
        colorHex = "#94A3B8",
        shaderStyle = ShaderStyle.PBR_STANDARD,
        texturePattern = SurfaceTexturePattern.BRUSHED_METAL,
        metallic = 0.88f,
        roughness = 0.28f
    ),
    CARBON_FIBER(
        label = "Carbon Fiber",
        colorHex = "#334155",
        shaderStyle = ShaderStyle.PBR_STANDARD,
        texturePattern = SurfaceTexturePattern.CARBON_GRID,
        metallic = 0.35f,
        roughness = 0.38f
    ),
    SCULPT_CLAY(
        label = "Sculpt Clay",
        colorHex = "#D6A88A",
        shaderStyle = ShaderStyle.MATCAP_CLAY,
        texturePattern = SurfaceTexturePattern.STONE_NOISE,
        metallic = 0.0f,
        roughness = 0.82f
    ),
    HOLO_CYBER(
        label = "Holo Cyber",
        colorHex = "#22D3EE",
        shaderStyle = ShaderStyle.HOLOGRAM,
        texturePattern = SurfaceTexturePattern.CIRCUIT_TECH,
        metallic = 0.40f,
        roughness = 0.22f
    )
}

data class BlueprintPart(
    val name: String,
    val shape: PrimitiveShape,
    val position: Vec3,
    val rotationDeg: Vec3,
    val scale: Vec3,
    val colorHex: String,
    val metallic: Float = 0.2f,
    val roughness: Float = 0.55f,
    val emissive: Boolean = false,
    val shaderStyle: ShaderStyle = ShaderStyle.PBR_STANDARD,
    val texturePattern: SurfaceTexturePattern = SurfaceTexturePattern.SMOOTH
)

data class ModelBlueprint(
    val title: String,
    val description: String,
    val category: String,
    val detailLevel: DetailLevel,
    val parts: List<BlueprintPart>
)

data class CustomTextureMap(
    val id: String,
    val prompt: String,
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
    val pngBytes: ByteArray? = null,
    val tileScale: Float = 2.0f
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CustomTextureMap) return false
        return id == other.id &&
            width == other.width &&
            height == other.height &&
            tileScale == other.tileScale &&
            prompt == other.prompt
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + tileScale.hashCode()
        result = 31 * result + prompt.hashCode()
        return result
    }
}

data class MaterialSpec(
    val name: String,
    val colorArgb: Int,
    val r: Float,
    val g: Float,
    val b: Float,
    val metallic: Float,
    val roughness: Float,
    val emissive: Boolean,
    val shaderStyle: ShaderStyle = ShaderStyle.PBR_STANDARD,
    val texturePattern: SurfaceTexturePattern = SurfaceTexturePattern.SMOOTH,
    val customTexture: CustomTextureMap? = null
)

data class MeshGroup(
    val name: String,
    val materialIndex: Int,
    val startVertex: Int,
    val vertexCount: Int,
    val startTriangle: Int,
    val triangleCount: Int
)

data class TriangleFace(
    val i0: Int,
    val i1: Int,
    val i2: Int,
    val n0: Int,
    val n1: Int,
    val n2: Int,
    val uv0: Int,
    val uv1: Int,
    val uv2: Int,
    val materialIndex: Int
)

enum class UvUnwrapMethod(val label: String, val subtitle: String) {
    SMART_ATLAS("Smart Box Atlas", "Multi-island triplanar packing"),
    PLANAR_XY("Planar Front", "Orthographic XY projection"),
    CYLINDRICAL("Cylindrical", "360° wrap around vertical Y axis"),
    SPHERICAL("Spherical", "Continuous lat/lon dome projection")
}

data class CompiledMesh(
    val title: String,
    val description: String,
    val vertices: List<Vec3>,
    val normals: List<Vec3>,
    val uvs: List<Vec2>,
    val triangles: List<TriangleFace>,
    val materials: List<MaterialSpec>,
    val groups: List<MeshGroup>,
    val boundsMin: Vec3,
    val boundsMax: Vec3,
    val center: Vec3,
    val boundingRadius: Float,
    val vertexColors: List<Int> = emptyList(),
    val uvMethod: UvUnwrapMethod? = null,
    val uvCoveragePercent: Float = 0f
) {
    val vertexCount: Int get() = vertices.size
    val triangleCount: Int get() = triangles.size
    val partCount: Int get() = groups.size
    val paintedVertexCount: Int get() = vertexColors.count { it != 0 }
}

enum class VideoAspectRatio(
    val label: String,
    val width: Int,
    val height: Int
) {
    LANDSCAPE_16_9("16:9 HD", 1280, 720),
    VERTICAL_9_16("9:16 Reel", 720, 1280),
    SQUARE_1_1("1:1 Square", 720, 720)
}

data class VideoScene(
    val headline: String,
    val caption: String,
    val durationSec: Float,
    val bgHexStart: String,
    val bgHexEnd: String,
    val accentHex: String,
    val cameraMotion: String
)

data class VideoStoryboard(
    val title: String,
    val summary: String,
    val scenes: List<VideoScene>
)

enum class LodTier(
    val code: String,
    val label: String,
    val targetRatio: Float,
    val screenTransitionHeight: Float,
    val mobileDistanceHint: String
) {
    LOD0("LOD0", "Hero (100%)", 1.00f, 0.55f, "0–12m Close-up"),
    LOD1("LOD1", "High (60%)", 0.60f, 0.30f, "12–30m Gameplay"),
    LOD2("LOD2", "Mobile (35%)", 0.35f, 0.12f, "30–65m Mid/Crowd"),
    LOD3("LOD3", "Distant (15%)", 0.15f, 0.03f, "65m+ Horizon")
}

data class LodGenerationConfig(
    val customRatio: Float = 0.35f,
    val cullTinyDetailsOnLowLod: Boolean = true,
    val preserveHardEdges: Boolean = true
)

data class LodVariant(
    val tier: LodTier,
    val mesh: CompiledMesh,
    val reductionPercent: Int,
    val estimatedMemoryKb: Float
)

