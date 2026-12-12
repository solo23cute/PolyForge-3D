package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.mesh.GravityPreset
import com.example.mesh.PhysicsConfig
import com.example.mesh.PhysicsSimulationMode
import com.example.mesh.PhysicsTelemetry
import com.example.mesh.SandboxArenaPreset
import com.example.ui.theme.AmberTertiary
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSuccess
import java.util.Locale
import kotlin.math.abs

@Composable
fun PhysicsSandboxPanel(
    config: PhysicsConfig,
    telemetry: PhysicsTelemetry,
    partCount: Int,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectMode: (PhysicsSimulationMode) -> Unit,
    onSelectArena: (SandboxArenaPreset) -> Unit,
    onGravityChange: (Float) -> Unit,
    onRestitutionChange: (Float) -> Unit,
    onDropHeightChange: (Float) -> Unit,
    onDropModel: () -> Unit,
    onTossModel: () -> Unit,
    onTogglePause: () -> Unit,
    onResetPhysics: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(
            1.dp,
            if (config.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else StudioBorder
        ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.testTag("physics_sandbox_panel")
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
                        imageVector = Icons.Default.Science,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Physics & Gravity Sandbox",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (config.enabled) {
                                "${telemetry.stateLabel} • ${telemetry.collisionCount} collisions"
                            } else {
                                "Drop, bounce & collide model in 3D sandbox"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (config.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = config.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("physics_enable_switch")
                )
            }

            // Live Physics Telemetry Strip
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, StudioBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TelemetryStat(
                        label = "Velocity",
                        value = String.format(Locale.US, "%.1f m/s", telemetry.speedMs),
                        highlight = telemetry.speedMs > 0.35f
                    )
                    TelemetryStat(
                        label = "Height",
                        value = String.format(Locale.US, "%.2f m", telemetry.heightM),
                        highlight = telemetry.heightM > 0.08f
                    )
                    TelemetryStat(
                        label = "Impacts",
                        value = "${telemetry.collisionCount}",
                        highlight = telemetry.collisionCount > 0,
                        isAccent = true
                    )
                }
            }

            // Primary Drop / Toss / Pause / Reset Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onDropModel,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("physics_drop_button")
                ) {
                    Icon(Icons.Default.ArrowDownward, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Drop")
                }

                OutlinedButton(
                    onClick = onTossModel,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("physics_toss_button")
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Collide / Toss")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onTogglePause,
                    enabled = config.enabled,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("physics_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (config.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = if (config.isPaused) "Resume physics" else "Pause physics",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (config.isPaused) "Resume" else "Pause")
                }

                OutlinedButton(
                    onClick = onResetPhysics,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("physics_reset_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reset sandbox pose", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reset")
                }
            }

            // Collision Body Mode
            Text(
                text = "Collision Body Mode (${partCount} mesh parts)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                PhysicsSimulationMode.entries.forEachIndexed { idx, simMode ->
                    SegmentedButton(
                        selected = config.mode == simMode,
                        onClick = { onSelectMode(simMode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = idx,
                            count = PhysicsSimulationMode.entries.size
                        ),
                        modifier = Modifier.testTag("physics_mode_${simMode.name.lowercase()}")
                    ) {
                        Text(simMode.label, maxLines = 1)
                    }
                }
            }

            // Sandbox Arena Obstacles & Colliders
            Text(
                text = "Sandbox Arena: ${config.arena.subtitle}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SandboxArenaPreset.entries.forEach { arena ->
                    FilterChip(
                        selected = config.arena == arena,
                        onClick = { onSelectArena(arena) },
                        label = { Text(arena.label) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("physics_arena_${arena.name.lowercase()}")
                    )
                }
            }

            // Gravity Presets
            Text(
                text = "Gravity Environment",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GravityPreset.entries.forEach { preset ->
                    val selected = abs(config.gravityMs2 - preset.gravityMs2) < 0.35f
                    FilterChip(
                        selected = selected,
                        onClick = { onGravityChange(preset.gravityMs2) },
                        label = { Text("${preset.label} (${preset.gravityMs2})") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("gravity_preset_${preset.name.lowercase()}")
                    )
                }
            }

            // Gravity Slider
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Gravity Strength", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        String.format(Locale.US, "%.1f m/s²", config.gravityMs2),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = config.gravityMs2,
                    onValueChange = onGravityChange,
                    valueRange = 0f..25f,
                    modifier = Modifier.testTag("slider_gravity")
                )
            }

            // Bounciness & Drop Height Sliders
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Bounciness", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "${(config.restitution * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = config.restitution,
                        onValueChange = onRestitutionChange,
                        valueRange = 0.05f..0.95f,
                        modifier = Modifier.testTag("slider_restitution")
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Drop Height", style = MaterialTheme.typography.bodySmall)
                        Text(
                            String.format(Locale.US, "%.1fm", config.dropHeight),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = config.dropHeight,
                        onValueChange = onDropHeightChange,
                        valueRange = 0.6f..2.2f,
                        modifier = Modifier.testTag("slider_drop_height")
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryStat(
    label: String,
    value: String,
    highlight: Boolean,
    isAccent: Boolean = false
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = when {
                isAccent && highlight -> AmberTertiary
                highlight -> StudioSuccess
                else -> MaterialTheme.colorScheme.onSurface
            }
        )
    }
}
