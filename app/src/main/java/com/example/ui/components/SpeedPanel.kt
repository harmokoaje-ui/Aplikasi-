package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.SpeedRampPreset
import com.example.data.model.TimelineClip
import com.example.data.model.VideoProject
import com.example.media.ClipSpeedProcessor
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSync
import kotlin.math.abs

private val FastAmber = Color(0xFFFFB347)

@Composable
fun SpeedPanel(
    project: VideoProject,
    selectedClip: TimelineClip?,
    onSelectClip: (String) -> Unit,
    onPreviewSpeed: (Double) -> Unit,
    onCommitSpeed: (String) -> Unit,
    onSelectPreset: (Double) -> Unit,
    onSelectSpeedMode: (SpeedRampPreset) -> Unit,
    onTogglePreservePitch: (Boolean) -> Unit,
    onResetSpeed: () -> Unit,
    onApplyToAll: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (project.clips.isEmpty() || selectedClip == null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, tint = CyanPulse)
                    Text(
                        text = "Tambahkan atau pilih klip di timeline untuk mengatur slow-motion (0.25x–0.75x) atau fast-motion (1.5x–4.0x).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return
        }

        if (project.clips.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                project.clips.forEachIndexed { idx, clip ->
                    FilterChip(
                        selected = clip.id == selectedClip.id,
                        onClick = { onSelectClip(clip.id) },
                        label = { Text("${idx + 1}. ${clip.title}", maxLines = 1) },
                        modifier = Modifier.testTag("speed_clip_chip_${clip.id}")
                    )
                }
            }
        }

        val currentSpeed = selectedClip.speed.coerceIn(0.25, 4.0)
        val isSlowMo = currentSpeed < 0.96
        val isFastMo = currentSpeed > 1.04
        val accentColor = when {
            isSlowMo -> CyanPulse
            isFastMo -> FastAmber
            else -> EmeraldSync
        }

        val baseDurationMs = remember(selectedClip.startMs, selectedClip.endMs, selectedClip.cutStartMs, selectedClip.cutEndMs) {
            val base = (selectedClip.endMs - selectedClip.startMs).coerceAtLeast(300L)
            val removed = if (selectedClip.cutEndMs > selectedClip.cutStartMs) {
                (selectedClip.cutEndMs - selectedClip.cutStartMs).coerceAtMost(base - 300L)
            } else 0L
            (base - removed).coerceAtLeast(300L)
        }
        val effectiveDurationMs = selectedClip.effectiveDurationMs()

        // Hero Speed Curve & Multiplier Card
        Card(
            colors = CardDefaults.cardColors(containerColor = accentColor.copy(alpha = 0.11f)),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = when {
                                isSlowMo -> Icons.Rounded.SlowMotionVideo
                                isFastMo -> Icons.Rounded.FastForward
                                else -> Icons.Rounded.Speed
                            },
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(26.dp)
                        )
                        Column {
                            Text(
                                text = "${ClipSpeedProcessor.formatMultiplier(currentSpeed)} • ${ClipSpeedProcessor.speedCategoryLabel(currentSpeed, selectedClip.speedMode)}",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = accentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Durasi: ${formatMs(baseDurationMs)} → ${formatMs(effectiveDurationMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (selectedClip.hasCustomSpeed()) {
                        OutlinedButton(
                            onClick = onResetSpeed,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .testTag("reset_speed_button")
                        ) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("1.0x", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                // Speed Curve Visualizer Canvas
                val curveSamples = remember(currentSpeed, selectedClip.speedMode) {
                    ClipSpeedProcessor.sampleCurvePoints(currentSpeed, selectedClip.speedMode, 28)
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                ) {
                    val mapY = { spd: Float ->
                        val norm = ((spd - 0.25f) / 3.75f).coerceIn(0f, 1f)
                        size.height - (norm * (size.height - 10f)) - 5f
                    }
                    val baselineY = mapY(1.0f)
                    drawLine(
                        color = Color.White.copy(alpha = 0.24f),
                        start = Offset(0f, baselineY),
                        end = Offset(size.width, baselineY),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                    )

                    val stepX = size.width / (curveSamples.size - 1).coerceAtLeast(1)
                    val path = Path()
                    curveSamples.forEachIndexed { idx, spd ->
                        val x = idx * stepX
                        val y = mapY(spd)
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        brush = Brush.horizontalGradient(listOf(accentColor, CyanPulse)),
                        style = Stroke(width = 5f, cap = StrokeCap.Round)
                    )
                }

                // Precision Speed Slider (0.25x - 4.0x)
                Slider(
                    value = currentSpeed.toFloat(),
                    onValueChange = { raw ->
                        val stepped = ((raw * 20f).toInt() / 20.0).coerceIn(0.25, 4.0)
                        onPreviewSpeed(stepped)
                    },
                    onValueChangeFinished = {
                        onCommitSpeed("Mengatur kecepatan ${ClipSpeedProcessor.formatMultiplier(currentSpeed)}")
                    },
                    valueRange = 0.25f..4.0f,
                    modifier = Modifier.testTag("speed_precision_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("0.25x Slow-Mo", style = MaterialTheme.typography.labelSmall, color = CyanPulse)
                    Text("1.0x Normal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("4.0x Fast-Mo", style = MaterialTheme.typography.labelSmall, color = FastAmber)
                }
            }
        }

        // Quick One-Tap Speed Multipliers (0.25x, 0.5x, 0.75x, 1.0x, 1.5x, 2.0x, 4.0x)
        Text("Preset Kecepatan Cepat", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ClipSpeedProcessor.PRESET_SPEEDS.forEach { preset ->
                val isSelected = abs(currentSpeed - preset.multiplier) < 0.03
                val chipAccent = when {
                    preset.multiplier < 1.0 -> CyanPulse
                    preset.multiplier > 1.0 -> FastAmber
                    else -> EmeraldSync
                }
                Surface(
                    color = if (isSelected) chipAccent.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) chipAccent else MaterialTheme.colorScheme.outline,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectPreset(preset.multiplier) }
                        .testTag("speed_preset_${preset.label}")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isSelected) chipAccent else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = preset.categoryTag,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Speed Curve / Ramp Mode Chips
        Text("Kurva Transisi Kecepatan", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SpeedRampPreset.entries.forEach { mode ->
                FilterChip(
                    selected = selectedClip.speedMode == mode.id,
                    onClick = { onSelectSpeedMode(mode) },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("speed_mode_${mode.id}")
                )
            }
        }
        val activeModeDesc = SpeedRampPreset.entries
            .find { it.id == selectedClip.speedMode }?.description
            ?: SpeedRampPreset.UNIFORM.description
        Text(
            text = activeModeDesc,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Audio Pitch Preservation Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Pertahankan Nada Audio (Pitch)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (selectedClip.preserveAudioPitch) {
                            "Suara tetap natural tanpa efek chipmunk atau berat."
                        } else {
                            "Nada audio ikut berubah mengikuti kecepatan video."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = selectedClip.preserveAudioPitch,
                    onCheckedChange = onTogglePreservePitch,
                    modifier = Modifier.testTag("speed_pitch_switch")
                )
            }
        }

        if (project.clips.size > 1) {
            OutlinedButton(
                onClick = onApplyToAll,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .testTag("apply_speed_all_button")
            ) {
                Icon(Icons.Rounded.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Terapkan Kecepatan ke Semua Klip")
            }
        }
    }
}
