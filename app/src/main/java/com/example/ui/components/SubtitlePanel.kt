package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.SubtitleCue
import com.example.data.model.SubtitleStylePreset
import com.example.data.model.TimelineClip
import com.example.data.model.VideoProject
import com.example.media.SubtitleTranscriptionEngine
import com.example.ui.theme.CoralRecord

private val SubtitlePurple = Color(0xFFA855F7)

@Composable
fun SubtitlePanel(
    project: VideoProject,
    selectedClip: TimelineClip?,
    localOffsetMs: Long,
    analysisProgress: Int?,
    isDictating: Boolean,
    partialTranscript: String,
    onSelectClip: (String) -> Unit,
    onAutoGenerateSubtitles: (languageTag: String, stylePreset: String) -> Unit,
    onStartLiveDictation: (languageTag: String, stylePreset: String) -> Unit,
    onStopLiveDictation: () -> Unit,
    onAutoSyncScript: (scriptText: String, languageTag: String, stylePreset: String) -> Unit,
    onAddManualCue: (text: String, stylePreset: String, languageTag: String) -> Unit,
    onUpdateCue: (cueId: String, newText: String?, startDeltaMs: Long, endDeltaMs: Long) -> Unit,
    onDeleteCue: (String) -> Unit,
    onChangeSubtitleStyle: (String) -> Unit,
    onClearSubtitles: () -> Unit,
    onJumpToCue: (SubtitleCue) -> Unit
) {
    val context = LocalContext.current
    var selectedLanguage by remember { mutableStateOf("id-ID") }
    var selectedStyle by remember(selectedClip?.id) {
        mutableStateOf(selectedClip?.subtitles?.firstOrNull()?.stylePreset ?: SubtitleStylePreset.CINEMA_BOTTOM.id)
    }
    var quickCueText by remember { mutableStateOf("") }
    var scriptInputText by remember { mutableStateOf("") }
    var showScriptDialog by remember { mutableStateOf(false) }
    var editingCue by remember { mutableStateOf<SubtitleCue?>(null) }
    var editingText by remember { mutableStateOf("") }
    var micDenied by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micDenied = false
            onStartLiveDictation(selectedLanguage, selectedStyle)
        } else {
            micDenied = true
        }
    }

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
                    Icon(Icons.Rounded.ClosedCaption, contentDescription = null, tint = SubtitlePurple)
                    Text(
                        text = "Tambahkan atau pilih klip video pada timeline untuk mentranskrip audio menjadi subtitle otomatis.",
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
                        modifier = Modifier.testTag("subtitle_clip_chip_${clip.id}")
                    )
                }
            }
        }

        // Language Selection Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Subtitle Otomatis: ${selectedClip.title}",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Speech-to-Text & sinkronisasi timeline (${selectedClip.subtitles.size} baris)",
                    style = MaterialTheme.typography.labelMedium,
                    color = SubtitlePurple
                )
            }
            if (selectedClip.subtitles.isNotEmpty()) {
                OutlinedButton(
                    onClick = onClearSubtitles,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(38.dp)
                        .testTag("clear_subtitles_button")
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Hapus", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SubtitleTranscriptionEngine.SUPPORTED_LANGUAGES.forEach { lang ->
                FilterChip(
                    selected = selectedLanguage == lang.tag,
                    onClick = { selectedLanguage = lang.tag },
                    label = { Text("${lang.shortLabel} • ${lang.label}") },
                    modifier = Modifier.testTag("subtitle_lang_${lang.tag}")
                )
            }
        }

        // Hero Speech-to-Text Transcription & Live Dictation Card
        val isAnalyzing = analysisProgress != null
        Card(
            colors = CardDefaults.cardColors(
                containerColor = SubtitlePurple.copy(alpha = if (isDictating || isAnalyzing) 0.16f else 0.10f)
            ),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isAnalyzing) {
                    val pct = (analysisProgress ?: 0).coerceIn(0, 100)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Mengekstrak audio & menyinkronkan ucapan... $pct%",
                            style = MaterialTheme.typography.labelMedium,
                            color = SubtitlePurple
                        )
                        LinearProgressIndicator(
                            progress = { pct / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = SubtitlePurple
                        )
                    }
                }

                Button(
                    onClick = { onAutoGenerateSubtitles(selectedLanguage, selectedStyle) },
                    enabled = !isAnalyzing && !isDictating,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubtitlePurple,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("auto_generate_subtitles_button")
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Auto Transkrip Audio Klip", style = MaterialTheme.typography.titleMedium)
                }

                if (isDictating && partialTranscript.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Mendengar: \"$partialTranscript\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SubtitlePurple,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (micDenied) {
                    Text(
                        text = "Izin mikrofon diperlukan untuk dikte subtitle langsung.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CoralRecord
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (isDictating) {
                                onStopLiveDictation()
                            } else {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    micDenied = false
                                    onStartLiveDictation(selectedLanguage, selectedStyle)
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        },
                        enabled = !isAnalyzing,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("dictate_subtitle_button")
                    ) {
                        Icon(
                            imageVector = if (isDictating) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = if (isDictating) CoralRecord else SubtitlePurple,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isDictating) "Selesai Dikte" else "Diktekan Live",
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = { showScriptDialog = true },
                        enabled = !isAnalyzing && !isDictating,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("sync_script_button")
                    ) {
                        Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sinkron Naskah", maxLines = 1)
                    }
                }
            }
        }

        // Subtitle Style Presets
        Text("Gaya Tampilan Subtitle", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SubtitleStylePreset.entries.forEach { preset ->
                FilterChip(
                    selected = selectedStyle == preset.id,
                    onClick = {
                        selectedStyle = preset.id
                        if (selectedClip.subtitles.isNotEmpty()) {
                            onChangeSubtitleStyle(preset.id)
                        }
                    },
                    label = { Text(preset.label) },
                    modifier = Modifier.testTag("subtitle_style_${preset.id}")
                )
            }
        }

        // Quick Add Cue at Current Playhead
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = quickCueText,
                onValueChange = { quickCueText = it.take(160) },
                label = { Text("Teks di ${formatMs(localOffsetMs)}") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("quick_subtitle_input")
            )
            Button(
                onClick = {
                    onAddManualCue(quickCueText, selectedStyle, selectedLanguage)
                    quickCueText = ""
                },
                enabled = quickCueText.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(52.dp)
                    .testTag("add_manual_subtitle_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Tambah baris subtitle")
            }
        }

        // Synced Subtitle Cue Cards
        if (selectedClip.subtitles.isNotEmpty()) {
            Text("Daftar Subtitle Tersinkron (${selectedClip.subtitles.size})", style = MaterialTheme.typography.titleMedium)
            selectedClip.subtitles.sortedBy { it.startMs }.forEach { cue ->
                val isAtPlayhead = localOffsetMs in cue.startMs..cue.endMs
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isAtPlayhead) {
                            SubtitlePurple.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isAtPlayhead) {
                                Modifier.border(1.dp, SubtitlePurple, RoundedCornerShape(14.dp))
                            } else Modifier
                        )
                        .clickable { onJumpToCue(cue) }
                        .testTag("subtitle_cue_card_${cue.id}")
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
                                Text(
                                    text = "${formatMs(cue.startMs)} → ${formatMs(cue.endMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SubtitlePurple
                                )
                                Text(
                                    text = cue.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row {
                                IconButton(
                                    onClick = {
                                        editingCue = cue
                                        editingText = cue.text
                                    },
                                    modifier = Modifier.testTag("edit_subtitle_${cue.id}")
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Sunting teks subtitle")
                                }
                                IconButton(
                                    onClick = { onDeleteCue(cue.id) },
                                    modifier = Modifier.testTag("delete_subtitle_${cue.id}")
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Hapus subtitle", tint = CoralRecord)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onUpdateCue(cue.id, null, -200L, -200L) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("-0.2s", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = { onUpdateCue(cue.id, null, 200L, 200L) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("+0.2s", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = { onUpdateCue(cue.id, null, 0L, 400L) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("Durasi +0.4s", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showScriptDialog) {
        AlertDialog(
            onDismissRequest = { showScriptDialog = false },
            title = { Text("Sinkronkan Naskah Otomatis") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Tempel naskah atau transkrip narasi. Sistem akan membagi kalimat dan menyinkronkannya ke durasi klip.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = scriptInputText,
                        onValueChange = { scriptInputText = it.take(800) },
                        label = { Text("Teks naskah video") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("script_sync_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAutoSyncScript(scriptInputText, selectedLanguage, selectedStyle)
                        showScriptDialog = false
                    },
                    enabled = scriptInputText.isNotBlank()
                ) {
                    Text("Sinkronkan")
                }
            },
            dismissButton = {
                TextButton(onClick = { showScriptDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }

    editingCue?.let { cue ->
        AlertDialog(
            onDismissRequest = { editingCue = null },
            title = { Text("Sunting Teks Subtitle") },
            text = {
                OutlinedTextField(
                    value = editingText,
                    onValueChange = { editingText = it.take(200) },
                    label = { Text("Teks subtitle (${formatMs(cue.startMs)})") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editingText.isNotBlank()) {
                            onUpdateCue(cue.id, editingText.trim(), 0L, 0L)
                        }
                        editingCue = null
                    }
                ) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingCue = null }) {
                    Text("Batal")
                }
            }
        )
    }
}
