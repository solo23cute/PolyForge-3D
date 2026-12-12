package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Texture
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CompiledMesh
import com.example.model.CustomTextureMap
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSuccess
import com.example.viewmodel.AiTextureUiState
import java.util.Locale

@Composable
fun AiTextureGeneratorPanel(
    mesh: CompiledMesh,
    selectedPartIndex: Int?,
    aiTextureState: AiTextureUiState,
    generatedTextures: List<CustomTextureMap>,
    onSelectPartIndex: (Int?) -> Unit,
    onGenerateTexture: (prompt: String, targetPartIndex: Int?, tileScale: Float) -> Unit,
    onApplyTexture: (CustomTextureMap, Int?) -> Unit,
    onTileScaleChange: (Int?, Float) -> Unit,
    onClearSectionTexture: (Int?) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    var promptText by rememberSaveable { mutableStateOf("") }
    val activeMat = selectedPartIndex?.let { idx ->
        mesh.groups.getOrNull(idx)?.let { mesh.materials.getOrNull(it.materialIndex) }
    } ?: mesh.materials.firstOrNull { it.customTexture != null } ?: mesh.materials.firstOrNull()

    val activeTexture = activeMat?.customTexture
    var pendingTileScale by rememberSaveable { mutableFloatStateOf(activeTexture?.tileScale ?: 2.0f) }

    val targetSectionLabel = selectedPartIndex?.let { idx ->
        mesh.groups.getOrNull(idx)?.name
    } ?: "All Sections"

    val isGenerating = aiTextureState is AiTextureUiState.Generating
    val quickPrompts = listOf(
        "Brushed Damascus Steel",
        "Mossy Ancient Stone",
        "Neon Cyber Circuitry",
        "Iridescent Dragon Scales",
        "White Marble Gold Veins",
        "Weathered Copper Patina"
    )

    Card(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.testTag("ai_texture_panel")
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
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "AI Seamless Texture Studio",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Target: $targetSectionLabel",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "Firebase AI",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Target Section Picker
            Text(
                text = "Apply Texture To Section",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val allHaveTexture = mesh.materials.isNotEmpty() && mesh.materials.all { it.customTexture != null }
                FilterChip(
                    selected = selectedPartIndex == null,
                    onClick = { onSelectPartIndex(null) },
                    leadingIcon = if (allHaveTexture) {
                        {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(StudioSuccess)
                            )
                        }
                    } else null,
                    label = { Text("All Sections") },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("ai_texture_section_all")
                )
                mesh.groups.forEachIndexed { idx, group ->
                    val hasTex = mesh.materials.getOrNull(group.materialIndex)?.customTexture != null
                    FilterChip(
                        selected = selectedPartIndex == idx,
                        onClick = { onSelectPartIndex(idx) },
                        leadingIcon = if (hasTex) {
                            {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(StudioSuccess)
                                )
                            }
                        } else null,
                        label = { Text(group.name) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("ai_texture_section_$idx")
                    )
                }
            }

            // Prompt Text Input
            OutlinedTextField(
                value = promptText,
                onValueChange = { promptText = it },
                label = { Text("Seamless Texture Prompt") },
                placeholder = { Text("e.g. weathered brass steampunk plates, glowing runes") },
                singleLine = false,
                maxLines = 3,
                enabled = !isGenerating,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_texture_prompt_input")
            )

            // Quick Prompt Ideas
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickPrompts.forEachIndexed { idx, idea ->
                    AssistChip(
                        onClick = { promptText = idea },
                        enabled = !isGenerating,
                        label = { Text(idea, maxLines = 1) },
                        modifier = Modifier.testTag("ai_texture_idea_$idx")
                    )
                }
            }

            // Generate & Apply CTA
            Button(
                onClick = {
                    onGenerateTexture(
                        promptText,
                        selectedPartIndex,
                        activeTexture?.tileScale ?: pendingTileScale
                    )
                },
                enabled = !isGenerating && promptText.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("generate_ai_texture_button")
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Generating Seamless Tile...")
                } else {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Generate & Apply to $targetSectionLabel", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // Asynchronous Generating Feedback
            if (aiTextureState is AiTextureUiState.Generating) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    modifier = Modifier.testTag("ai_texture_loading_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Synthesizing \"${aiTextureState.prompt}\"",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Creating seamless 1:1 PBR tile for ${aiTextureState.sectionLabel} (may take 30–60s)...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Real Error Surface (Never Replaced with Fake Textures)
            if (aiTextureState is AiTextureUiState.Error) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("ai_texture_error_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = aiTextureState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissError,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("dismiss_ai_texture_error_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss texture error",
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            // Generated Texture Swatches Strip
            if (generatedTextures.isNotEmpty()) {
                Text(
                    text = "Generated Textures (${generatedTextures.size}) — Tap to apply to $targetSectionLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    generatedTextures.forEachIndexed { idx, tex ->
                        val isApplied = activeTexture?.id == tex.id
                        val imageBitmap = remember(tex.id) {
                            Bitmap.createBitmap(
                                tex.argbPixels,
                                tex.width,
                                tex.height,
                                Bitmap.Config.ARGB_8888
                            ).asImageBitmap()
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .width(84.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    width = if (isApplied) 2.dp else 1.dp,
                                    color = if (isApplied) MaterialTheme.colorScheme.primary else StudioBorder,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onApplyTexture(tex, selectedPartIndex) }
                                .padding(6.dp)
                                .testTag("generated_texture_swatch_$idx")
                        ) {
                            Box {
                                Image(
                                    bitmap = imageBitmap,
                                    contentDescription = "AI texture: ${tex.prompt}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                if (isApplied) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Active texture",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .size(16.dp)
                                    )
                                }
                            }
                            Text(
                                text = tex.prompt,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isApplied) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Tile Scale & Clear Section Texture Controls
            if (activeTexture != null) {
                val currentScale = activeTexture.tileScale
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Seamless UV Tile Repeat", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            String.format(Locale.US, "%.1fx", currentScale),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = currentScale,
                        onValueChange = {
                            pendingTileScale = it
                            onTileScaleChange(selectedPartIndex, it)
                        },
                        valueRange = 1.0f..6.0f,
                        modifier = Modifier.testTag("slider_texture_tile_scale")
                    )
                }

                OutlinedButton(
                    onClick = { onClearSectionTexture(selectedPartIndex) },
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("clear_section_texture_button")
                ) {
                    Icon(Icons.Default.Texture, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear Custom Texture ($targetSectionLabel)")
                }
            }
        }
    }
}
