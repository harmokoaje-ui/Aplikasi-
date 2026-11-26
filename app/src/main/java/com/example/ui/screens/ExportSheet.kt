package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.example.data.model.VideoProject
import com.example.media.ExportState
import com.example.media.StudioCatalog
import com.example.media.VideoExportEngine
import com.example.ui.theme.CoralRecord
import com.example.ui.theme.EmeraldSync

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBottomSheet(
    project: VideoProject,
    exportState: ExportState,
    exportEngine: VideoExportEngine,
    onSelectResolution: (String) -> Unit,
    onStartExport: (Boolean) -> Unit,
    onCancelExport: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var useHevc by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = {
            if (exportState !is ExportState.Exporting) {
                exportEngine.resetState()
                onDismiss()
            }
        },
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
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
                    Icon(Icons.Rounded.Hd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Ekspor Resolusi Tinggi & Bagikan", style = MaterialTheme.typography.titleLarge)
                }
                if (exportState !is ExportState.Exporting) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Tutup panel ekspor")
                    }
                }
            }

            // Resolution Selector (4K, 1080p, 720p)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioCatalog.resolutions.forEach { res ->
                    FilterChip(
                        selected = project.exportResolution == res.id,
                        onClick = { if (exportState !is ExportState.Exporting) onSelectResolution(res.id) },
                        label = { Text(res.badge) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_res_${res.id}")
                    )
                }
            }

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
                        Text("Codec H.265 / HEVC 4K", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Ukuran berkas lebih efisien untuk video 4K jernih.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = useHevc,
                        onCheckedChange = { useHevc = it },
                        enabled = exportState !is ExportState.Exporting
                    )
                }
            }

            when (exportState) {
                is ExportState.Idle -> {
                    Button(
                        onClick = { onStartExport(useHevc) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("start_export_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Ekspor Video ${project.exportResolution} Sekarang", style = MaterialTheme.typography.titleMedium)
                    }
                }
                is ExportState.Exporting -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(exportState.statusLabel, style = MaterialTheme.typography.titleMedium)
                        LinearProgressIndicator(
                            progress = { (exportState.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                        )
                        OutlinedButton(
                            onClick = onCancelExport,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Batalkan Ekspor", color = CoralRecord)
                        }
                    }
                }
                is ExportState.Completed -> {
                    Surface(
                        color = EmeraldSync.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldSync)
                            Column {
                                Text(
                                    "Ekspor ${exportState.resolution} Berhasil!",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = EmeraldSync
                                )
                                Text(
                                    "${exportState.outputFile.name} • ${exportState.fileSizeKb} KB",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }

                    Text("Bagikan Langsung ke Media Sosial", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SocialShareButton(
                            label = "TikTok",
                            containerColor = Color(0xFF111827),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                context.startActivity(exportEngine.buildShareIntent(exportState.contentUri, "tiktok"))
                            }
                        )
                        SocialShareButton(
                            label = "Reels",
                            containerColor = Color(0xFFC13584),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                context.startActivity(exportEngine.buildShareIntent(exportState.contentUri, "instagram"))
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SocialShareButton(
                            label = "YouTube",
                            containerColor = Color(0xFFDC2626),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                context.startActivity(exportEngine.buildShareIntent(exportState.contentUri, "youtube"))
                            }
                        )
                        SocialShareButton(
                            label = "WhatsApp",
                            containerColor = Color(0xFF16A34A),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                context.startActivity(exportEngine.buildShareIntent(exportState.contentUri, "whatsapp"))
                            }
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            context.startActivity(exportEngine.buildShareIntent(exportState.contentUri, "all"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Bagikan ke Aplikasi Lainnya")
                    }
                }
                is ExportState.Failed -> {
                    Surface(
                        color = CoralRecord.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = exportState.errorMessage,
                            color = CoralRecord,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                    Button(
                        onClick = { onStartExport(useHevc) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Coba Ekspor Lagi")
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialShareButton(
    label: String,
    containerColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(46.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = containerColor, contentColor = Color.White)
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}
