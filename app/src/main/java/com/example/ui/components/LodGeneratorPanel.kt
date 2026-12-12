package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.export.ExportResult
import com.example.model.CompiledMesh
import com.example.model.ExportFormat
import com.example.model.LodGenerationConfig
import com.example.model.LodTier
import com.example.model.LodVariant
import com.example.ui.theme.AmberTertiary
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSuccess
import com.example.viewmodel.ExportUiState
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun LodGeneratorPanel(
    mesh: CompiledMesh,
    lodVariants: List<LodVariant>,
    activeLodTier: LodTier,
    customLodRatio: Float?,
    lodConfig: LodGenerationConfig,
    isGenerating: Boolean,
    exportState: ExportUiState,
    onUpdateConfig: (LodGenerationConfig) -> Unit,
    onGenerateChain: (LodGenerationConfig) -> Unit,
    onSelectTier: (LodTier) -> Unit,
    onApplyCustomRatio: (Float) -> Unit,
    onExportLodPack: () -> Unit,
    onShareExport: (ExportResult) -> Unit,
    modifier: Modifier = Modifier
) {
    var sliderRatio by rememberSaveable(customLodRatio, activeLodTier) {
        mutableFloatStateOf(customLodRatio ?: activeLodTier.targetRatio)
    }

    val (budgetLabel, budgetColor) = when {
        mesh.triangleCount <= 1200 -> "60 FPS Mobile Ready" to StudioSuccess
        mesh.triangleCount <= 3500 -> "Midrange Game Ready" to MaterialTheme.colorScheme.primary
        else -> "Hero / High Poly" to AmberTertiary
    }

    Card(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.testTag("lod_generator_panel")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Mobile Game LOD Optimizer",
                            style = MaterialTheme.typography.titleMedium
                        )
                        val activeLabel = if (customLodRatio != null) {
                            "Custom ${(customLodRatio * 100).roundToInt()}% • ${mesh.triangleCount} tris"
                        } else {
                            "${activeLodTier.code} • ${mesh.triangleCount} tris • ${mesh.vertexCount} verts"
                        }
                        Text(
                            text = activeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Surface(
                    color = budgetColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, budgetColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = budgetLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = budgetColor,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Decimation Options
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Preserve Hard Edges", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Keeps mechanical bevels crisp at LOD1",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = lodConfig.preserveHardEdges,
                    onCheckedChange = { onUpdateConfig(lodConfig.copy(preserveHardEdges = it)) },
                    modifier = Modifier.testTag("lod_preserve_edges_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Cull Tiny Details at LOD3", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Drops micro trim parts for distant horizon views",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = lodConfig.cullTinyDetailsOnLowLod,
                    onCheckedChange = { onUpdateConfig(lodConfig.copy(cullTinyDetailsOnLowLod = it)) },
                    modifier = Modifier.testTag("lod_cull_tiny_switch")
                )
            }

            Button(
                onClick = { onGenerateChain(lodConfig) },
                enabled = !isGenerating,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("generate_lod_chain_button")
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Decimating LOD0–LOD3...")
                } else {
                    Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (lodVariants.isEmpty()) "Generate Mobile LOD0–LOD3 Chain" else "Regenerate LOD0–LOD3 Chain"
                    )
                }
            }

            // Interactive 4-Tier Comparison Grid
            if (lodVariants.isNotEmpty()) {
                Text(
                    text = "Tap an LOD tier to inspect mesh & wireframe live",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val chunked = lodVariants.chunked(2)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    chunked.forEach { rowVariants ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowVariants.forEach { variant ->
                                val selected = customLodRatio == null && activeLodTier == variant.tier
                                Card(
                                    shape = MaterialTheme.shapes.medium,
                                    border = BorderStroke(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else StudioBorder
                                    ),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                        }
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 84.dp)
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable { onSelectTier(variant.tier) }
                                        .testTag("lod_tier_card_${variant.tier.code.lowercase()}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = variant.tier.code,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                            if (variant.reductionPercent > 0) {
                                                Surface(
                                                    color = StudioSuccess.copy(alpha = 0.16f),
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = "-${variant.reductionPercent}%",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = StudioSuccess,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            } else if (selected) {
                                                Icon(
                                                    imageVector = Icons.Default.CheckCircle,
                                                    contentDescription = "Active LOD tier",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "${variant.mesh.triangleCount} tris • ${variant.mesh.vertexCount} v",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${variant.tier.mobileDistanceHint} • ${
                                                String.format(Locale.US, "%.1f KB", variant.estimatedMemoryKb)
                                            }",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (rowVariants.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // Custom Polygon Ratio Decimation Slider
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Custom Triangle Target", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${(sliderRatio * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = sliderRatio,
                    onValueChange = { sliderRatio = it },
                    onValueChangeFinished = { onApplyCustomRatio(sliderRatio) },
                    valueRange = 0.10f..1.00f,
                    modifier = Modifier.testTag("slider_custom_lod_ratio")
                )
            }

            // Export Mobile Game LOD Pack
            OutlinedButton(
                onClick = onExportLodPack,
                enabled = !isGenerating && exportState !is ExportUiState.Exporting,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("export_lod_bundle_button")
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Export Mobile Game LOD Pack (.zip)", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            if (exportState is ExportUiState.Exported && exportState.result.format == ExportFormat.LOD_BUNDLE) {
                Surface(
                    color = Color(0xFF0E3328),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, StudioSuccess)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Saved ${exportState.result.fileName}",
                                style = MaterialTheme.typography.labelLarge,
                                color = StudioSuccess
                            )
                            Text(
                                text = "${exportState.result.displayLocation} (${exportState.result.byteSize / 1024} KB)",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White
                            )
                        }
                        IconButton(
                            onClick = { onShareExport(exportState.result) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("share_lod_bundle_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share mobile game LOD bundle",
                                tint = StudioSuccess
                            )
                        }
                    }
                }
            }
        }
    }
}
