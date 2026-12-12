package com.example.data

import androidx.annotation.Keep
import com.example.model.BlueprintPart
import com.example.model.DetailLevel
import com.example.model.ModelBlueprint
import com.example.model.PrimitiveShape
import com.example.model.ShaderStyle
import com.example.model.SurfaceTexturePattern
import com.example.model.Vec3
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface CloudUiState<out T> {
    data object Loading : CloudUiState<Nothing>
    data class Success<T>(val data: T) : CloudUiState<T>
    data class Error(val message: String) : CloudUiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class CloudPartData(
    val name: String = "part",
    val shape: String = "box",
    val px: Double = 0.0,
    val py: Double = 0.0,
    val pz: Double = 0.0,
    val rx: Double = 0.0,
    val ry: Double = 0.0,
    val rz: Double = 0.0,
    val sx: Double = 1.0,
    val sy: Double = 1.0,
    val sz: Double = 1.0,
    val colorHex: String = "#22D3EE",
    val metallic: Double = 0.2,
    val roughness: Double = 0.55,
    val emissive: Boolean = false,
    val shaderStyle: String = ShaderStyle.PBR_STANDARD.name,
    val texturePattern: String = SurfaceTexturePattern.SMOOTH.name
) {
    fun toBlueprintPart(): BlueprintPart {
        val safeShader = enumValues<ShaderStyle>()
            .firstOrNull { it.name == shaderStyle } ?: ShaderStyle.PBR_STANDARD
        val safeTexture = enumValues<SurfaceTexturePattern>()
            .firstOrNull { it.name == texturePattern } ?: SurfaceTexturePattern.SMOOTH
        return BlueprintPart(
            name = name,
            shape = PrimitiveShape.fromString(shape),
            position = Vec3(px.toFloat(), py.toFloat(), pz.toFloat()),
            rotationDeg = Vec3(rx.toFloat(), ry.toFloat(), rz.toFloat()),
            scale = Vec3(sx.toFloat(), sy.toFloat(), sz.toFloat()),
            colorHex = colorHex,
            metallic = metallic.toFloat().coerceIn(0f, 1f),
            roughness = roughness.toFloat().coerceIn(0.05f, 1f),
            emissive = emissive,
            shaderStyle = safeShader,
            texturePattern = safeTexture
        )
    }

    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "name" to name.take(80).ifBlank { "part" },
        "shape" to shape.take(32).ifBlank { "box" },
        "px" to px,
        "py" to py,
        "pz" to pz,
        "rx" to rx,
        "ry" to ry,
        "rz" to rz,
        "sx" to sx,
        "sy" to sy,
        "sz" to sz,
        "colorHex" to colorHex.take(12).ifBlank { "#22D3EE" },
        "metallic" to metallic.coerceIn(0.0, 1.0),
        "roughness" to roughness.coerceIn(0.05, 1.0),
        "emissive" to emissive,
        "shaderStyle" to shaderStyle,
        "texturePattern" to texturePattern
    )

    companion object {
        fun fromBlueprintPart(part: BlueprintPart): CloudPartData = CloudPartData(
            name = part.name.take(80).ifBlank { "part" },
            shape = part.shape.wireName,
            px = part.position.x.toDouble(),
            py = part.position.y.toDouble(),
            pz = part.position.z.toDouble(),
            rx = part.rotationDeg.x.toDouble(),
            ry = part.rotationDeg.y.toDouble(),
            rz = part.rotationDeg.z.toDouble(),
            sx = part.scale.x.toDouble(),
            sy = part.scale.y.toDouble(),
            sz = part.scale.z.toDouble(),
            colorHex = part.colorHex.take(12).ifBlank { "#22D3EE" },
            metallic = part.metallic.toDouble().coerceIn(0.0, 1.0),
            roughness = part.roughness.toDouble().coerceIn(0.05, 1.0),
            emissive = part.emissive,
            shaderStyle = part.shaderStyle.name,
            texturePattern = part.texturePattern.name
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudModelProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "Untitled 3D Model",
    val description: String = "",
    val prompt: String = "",
    val category: String = "Prop & Gear",
    val detailLevel: String = DetailLevel.STYLIZED.name,
    val primaryColorHex: String = "#22D3EE",
    val vertexCount: Long = 0L,
    val triangleCount: Long = 0L,
    val partCount: Long = 1L,
    val parts: List<CloudPartData> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toModelBlueprint(): ModelBlueprint {
        val safeDetail = enumValues<DetailLevel>()
            .firstOrNull { it.name == detailLevel } ?: DetailLevel.STYLIZED
        val mappedParts = parts.map { it.toBlueprintPart() }.ifEmpty {
            listOf(CloudPartData().toBlueprintPart())
        }
        return ModelBlueprint(
            title = title,
            description = description,
            category = category,
            detailLevel = safeDetail,
            parts = mappedParts
        )
    }
}
