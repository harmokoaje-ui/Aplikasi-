package com.example.ui.components

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ClipKeyframe
import com.example.data.model.KeyframeEasingPreset
import com.example.data.model.TimelineClip
import com.example.data.model.VideoProject
import com.example.media.KeyframeAnimationProcessor
import com.example.ui.theme.CoralRecord
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSync
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun KeyframePanel(
    project: VideoProject,
    selectedClip: TimelineClip?,
    localOffsetMs: Long,
    onSelectClip: (String) -> Unit,
    onSeekWithinClip: (Long) -> Unit,
    onPreviewValues: (
        localTimeMs: Long,
        scale: Double?,
        positionX: Double?,
        positionY: Double?,
        opacity: Double?,
        easing: String?
    ) -> Unit,
    onCommitKeyframes: (String) -> Unit,
    onAddOrUpdateMarker: (scale: Double, posX: Double, posY: Double, opacity: Double, easing: String) -> Unit,
    onDeleteMarker: (String) -> Unit,
    onJumpToMarker: (ClipKeyframe) -> Unit,
    onApplyPreset: (String) -> Unit,
    onClearKeyframes: () -> Unit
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
                    Icon(Icons.Rounded.Diamond, contentDescription = null, tint = CyanPulse)
                    Text(
                        text = "Tambahkan atau pilih klip di timeline untuk menganimasikan skala, posisi X/Y, dan opasitas menggunakan marker keyframe.",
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
                        modifier = Modifier.testTag("keyframe_clip_chip_${clip.id}")
                    )
                }
            }
        }

        val clipDurationMs = selectedClip.effectiveDurationMs().coerceAtLeast(300L)
        val clampedLocalMs = localOffsetMs.coerceIn(0L, clipDurationMs)
        val sortedKeyframes = remember(selectedClip.keyframes) {
            selectedClip.keyframes.sortedBy { it.timeOffsetMs }
        }
        val evaluated = remember(sortedKeyframes, clampedLocalMs) {
            KeyframeAnimationProcessor.evaluateAt(sortedKeyframes, clampedLocalMs)
        }
        val activeMarker = remember(sortedKeyframes, clampedLocalMs) {
            sortedKeyframes.firstOrNull { abs(it.timeOffsetMs - clampedLocalMs) <= 140L }
        }
        var selectedEasing by remember(activeMarker?.id, activeMarker?.easing) {
            mutableStateOf(activeMarker?.easing ?: "ease_in_out")
        }

        // Header & Clear Action
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Keyframe: ${selectedClip.title}",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${sortedKeyframes.size} marker aktif • Posisi ${formatMs(clampedLocalMs)} / ${formatMs(clipDurationMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = CyanPulse
                )
            }
            if (sortedKeyframes.isNotEmpty()) {
                OutlinedButton(
                    onClick = onClearKeyframes,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(38.dp)
                        .testTag("clear_keyframes_button")
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Keyframe Diamond Marker Timeline Bar + Scrub Slider
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                ) {
                    val trackY = size.height / 2f
                    drawLine(
                        color = Color(0xFF334155),
                        start = Offset(12f, trackY),
                        end = Offset(size.width - 12f, trackY),
                        strokeWidth = 6f
                    )

                    val usableWidth = (size.width - 24f).coerceAtLeast(1f)
                    sortedKeyframes.forEach { kf ->
                        val ratio = (kf.timeOffsetMs.toFloat() / clipDurationMs.toFloat()).coerceIn(0f, 1f)
                        val cx = 12f + ratio * usableWidth
                        val isActive = kf.id == activeMarker?.id
                        val r = if (isActive) 11f else 8f
                        val diamond = Path().apply {
                            moveTo(cx, trackY - r)
                            lineTo(cx + r, trackY)
                            lineTo(cx, trackY + r)
                            lineTo(cx - r, trackY)
                            close()
                        }
                        drawPath(
                            path = diamond,
                            color = if (isActive) EmeraldSync else CyanPulse,
                            style = Fill
                        )
                        drawPath(
                            path = diamond,
                            color = Color.White,
                            style = Stroke(width = 2f)
                        )
                    }

                    // Playhead needle
                    val headRatio = (clampedLocalMs.toFloat() / clipDurationMs.toFloat()).coerceIn(0f, 1f)
                    val hx = 12f + headRatio * usableWidth
                    drawLine(
                        color = Color(0xFFFFB347),
                        start = Offset(hx, 2f),
                        end = Offset(hx, size.height - 2f),
                        strokeWidth = 3f
                    )
                }

                Slider(
                    value = clampedLocalMs.toFloat(),
                    onValueChange = { onSeekWithinClip(it.toLong()) },
                    valueRange = 0f..clipDurationMs.toFloat(),
                    modifier = Modifier.testTag("keyframe_scrub_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val prevMarker = sortedKeyframes.lastOrNull { it.timeOffsetMs < clampedLocalMs - 140L }
                    val nextMarker = sortedKeyframes.firstOrNull { it.timeOffsetMs > clampedLocalMs + 140L }

                    IconButton(
                        onClick = { prevMarker?.let(onJumpToMarker) },
                        enabled = prevMarker != null,
                        modifier = Modifier.testTag("keyframe_prev_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Marker sebelumnya")
                    }

                    Button(
                        onClick = {
                            onAddOrUpdateMarker(
                                evaluated.scale.toDouble(),
                                evaluated.positionX.toDouble(),
                                evaluated.positionY.toDouble(),
                                evaluated.opacity.toDouble(),
                                selectedEasing
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyanPulse,
                            contentColor = Color(0xFF04131B)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("add_keyframe_button")
                    ) {
                        Icon(Icons.Rounded.AddLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (activeMarker != null) "Perbarui Marker" else "Tambah Marker",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }

                    if (activeMarker != null) {
                        IconButton(
                            onClick = { onDeleteMarker(activeMarker.id) },
                            modifier = Modifier.testTag("delete_active_keyframe_button")
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Hapus marker aktif", tint = CoralRecord)
                        }
                    }

                    IconButton(
                        onClick = { nextMarker?.let(onJumpToMarker) },
                        enabled = nextMarker != null,
                        modifier = Modifier.testTag("keyframe_next_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Marker berikutnya")
                    }
                }
            }
        }

        // Keyframe Properties: Scale, Position X, Position Y, Opacity
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                KeyframeSliderRow(
                    icon = Icons.Rounded.ZoomIn,
                    label = "Skala (Scale)",
                    value = evaluated.scale,
                    valueRange = 0.4f..2.5f,
                    displayValue = "${String.format("%.2f", evaluated.scale)}x",
                    testTag = "keyframe_scale_slider",
                    onValueChange = { v ->
                        onPreviewValues(clampedLocalMs, v.toDouble(), null, null, null, selectedEasing)
                    },
                    onValueChangeFinished = {
                        onCommitKeyframes("Mengatur keyframe skala")
                    }
                )

                KeyframeSliderRow(
                    icon = Icons.Rounded.OpenWith,
                    label = "Posisi Horizontal (X)",
                    value = evaluated.positionX,
                    valueRange = -0.5f..0.5f,
                    displayValue = "${(evaluated.positionX * 100f).roundToInt()}%",
                    testTag = "keyframe_pos_x_slider",
                    onValueChange = { v ->
                        onPreviewValues(clampedLocalMs, null, v.toDouble(), null, null, selectedEasing)
                    },
                    onValueChangeFinished = {
                        onCommitKeyframes("Mengatur keyframe posisi X")
                    }
                )

                KeyframeSliderRow(
                    icon = Icons.Rounded.OpenWith,
                    label = "Posisi Vertikal (Y)",
                    value = evaluated.positionY,
                    valueRange = -0.5f..0.5f,
                    displayValue = "${(evaluated.positionY * 100f).roundToInt()}%",
                    testTag = "keyframe_pos_y_slider",
                    onValueChange = { v ->
                        onPreviewValues(clampedLocalMs, null, null, v.toDouble(), null, selectedEasing)
                    },
                    onValueChangeFinished = {
                        onCommitKeyframes("Mengatur keyframe posisi Y")
                    }
                )

                KeyframeSliderRow(
                    icon = Icons.Rounded.Opacity,
                    label = "Opasitas (Opacity)",
                    value = evaluated.opacity,
                    valueRange = 0.0f..1.0f,
                    displayValue = "${(evaluated.opacity * 100f).roundToInt()}%",
                    testTag = "keyframe_opacity_slider",
                    onValueChange = { v ->
                        onPreviewValues(clampedLocalMs, null, null, null, v.toDouble(), selectedEasing)
                    },
                    onValueChangeFinished = {
                        onCommitKeyframes("Mengatur keyframe opasitas")
                    }
                )
            }
        }

        // Easing Curve Selector
        Text("Kurva Interpolasi (Easing)", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            KeyframeEasingPreset.entries.forEach { preset ->
                FilterChip(
                    selected = selectedEasing == preset.id,
                    onClick = {
                        selectedEasing = preset.id
                        if (activeMarker != null) {
                            onPreviewValues(clampedLocalMs, null, null, null, null, preset.id)
                            onCommitKeyframes("Mengubah kurva easing ${preset.label}")
                        }
                    },
                    label = { Text(preset.label) },
                    modifier = Modifier.testTag("keyframe_easing_${preset.id}")
                )
            }
        }

        // One-Tap Motion Presets
        Text("Preset Animasi Instan", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            KeyframeAnimationProcessor.PRESETS.forEach { preset ->
                OutlinedButton(
                    onClick = { onApplyPreset(preset.id) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("keyframe_preset_${preset.id}")
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = CyanPulse, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(preset.label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Placed Marker Chips
        if (sortedKeyframes.isNotEmpty()) {
            Text("Daftar Marker (${sortedKeyframes.size})", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sortedKeyframes.forEachIndexed { idx, marker ->
                    val isNear = marker.id == activeMarker?.id
                    Surface(
                        color = if (isNear) CyanPulse.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .border(
                                width = 1.dp,
                                color = if (isNear) CyanPulse else MaterialTheme.colorScheme.outline,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onJumpToMarker(marker) }
                            .testTag("keyframe_marker_item_$idx")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Diamond, contentDescription = null, tint = CyanPulse, modifier = Modifier.size(14.dp))
                            Text(
                                text = "${formatMs(marker.timeOffsetMs)} (${String.format("%.1f", marker.scale)}x)",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyframeSliderRow(
    icon: ImageVector,
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    displayValue: String,
    testTag: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(icon, contentDescription = null, tint = CyanPulse, modifier = Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
            Text(displayValue, style = MaterialTheme.typography.labelMedium, color = CyanPulse)
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
