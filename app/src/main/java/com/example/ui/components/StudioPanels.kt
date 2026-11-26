package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NoiseControlOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.NoiseReductionPreset
import com.example.data.model.StabilizerModePreset
import com.example.data.model.TimelineClip
import com.example.data.model.VideoProject
import com.example.data.model.VoiceoverTrack
import com.example.media.ClipMotionProfile
import com.example.media.ColorGradingProcessor
import com.example.media.StudioAudioEngine
import com.example.media.StudioCatalog
import com.example.ui.theme.CoralRecord
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSync
import kotlin.math.roundToInt

@Composable
fun ClipTrimPanel(
    selectedClip: TimelineClip?,
    beatSyncEnabled: Boolean,
    onUpdateClip: (String, (TimelineClip) -> TimelineClip) -> Unit,
    onSplitAtPlayhead: () -> Unit,
    onDeleteClip: () -> Unit,
    onToggleBeatSync: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (selectedClip == null) {
            Text(
                text = "Ketuk klip pada timeline di atas atau tambah media untuk memotong & menyunting.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val totalDur = selectedClip.durationMs.coerceAtLeast(1000L).toFloat()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedClip.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${formatMs(selectedClip.startMs)} – ${formatMs(selectedClip.endMs)} (${selectedClip.mediaType.uppercase()})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = {
                            onUpdateClip(
                                if (selectedClip.muted) "Mengaktifkan audio klip" else "Membisukan audio klip"
                            ) { it.copy(muted = !it.muted) }
                        },
                        modifier = Modifier.testTag("mute_clip_button")
                    ) {
                        Icon(
                            imageVector = if (selectedClip.muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                            contentDescription = "Bisukan atau aktifkan suara klip",
                            tint = if (selectedClip.muted) CoralRecord else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(
                        onClick = onDeleteClip,
                        modifier = Modifier.testTag("delete_clip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Hapus klip",
                            tint = CoralRecord
                        )
                    }
                }
            }

            // Trim In / Trim Out RangeSlider
            Text("Pemotongan Klip (Trim In / Out)", style = MaterialTheme.typography.labelLarge)
            RangeSlider(
                value = selectedClip.startMs.toFloat()..selectedClip.endMs.toFloat().coerceAtLeast(selectedClip.startMs + 300f),
                onValueChange = { range ->
                    val start = range.start.toLong().coerceAtLeast(0L)
                    val end = range.endInclusive.toLong().coerceAtLeast(start + 350L)
                    onUpdateClip("Memangkas durasi klip") { it.copy(startMs = start, endMs = end) }
                },
                valueRange = 0f..totalDur,
                modifier = Modifier.testTag("clip_trim_slider")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSplitAtPlayhead,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("split_clip_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pisah di Playhead", maxLines = 1)
                }

                val hasCutOut = selectedClip.cutEndMs > selectedClip.cutStartMs
                OutlinedButton(
                    onClick = {
                        onUpdateClip(
                            if (hasCutOut) "Mengembalikan segmen terhapus" else "Menghapus segmen tengah klip"
                        ) { clip ->
                            if (hasCutOut) {
                                clip.copy(cutStartMs = 0L, cutEndMs = 0L)
                            } else {
                                val span = (clip.endMs - clip.startMs).coerceAtLeast(1200L)
                                val cs = clip.startMs + (span * 0.35).toLong()
                                val ce = clip.startMs + (span * 0.65).toLong()
                                clip.copy(cutStartMs = cs, cutEndMs = ce)
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("remove_segment_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (hasCutOut) "Pulihkan Bagian" else "Hapus Tengah", maxLines = 1)
                }
            }

            // Speed Quick Control
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Kecepatan Klip", style = MaterialTheme.typography.labelLarge)
                Text(
                    com.example.media.ClipSpeedProcessor.formatMultiplier(selectedClip.speed),
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Slider(
                value = selectedClip.speed.toFloat().coerceIn(0.25f, 4.0f),
                onValueChange = { spd ->
                    val rounded = ((spd * 20).toInt() / 20.0).coerceIn(0.25, 4.0)
                    onUpdateClip("Mengubah kecepatan ${com.example.media.ClipSpeedProcessor.formatMultiplier(rounded)}") {
                        it.copy(speed = rounded)
                    }
                },
                valueRange = 0.25f..4.0f,
                modifier = Modifier.testTag("clip_speed_slider")
            )
        }

        // Auto Beat-Sync Toggle for Photo-to-Video & Clips
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(14.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Sinkronisasi Musik Otomatis", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Potongan foto & transisi otomatis mengikuti ketukan BPM musik.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = beatSyncEnabled,
                    onCheckedChange = onToggleBeatSync,
                    modifier = Modifier.testTag("beat_sync_switch")
                )
            }
        }
    }
}

@Composable
fun ColorGradingPanel(
    project: VideoProject,
    selectedClip: TimelineClip?,
    onSelectClip: (String) -> Unit,
    onPreviewGrading: (brightness: Double?, contrast: Double?, saturation: Double?) -> Unit,
    onCommitGrading: (String) -> Unit,
    onSelectClipFilter: (String) -> Unit,
    onResetClipGrading: () -> Unit,
    onApplyGradingToAll: () -> Unit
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
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Tambahkan atau pilih klip pada timeline di atas untuk mengatur kecerahan, kontras, saturasi, dan filter warna.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return
        }

        // Quick Clip Switcher when project has multiple clips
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
                        modifier = Modifier.testTag("grading_clip_chip_${clip.id}")
                    )
                }
            }
        }

        val effectiveFilter = ColorGradingProcessor.resolveEffectiveFilter(
            projectFilter = project.colorFilter,
            clipFilter = selectedClip.colorFilter
        )
        val filterLabel = if (selectedClip.colorFilter == "inherit") {
            "Ikuti Proyek (${StudioCatalog.colorFilters.find { it.id == effectiveFilter }?.label ?: "Original"})"
        } else {
            StudioCatalog.colorFilters.find { it.id == selectedClip.colorFilter }?.label ?: "Original"
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Color Grading: ${selectedClip.title}",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Filter aktif: $filterLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            OutlinedButton(
                onClick = onResetClipGrading,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .height(38.dp)
                    .testTag("reset_color_grading_button")
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reset", style = MaterialTheme.typography.labelLarge)
            }
        }

        // Sliders Card: Brightness, Contrast, Saturation
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GradingSliderRow(
                    icon = Icons.Rounded.Brightness6,
                    label = "Kecerahan (Brightness)",
                    value = selectedClip.brightness.toFloat(),
                    valueRange = -0.5f..0.5f,
                    displayValue = formatSignedPercent(selectedClip.brightness),
                    sliderTag = "brightness_slider",
                    onValueChange = { next ->
                        onPreviewGrading(next.toDouble(), null, null)
                    },
                    onValueChangeFinished = {
                        onCommitGrading("Mengatur kecerahan klip ${formatSignedPercent(selectedClip.brightness)}")
                    },
                    onResetSingle = {
                        onPreviewGrading(0.0, null, null)
                        onCommitGrading("Mereset kecerahan klip")
                    }
                )

                GradingSliderRow(
                    icon = Icons.Rounded.Contrast,
                    label = "Kontras (Contrast)",
                    value = selectedClip.contrast.toFloat(),
                    valueRange = -0.5f..0.8f,
                    displayValue = formatSignedPercent(selectedClip.contrast),
                    sliderTag = "contrast_slider",
                    onValueChange = { next ->
                        onPreviewGrading(null, next.toDouble(), null)
                    },
                    onValueChangeFinished = {
                        onCommitGrading("Mengatur kontras klip ${formatSignedPercent(selectedClip.contrast)}")
                    },
                    onResetSingle = {
                        onPreviewGrading(null, 0.0, null)
                        onCommitGrading("Mereset kontras klip")
                    }
                )

                GradingSliderRow(
                    icon = Icons.Rounded.Palette,
                    label = "Saturasi (Saturation)",
                    value = selectedClip.saturation.toFloat(),
                    valueRange = -1.0f..1.0f,
                    displayValue = formatSignedPercent(selectedClip.saturation),
                    sliderTag = "saturation_slider",
                    onValueChange = { next ->
                        onPreviewGrading(null, null, next.toDouble())
                    },
                    onValueChangeFinished = {
                        onCommitGrading("Mengatur saturasi klip ${formatSignedPercent(selectedClip.saturation)}")
                    },
                    onResetSingle = {
                        onPreviewGrading(null, null, 0.0)
                        onCommitGrading("Mereset saturasi klip")
                    }
                )
            }
        }

        // Per-Clip Filter Swatches
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Filter Warna Klip", style = MaterialTheme.typography.titleMedium)
            if (project.clips.size > 1) {
                OutlinedButton(
                    onClick = onApplyGradingToAll,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(36.dp)
                        .testTag("apply_grading_all_button")
                ) {
                    Icon(Icons.Rounded.DoneAll, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Samakan Semua Klip", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Inherit project filter card
            val inheritSelected = selectedClip.colorFilter == "inherit"
            Surface(
                color = if (inheritSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .width(96.dp)
                    .border(
                        width = if (inheritSelected) 2.dp else 1.dp,
                        color = if (inheritSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable { onSelectClipFilter("inherit") }
                    .testTag("clip_filter_inherit")
            ) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = "Ikuti Proyek",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            StudioCatalog.colorFilters.forEach { filter ->
                val isSelected = selectedClip.colorFilter == filter.id
                Surface(
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .width(96.dp)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { onSelectClipFilter(filter.id) }
                        .testTag("clip_filter_${filter.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            Color(filter.accentHex),
                                            Color(filter.secondaryHex)
                                        )
                                    )
                                )
                        )
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GradingSliderRow(
    icon: ImageVector,
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    displayValue: String,
    sliderTag: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    onResetSingle: () -> Unit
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
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.clickable(onClick = onResetSingle)
            ) {
                Text(
                    text = displayValue,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (displayValue == "0") {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            modifier = Modifier.testTag(sliderTag)
        )
    }
}

private fun formatSignedPercent(raw: Double): String {
    val pct = (raw * 100.0).roundToInt()
    return when {
        pct > 0 -> "+$pct"
        else -> pct.toString()
    }
}

@Composable
fun StabilizerPanel(
    project: VideoProject,
    selectedClip: TimelineClip?,
    motionProfile: ClipMotionProfile?,
    analysisProgress: Int?,
    bypassPreview: Boolean,
    onSelectClip: (String) -> Unit,
    onAnalyzeAndStabilize: () -> Unit,
    onToggleClipStabilizer: (Boolean) -> Unit,
    onSelectMode: (StabilizerModePreset) -> Unit,
    onPreviewTuning: (smoothness: Double?, cropMargin: Double?) -> Unit,
    onCommitTuning: (String) -> Unit,
    onToggleBypassPreview: () -> Unit,
    onApplyToAllVideos: () -> Unit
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
                    Icon(
                        imageVector = Icons.Rounded.Vibration,
                        contentDescription = null,
                        tint = EmeraldSync
                    )
                    Text(
                        text = "Tambahkan rekaman video di timeline untuk menganalisis guncangan kamera dan menstabilkan gerakan secara otomatis.",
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
                        modifier = Modifier.testTag("stabilizer_clip_chip_${clip.id}")
                    )
                }
            }
        }

        val isActive = selectedClip.isStabilizationActive(project.stabilizerEnabled)
        val isAnalyzing = analysisProgress != null

        // Hero Stabilizer Control + Analyze Footage CTA
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isActive) {
                    EmeraldSync.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ),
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Stabilizer Video: ${selectedClip.title}",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val activeMode = StabilizerModePreset.entries
                            .find { it.id == selectedClip.stabilizerMode }?.label ?: "Handheld Halus"
                        Text(
                            text = if (isActive) "Aktif ($activeMode)" else "Nonaktif — guncangan belum diredam",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isActive) EmeraldSync else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isActive,
                        onCheckedChange = onToggleClipStabilizer,
                        modifier = Modifier.testTag("stabilizer_clip_switch")
                    )
                }

                if (isAnalyzing) {
                    val pct = (analysisProgress ?: 0).coerceIn(0, 100)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Menganalisis vektor guncangan frame... $pct%",
                            style = MaterialTheme.typography.labelMedium,
                            color = EmeraldSync
                        )
                        LinearProgressIndicator(
                            progress = { pct / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = EmeraldSync
                        )
                    }
                }

                Button(
                    onClick = onAnalyzeAndStabilize,
                    enabled = !isAnalyzing,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldSync,
                        contentColor = Color(0xFF06130E)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("analyze_stabilize_button")
                ) {
                    Icon(Icons.Rounded.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (motionProfile != null) {
                            "Analisis Ulang & Perhalus Klip"
                        } else {
                            "Analisis & Stabilkan Rekaman"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                // Motion Trajectory Graph & Metrics
                if (isActive || motionProfile != null) {
                    val reductionPct = motionProfile?.reductionPercent
                        ?: selectedClip.shakeReductionPercent.takeIf { it > 0 }
                        ?: (selectedClip.stabilizerSmoothness * 85).roundToInt()
                    val cropPct = (selectedClip.stabilizerCropMargin * 100).roundToInt()
                    val frameCount = motionProfile?.samples?.size ?: 16

                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Kurva Stabilitas Kamera",
                                    style = MaterialTheme.typography.labelMedium
                                )
                                Text(
                                    text = if (motionProfile?.analyzedRealFrames == true) "Frame Terukur" else "Profil Adaptif",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyanPulse
                                )
                            }

                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                val rawSeries = motionProfile?.samples?.map { it.rawDx }
                                    ?: List(16) { i ->
                                        kotlin.math.sin(i * 1.3f) * 0.028f + kotlin.math.cos(i * 2.1f) * 0.015f
                                    }
                                val stabilizedSeries = motionProfile?.samples?.map { it.rawDx + it.corrDx }
                                    ?: rawSeries.mapIndexed { i, v ->
                                        val smoothRatio = (1.0 - selectedClip.stabilizerSmoothness * 0.82).toFloat()
                                        v * smoothRatio + kotlin.math.sin(i * 0.4f) * 0.002f
                                    }

                                val midY = size.height / 2f
                                val maxAbs = rawSeries.maxOfOrNull { kotlin.math.abs(it) }?.coerceAtLeast(0.015f) ?: 0.03f
                                val scaleY = (size.height * 0.4f) / maxAbs
                                val stepX = size.width / (rawSeries.size - 1).coerceAtLeast(1)

                                val rawPath = Path()
                                val smoothPath = Path()
                                rawSeries.forEachIndexed { idx, value ->
                                    val x = idx * stepX
                                    val y = (midY - value * scaleY).coerceIn(2f, size.height - 2f)
                                    if (idx == 0) rawPath.moveTo(x, y) else rawPath.lineTo(x, y)
                                }
                                stabilizedSeries.forEachIndexed { idx, value ->
                                    val x = idx * stepX
                                    val y = (midY - value * scaleY).coerceIn(2f, size.height - 2f)
                                    if (idx == 0) smoothPath.moveTo(x, y) else smoothPath.lineTo(x, y)
                                }

                                drawPath(
                                    path = rawPath,
                                    color = CoralRecord.copy(alpha = 0.65f),
                                    style = Stroke(width = 3f, cap = StrokeCap.Round)
                                )
                                drawPath(
                                    path = smoothPath,
                                    color = EmeraldSync,
                                    style = Stroke(width = 4.5f, cap = StrokeCap.Round)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Redaman: -$reductionPct%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldSync
                                )
                                Text(
                                    text = "Crop Tepi: $cropPct%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "$frameCount Sampel",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyanPulse
                                )
                            }
                        }
                    }
                }
            }
        }

        // Mode Presets
        Text("Mode Stabilisasi", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StabilizerModePreset.entries.forEach { mode ->
                FilterChip(
                    selected = selectedClip.stabilizerMode == mode.id && isActive,
                    onClick = { onSelectMode(mode) },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("stabilizer_mode_${mode.id}")
                )
            }
        }
        val currentModeDesc = StabilizerModePreset.entries
            .find { it.id == selectedClip.stabilizerMode }?.description
            ?: StabilizerModePreset.STANDARD.description
        Text(
            text = currentModeDesc,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Precision Sliders: Smoothness & Overscan Crop Margin
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Kehalusan Gerakan (Smoothness)", style = MaterialTheme.typography.labelLarge)
                    Text("${(selectedClip.stabilizerSmoothness * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = EmeraldSync)
                }
                Slider(
                    value = selectedClip.stabilizerSmoothness.toFloat().coerceIn(0.2f, 1.0f),
                    onValueChange = { onPreviewTuning(it.toDouble(), null) },
                    onValueChangeFinished = { onCommitTuning("Mengatur kehalusan stabilizer") },
                    valueRange = 0.2f..1.0f,
                    modifier = Modifier.testTag("stabilizer_smoothness_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Zoom Crop Anti-Tepi Hitam", style = MaterialTheme.typography.labelLarge)
                    Text("${(selectedClip.stabilizerCropMargin * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = CyanPulse)
                }
                Slider(
                    value = selectedClip.stabilizerCropMargin.toFloat().coerceIn(0.04f, 0.22f),
                    onValueChange = { onPreviewTuning(null, it.toDouble()) },
                    onValueChangeFinished = { onCommitTuning("Mengatur batas crop stabilizer") },
                    valueRange = 0.04f..0.22f,
                    modifier = Modifier.testTag("stabilizer_crop_slider")
                )
            }
        }

        // Compare Original vs Stabilized + Apply to All Video Clips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onToggleBypassPreview,
                enabled = isActive,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .testTag("stabilizer_compare_button")
            ) {
                Icon(Icons.Rounded.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (bypassPreview) "Lihat Hasil Stabil" else "Bandingkan Asli", maxLines = 1)
            }

            if (project.clips.count { it.mediaType == "video" } > 1) {
                OutlinedButton(
                    onClick = onApplyToAllVideos,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("stabilizer_apply_all_button")
                ) {
                    Icon(Icons.Rounded.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Semua Video", maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun VoiceoverPanel(
    isRecording: Boolean,
    liveAmplitude: Float,
    recordingDurationMs: Long,
    liveWaveform: List<Double>,
    hardwareNoiseSuppressorAvailable: Boolean,
    selectedPreset: NoiseReductionPreset,
    playheadMs: Long,
    voiceovers: List<VoiceoverTrack>,
    auditioningId: String?,
    onSelectPreset: (NoiseReductionPreset) -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onAuditionTrack: (VoiceoverTrack) -> Unit,
    onNudgeTrackOffset: (VoiceoverTrack, Long) -> Unit,
    onUpdateGain: (VoiceoverTrack, Double) -> Unit,
    onDeleteTrack: (String) -> Unit
) {
    val context = LocalContext.current
    var micPermissionDenied by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micPermissionDenied = false
            onStartRecording()
        } else {
            micPermissionDenied = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Noise Reduction Header & Hardware Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Filter Peredam Bising (Noise Reduction)", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (hardwareNoiseSuppressorAvailable) {
                        "NoiseSuppressor Perangkat Keras + Filter DSP Aktif"
                    } else {
                        "Filter DSP High-Pass 85Hz & Adaptive Gate Aktif"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldSync
                )
            }
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary
            )
        }

        // Noise Reduction Preset Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NoiseReductionPreset.entries.forEach { preset ->
                FilterChip(
                    selected = selectedPreset == preset,
                    onClick = { if (!isRecording) onSelectPreset(preset) },
                    label = { Text(preset.label) },
                    modifier = Modifier.testTag("noise_preset_${preset.id}")
                )
            }
        }

        Text(
            text = selectedPreset.description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Live Recorder Card + Real-time Waveform Meter
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isRecording) {
                    CoralRecord.copy(alpha = 0.14f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ),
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (isRecording) CoralRecord else MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                        Text(
                            text = if (isRecording) {
                                "Merekam pada ${formatMs(playheadMs)}"
                            } else {
                                "Siap rekam di posisi ${formatMs(playheadMs)}"
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Text(
                        text = formatMs(recordingDurationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isRecording) CoralRecord else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Live Audio Waveform Canvas
                val barColor = if (isRecording) CoralRecord else CyanPulse
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                ) {
                    val bars = if (liveWaveform.isNotEmpty()) liveWaveform else List(36) { 0.12 }
                    val spacing = size.width / bars.size.coerceAtLeast(1)
                    val barW = (spacing * 0.58f).coerceAtLeast(3f)
                    val centerY = size.height / 2f
                    bars.forEachIndexed { idx, amp ->
                        val h = (amp.toFloat() * size.height * (0.5f + liveAmplitude * 0.5f))
                            .coerceIn(6f, size.height)
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(idx * spacing, centerY - h / 2f),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                    }
                }

                if (micPermissionDenied) {
                    Text(
                        text = "Izin mikrofon diperlukan untuk merekam narasi langsung ke timeline. Izinkan akses mikrofon di pengaturan atau ketuk tombol lagi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CoralRecord
                    )
                }

                val btnColor by animateColorAsState(
                    targetValue = if (isRecording) CoralRecord else MaterialTheme.colorScheme.primary,
                    label = "mic_btn_color"
                )
                Button(
                    onClick = {
                        if (isRecording) {
                            onStopRecording()
                        } else {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                micPermissionDenied = false
                                onStartRecording()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("record_voiceover_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = btnColor,
                        contentColor = if (isRecording) Color.White else MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isRecording) "Hentikan & Simpan ke Timeline" else "Rekam Narasi Voiceover",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }

        // Recorded Voiceover Tracks on Timeline
        if (voiceovers.isNotEmpty()) {
            Text(
                text = "Trek Voiceover (${voiceovers.size})",
                style = MaterialTheme.typography.titleMedium
            )
            voiceovers.forEach { vo ->
                val isPlayingVo = auditioningId == vo.id
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(vo.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Mulai: ${formatMs(vo.timelineOffsetMs)} • Durasi: ${formatMs(vo.durationMs)} • Filter: ${vo.noiseReductionLevel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Row {
                                IconButton(
                                    onClick = { onAuditionTrack(vo) },
                                    modifier = Modifier.testTag("play_vo_${vo.id}")
                                ) {
                                    Icon(
                                        imageVector = if (isPlayingVo) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                        contentDescription = "Putar narasi voiceover",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteTrack(vo.id) },
                                    modifier = Modifier.testTag("delete_vo_${vo.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Hapus voiceover",
                                        tint = CoralRecord
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onNudgeTrackOffset(vo, -500L) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Text("-0.5s", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { onNudgeTrackOffset(vo, 500L) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Text("+0.5s", style = MaterialTheme.typography.labelMedium)
                            }
                            Text(
                                text = "Vol ${(vo.gain * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                            Slider(
                                value = vo.gain.toFloat(),
                                onValueChange = { g -> onUpdateGain(vo, g.toDouble()) },
                                valueRange = 0.2f..1.5f,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EffectsFilterPanel(
    project: VideoProject,
    onSelectFilter: (String) -> Unit,
    onSelectCinemaFx: (String) -> Unit,
    onSelectTransition: (String) -> Unit,
    onToggleStabilizer: (Boolean) -> Unit,
    onStabilizerStrength: (Double) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Video Stabilizer
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Video Stabilizer Pro", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Redam guncangan kamera secara halus dengan kompensasi overscan.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = project.stabilizerEnabled,
                        onCheckedChange = onToggleStabilizer,
                        modifier = Modifier.testTag("stabilizer_switch")
                    )
                }
                if (project.stabilizerEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Kekuatan Stabilizer", style = MaterialTheme.typography.labelLarge)
                        Text("${(project.stabilizerStrength * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                    }
                    Slider(
                        value = project.stabilizerStrength.toFloat(),
                        onValueChange = { onStabilizerStrength(it.toDouble()) },
                        valueRange = 0.2f..1.0f,
                        modifier = Modifier.testTag("stabilizer_strength_slider")
                    )
                }
            }
        }

        // Trendy Color Grading Filters
        Text("Filter Warna Trendi", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StudioCatalog.colorFilters.forEach { filter ->
                FilterChip(
                    selected = project.colorFilter == filter.id,
                    onClick = { onSelectFilter(filter.id) },
                    label = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(Color(filter.accentHex))
                            )
                            Text(filter.label)
                        }
                    },
                    modifier = Modifier.testTag("filter_${filter.id}")
                )
            }
        }

        // Cinema Layar Lebar FX
        Text("Efek Film Layar Lebar", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StudioCatalog.cinemaEffects.forEach { fx ->
                FilterChip(
                    selected = project.cinemaEffect == fx.id,
                    onClick = { onSelectCinemaFx(fx.id) },
                    label = { Text(fx.label) },
                    modifier = Modifier.testTag("cinema_fx_${fx.id}")
                )
            }
        }

        // Smooth Transitions
        Text("Transisi Halus Antar Klip", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StudioCatalog.transitions.forEach { tr ->
                FilterChip(
                    selected = project.transitionStyle == tr.id,
                    onClick = { onSelectTransition(tr.id) },
                    label = { Text(tr.label) },
                    modifier = Modifier.testTag("transition_${tr.id}")
                )
            }
        }
    }
}

@Composable
fun AudioLibraryPanel(
    selectedTrackId: String,
    musicVolume: Double,
    auditioningId: String?,
    onSelectTrack: (String) -> Unit,
    onAuditionPreset: (String) -> Unit,
    onVolumeChange: (Double) -> Unit,
    onPickDeviceAudio: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Musik Latar & Efek Suara (SFX)", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                onClick = onPickDeviceAudio,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(38.dp)
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("File Audio", style = MaterialTheme.typography.labelLarge)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Volume Latar Musik", style = MaterialTheme.typography.labelLarge)
            Text("${(musicVolume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = musicVolume.toFloat(),
            onValueChange = { onVolumeChange(it.toDouble()) },
            valueRange = 0f..1f
        )

        StudioAudioEngine.BUILT_IN_AUDIO_PRESETS.forEach { preset ->
            val selected = selectedTrackId == preset.id
            val isPlaying = auditioningId == preset.id
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectTrack(preset.id) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                        )
                        Column {
                            Text(preset.title, style = MaterialTheme.typography.titleMedium)
                            val bpmText = if (preset.bpm > 0) "${preset.bpm} BPM • " else ""
                            Text(
                                "${preset.category} • $bpmText${preset.durationLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (preset.id != "none") {
                        IconButton(
                            onClick = { onAuditionPreset(preset.id) },
                            modifier = Modifier.testTag("audition_${preset.id}")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = "Pratinjau audio ${preset.title}",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WatermarkTemplatePanel(
    project: VideoProject,
    onToggleWatermark: (Boolean) -> Unit,
    onWatermarkTextChange: (String) -> Unit,
    onWatermarkPositionChange: (String) -> Unit,
    onApplyTemplate: (com.example.data.model.StudioTemplate) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(16.dp)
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Watermark Kustom", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (project.watermarkEnabled) "Aktif di pratinjau & hasil ekspor" else "Dihapus (Ekspor bersih tanpa watermark)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = project.watermarkEnabled,
                        onCheckedChange = onToggleWatermark,
                        modifier = Modifier.testTag("watermark_switch")
                    )
                }

                if (project.watermarkEnabled) {
                    OutlinedTextField(
                        value = project.watermarkText,
                        onValueChange = { onWatermarkTextChange(it.take(60)) },
                        label = { Text("Teks Watermark / Brand Anda") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("watermark_text_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "bottom_right" to "Kanan Bawah",
                            "top_left" to "Kiri Atas",
                            "center" to "Tengah"
                        ).forEach { (posId, posLabel) ->
                            FilterChip(
                                selected = project.watermarkPosition == posId,
                                onClick = { onWatermarkPositionChange(posId) },
                                label = { Text(posLabel) }
                            )
                        }
                    }
                }
            }
        }

        Text("Ganti Template Cepat (Video / Foto → Video)", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StudioCatalog.templates.forEach { tpl ->
                FilterChip(
                    selected = project.templateId == tpl.id,
                    onClick = { onApplyTemplate(tpl) },
                    label = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(14.dp))
                            Text(tpl.name)
                        }
                    }
                )
            }
        }
    }
}

fun formatMs(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSec = safe / 1000L
    val min = totalSec / 60L
    val sec = totalSec % 60L
    val tenths = (safe % 1000L) / 100L
    return String.format("%02d:%02d.%d", min, sec, tenths)
}
