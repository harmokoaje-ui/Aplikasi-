package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BrandingWatermark
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.example.auth.launchInteractiveGoogleSignIn
import com.example.ui.components.AudioLibraryPanel
import com.example.ui.components.ClipTrimPanel
import com.example.ui.components.ColorGradingPanel
import com.example.ui.components.EffectsFilterPanel
import com.example.ui.components.KeyframePanel
import com.example.ui.components.MultiTrackTimelineDeck
import com.example.ui.components.SpeedPanel
import com.example.ui.components.StabilizerPanel
import com.example.ui.components.StudioPreviewStage
import com.example.ui.components.SubtitlePanel
import com.example.ui.components.VoiceoverPanel
import com.example.ui.components.WatermarkTemplatePanel
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSync
import com.example.ui.viewmodel.StudioViewModel

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun EditorStudioScreen(
    projectId: String,
    viewModel: StudioViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    LaunchedEffect(projectId) {
        viewModel.openProject(projectId)
    }

    BackHandler {
        viewModel.closeActiveProject()
        onNavigateBack()
    }

    val project by viewModel.activeProject.collectAsStateWithLifecycle()
    val selectedClipId by viewModel.selectedClipId.collectAsStateWithLifecycle()
    val playheadMs by viewModel.playheadMs.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val darkMode by viewModel.darkMode.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    val isRecording by viewModel.audioEngine.isRecording.collectAsStateWithLifecycle()
    val liveAmplitude by viewModel.audioEngine.liveAmplitude.collectAsStateWithLifecycle()
    val recordingDurationMs by viewModel.audioEngine.recordingDurationMs.collectAsStateWithLifecycle()
    val liveWaveform by viewModel.audioEngine.liveWaveform.collectAsStateWithLifecycle()
    val hwNoiseSuppressor by viewModel.audioEngine.hardwareNoiseSuppressorAvailable.collectAsStateWithLifecycle()
    val selectedNoisePreset by viewModel.selectedNoiseReduction.collectAsStateWithLifecycle()
    val auditioningAudioId by viewModel.auditioningAudioId.collectAsStateWithLifecycle()
    val exportState by viewModel.exportEngine.exportState.collectAsStateWithLifecycle()
    val motionProfiles by viewModel.motionProfiles.collectAsStateWithLifecycle()
    val stabilizerAnalysisProgress by viewModel.stabilizerAnalysisProgress.collectAsStateWithLifecycle()
    val bypassStabilizerPreview by viewModel.bypassStabilizerPreview.collectAsStateWithLifecycle()
    val subtitleAnalysisProgress by viewModel.subtitleAnalysisProgress.collectAsStateWithLifecycle()
    val isDictatingSubtitle by viewModel.isDictatingSubtitle.collectAsStateWithLifecycle()
    val partialSubtitleTranscript by viewModel.partialSubtitleTranscript.collectAsStateWithLifecycle()
    val clipWaveforms by viewModel.clipWaveforms.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showExportSheet by remember { mutableStateOf(false) }
    var collabCodeDialog by remember { mutableStateOf<String?>(null) }
    var showCollabAuthPrompt by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    val addMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(12)
    ) { uris ->
        if (uris.isNotEmpty()) {
            val tagged = uris.map { uri ->
                val mime = context.contentResolver.getType(uri).orEmpty()
                uri to mime.startsWith("video/")
            }
            viewModel.addMediaToActiveProject(tagged)
        }
    }

    val pickAudioFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.updateProjectSettings("Menetapkan audio kustom") { proj ->
                proj.copy(musicTrackId = it.toString())
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        val activeProj = project
        if (activeProj == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Studio Toolbar
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = {
                                viewModel.closeActiveProject()
                                onNavigateBack()
                            },
                            modifier = Modifier.testTag("studio_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali ke Beranda")
                        }
                        Column {
                            Text(
                                text = activeProj.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (viewModel.isCloudSynced) Icons.Rounded.CloudDone else Icons.Rounded.Verified,
                                    contentDescription = null,
                                    tint = if (viewModel.isCloudSynced) EmeraldSync else CyanPulse,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = if (viewModel.isCloudSynced) {
                                        "${activeProj.collaboratorIds.size} kolaborator • ${activeProj.lastSyncAction.ifBlank { "Tersinkron" }}"
                                    } else {
                                        "Full Version • ${activeProj.lastSyncAction.ifBlank { "Tersimpan Lokal" }}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (viewModel.isCloudSynced) EmeraldSync else CyanPulse,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = { viewModel.toggleDarkMode() },
                            modifier = Modifier.testTag("studio_theme_toggle")
                        ) {
                            Icon(
                                imageVector = if (darkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "Ubah mode gelap/terang"
                            )
                        }
                        IconButton(
                            onClick = {
                                if (viewModel.isCloudSynced) {
                                    viewModel.publishInviteCode { code -> collabCodeDialog = code }
                                } else {
                                    showCollabAuthPrompt = true
                                }
                            },
                            modifier = Modifier.testTag("collab_invite_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Group,
                                contentDescription = "Undang kolaborator real-time",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Button(
                            onClick = { showExportSheet = true },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("export_button")
                        ) {
                            Icon(Icons.Rounded.Hd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(activeProj.exportResolution, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWide = maxWidth >= 720.dp
                if (isWide) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.weight(1.1f)) {
                            StudioPreviewStage(
                                project = activeProj,
                                playheadMs = playheadMs,
                                totalDurationMs = viewModel.totalTimelineDurationMs(),
                                isPlaying = isPlaying,
                                motionProfiles = motionProfiles,
                                bypassStabilizerPreview = bypassStabilizerPreview,
                                clipWaveforms = clipWaveforms,
                                waveformCacheKey = { clip, music -> viewModel.waveformCacheKey(clip, music) },
                                onRequestWaveform = { clip, music -> viewModel.ensureClipWaveformLoaded(clip, music) },
                                onTogglePlay = { viewModel.togglePlayback() },
                                onSeek = { viewModel.seekTo(it) },
                                onCycleAspectRatio = {
                                    val nextRatio = when (activeProj.aspectRatio) {
                                        "16:9" -> "9:16"
                                        "9:16" -> "1:1"
                                        "1:1" -> "2.39:1"
                                        else -> "16:9"
                                    }
                                    viewModel.updateProjectSettings("Mengubah rasio ke $nextRatio") {
                                        it.copy(aspectRatio = nextRatio)
                                    }
                                }
                            )
                            MultiTrackTimelineDeck(
                                project = activeProj,
                                selectedClipId = selectedClipId,
                                onSelectClip = { viewModel.selectClip(it) },
                                onAddMediaClick = {
                                    addMediaLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                },
                                onJumpToVoiceoverTab = { selectedTab = 6 },
                                onJumpToSubtitleTab = { selectedTab = 3 },
                                onSelectSubtitleCue = { clipId, cue ->
                                    viewModel.selectClip(clipId)
                                    viewModel.jumpToSubtitleCue(cue)
                                }
                            )
                        }
                        Column(modifier = Modifier.weight(0.9f)) {
                            ToolDockTabs(selectedTab = selectedTab, onSelectTab = { selectedTab = it })
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                StudioDockBody(
                                    selectedTab = selectedTab,
                                    project = activeProj,
                                    selectedClipId = selectedClipId,
                                    playheadMs = playheadMs,
                                    isRecording = isRecording,
                                    liveAmplitude = liveAmplitude,
                                    recordingDurationMs = recordingDurationMs,
                                    liveWaveform = liveWaveform,
                                    hwNoiseSuppressor = hwNoiseSuppressor,
                                    selectedNoisePreset = selectedNoisePreset,
                                    auditioningAudioId = auditioningAudioId,
                                    motionProfiles = motionProfiles,
                                    stabilizerAnalysisProgress = stabilizerAnalysisProgress,
                                    bypassStabilizerPreview = bypassStabilizerPreview,
                                    subtitleAnalysisProgress = subtitleAnalysisProgress,
                                    isDictatingSubtitle = isDictatingSubtitle,
                                    partialSubtitleTranscript = partialSubtitleTranscript,
                                    viewModel = viewModel,
                                    onPickAudio = { pickAudioFileLauncher.launch(arrayOf("audio/*")) }
                                )
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        StudioPreviewStage(
                            project = activeProj,
                            playheadMs = playheadMs,
                            totalDurationMs = viewModel.totalTimelineDurationMs(),
                            isPlaying = isPlaying,
                            motionProfiles = motionProfiles,
                            bypassStabilizerPreview = bypassStabilizerPreview,
                            clipWaveforms = clipWaveforms,
                            waveformCacheKey = { clip, music -> viewModel.waveformCacheKey(clip, music) },
                            onRequestWaveform = { clip, music -> viewModel.ensureClipWaveformLoaded(clip, music) },
                            onTogglePlay = { viewModel.togglePlayback() },
                            onSeek = { viewModel.seekTo(it) },
                            onCycleAspectRatio = {
                                val nextRatio = when (activeProj.aspectRatio) {
                                    "16:9" -> "9:16"
                                    "9:16" -> "1:1"
                                    "1:1" -> "2.39:1"
                                    else -> "16:9"
                                }
                                viewModel.updateProjectSettings("Mengubah rasio ke $nextRatio") {
                                    it.copy(aspectRatio = nextRatio)
                                }
                            }
                        )
                        MultiTrackTimelineDeck(
                            project = activeProj,
                            selectedClipId = selectedClipId,
                            onSelectClip = { viewModel.selectClip(it) },
                            onAddMediaClick = {
                                addMediaLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            onJumpToVoiceoverTab = { selectedTab = 6 },
                            onJumpToSubtitleTab = { selectedTab = 3 },
                            onSelectSubtitleCue = { clipId, cue ->
                                viewModel.selectClip(clipId)
                                viewModel.jumpToSubtitleCue(cue)
                            }
                        )
                        ToolDockTabs(selectedTab = selectedTab, onSelectTab = { selectedTab = it })
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                        ) {
                            StudioDockBody(
                                selectedTab = selectedTab,
                                project = activeProj,
                                selectedClipId = selectedClipId,
                                playheadMs = playheadMs,
                                isRecording = isRecording,
                                liveAmplitude = liveAmplitude,
                                recordingDurationMs = recordingDurationMs,
                                liveWaveform = liveWaveform,
                                hwNoiseSuppressor = hwNoiseSuppressor,
                                selectedNoisePreset = selectedNoisePreset,
                                auditioningAudioId = auditioningAudioId,
                                motionProfiles = motionProfiles,
                                stabilizerAnalysisProgress = stabilizerAnalysisProgress,
                                bypassStabilizerPreview = bypassStabilizerPreview,
                                subtitleAnalysisProgress = subtitleAnalysisProgress,
                                isDictatingSubtitle = isDictatingSubtitle,
                                partialSubtitleTranscript = partialSubtitleTranscript,
                                viewModel = viewModel,
                                onPickAudio = { pickAudioFileLauncher.launch(arrayOf("audio/*")) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showExportSheet && project != null) {
        ExportBottomSheet(
            project = project!!,
            exportState = exportState,
            exportEngine = viewModel.exportEngine,
            onSelectResolution = { res ->
                viewModel.updateProjectSettings("Mengatur resolusi ekspor $res") {
                    it.copy(exportResolution = res)
                }
            },
            onStartExport = { hevc -> viewModel.startExport(hevc) },
            onCancelExport = { viewModel.exportEngine.cancelExport() },
            onDismiss = { showExportSheet = false }
        )
    }

    collabCodeDialog?.let { code ->
        AlertDialog(
            onDismissRequest = { collabCodeDialog = null },
            title = { Text("Bagikan Kode Kolaborasi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Berikan kode berikut ke rekan editor Anda agar mereka dapat bergabung dan menyunting timeline secara real-time:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = code,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        collabCodeDialog = null
                    }
                ) {
                    Text("Salin Kode")
                }
            },
            dismissButton = {
                TextButton(onClick = { collabCodeDialog = null }) {
                    Text("Tutup")
                }
            }
        )
    }

    if (showCollabAuthPrompt) {
        AlertDialog(
            onDismissRequest = { showCollabAuthPrompt = false },
            title = { Text("Kolaborasi Tim & Cloud Sync") },
            text = {
                Text(
                    "Semua fitur edit Full Version sudah terbuka tanpa login. Untuk berbagi proyek real-time dengan anggota tim, hubungkan akun Google Anda (opsional).",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCollabAuthPrompt = false
                        launchInteractiveGoogleSignIn(
                            context = context,
                            credentialManager = credentialManager,
                            scope = scope,
                            onAuthSuccess = {},
                            onAuthCancelled = {},
                            onAuthError = {}
                        )
                    }
                ) {
                    Text("Hubungkan Google")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCollabAuthPrompt = false }) {
                    Text("Lanjut Offline")
                }
            }
        )
    }
}

@Composable
private fun ToolDockTabs(selectedTab: Int, onSelectTab: (Int) -> Unit) {
    val tabs = listOf(
        "Klip & Potong" to Icons.Rounded.ContentCut,
        "Kecepatan" to Icons.Rounded.Speed,
        "Keyframe" to Icons.Rounded.Diamond,
        "Subtitle" to Icons.Rounded.ClosedCaption,
        "Warna & Filter" to Icons.Rounded.Tune,
        "Stabilizer" to Icons.Rounded.Vibration,
        "Voiceover" to Icons.Rounded.Mic,
        "Efek & Layar" to Icons.Rounded.AutoFixHigh,
        "Musik & SFX" to Icons.Rounded.MusicNote,
        "Watermark" to Icons.Rounded.BrandingWatermark
    )
    ScrollableTabRow(
        selectedTabIndex = selectedTab,
        edgePadding = 12.dp,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        tabs.forEachIndexed { idx, (label, icon) ->
            Tab(
                selected = selectedTab == idx,
                onClick = { onSelectTab(idx) },
                modifier = Modifier.testTag("studio_tab_$idx"),
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(label, style = MaterialTheme.typography.labelLarge)
                    }
                }
            )
        }
    }
}

@Composable
private fun StudioDockBody(
    selectedTab: Int,
    project: com.example.data.model.VideoProject,
    selectedClipId: String?,
    playheadMs: Long,
    isRecording: Boolean,
    liveAmplitude: Float,
    recordingDurationMs: Long,
    liveWaveform: List<Double>,
    hwNoiseSuppressor: Boolean,
    selectedNoisePreset: com.example.data.model.NoiseReductionPreset,
    auditioningAudioId: String?,
    motionProfiles: Map<String, com.example.media.ClipMotionProfile>,
    stabilizerAnalysisProgress: Int?,
    bypassStabilizerPreview: Boolean,
    subtitleAnalysisProgress: Int?,
    isDictatingSubtitle: Boolean,
    partialSubtitleTranscript: String,
    viewModel: StudioViewModel,
    onPickAudio: () -> Unit
) {
    val selectedClip = project.clips.find { it.id == selectedClipId }
    val selectedLocalOffsetMs = remember(project.clips, selectedClipId, playheadMs) {
        viewModel.selectedClipLocalOffsetMs()
    }

    when (selectedTab) {
        0 -> ClipTrimPanel(
            selectedClip = selectedClip,
            beatSyncEnabled = project.beatSyncEnabled,
            onUpdateClip = { action, transform -> viewModel.updateSelectedClip(transform, action) },
            onSplitAtPlayhead = { viewModel.splitSelectedClipAtPlayhead() },
            onDeleteClip = { viewModel.deleteSelectedClip() },
            onToggleBeatSync = { enabled ->
                viewModel.updateProjectSettings(
                    if (enabled) "Mengaktifkan sinkronisasi musik otomatis" else "Menonaktifkan beat-sync"
                ) { it.copy(beatSyncEnabled = enabled) }
            }
        )
        1 -> SpeedPanel(
            project = project,
            selectedClip = selectedClip,
            onSelectClip = { viewModel.selectClip(it) },
            onPreviewSpeed = { spd -> viewModel.previewSelectedClipSpeed(spd) },
            onCommitSpeed = { action -> viewModel.commitSelectedClipSpeed(action) },
            onSelectPreset = { spd -> viewModel.setSelectedClipSpeedPreset(spd) },
            onSelectSpeedMode = { mode -> viewModel.setSelectedClipSpeedMode(mode) },
            onTogglePreservePitch = { preserve -> viewModel.toggleSelectedClipPreservePitch(preserve) },
            onResetSpeed = { viewModel.resetSelectedClipSpeed() },
            onApplyToAll = { viewModel.applySpeedToAllClips() }
        )
        2 -> KeyframePanel(
            project = project,
            selectedClip = selectedClip,
            localOffsetMs = selectedLocalOffsetMs,
            onSelectClip = { viewModel.selectClip(it) },
            onSeekWithinClip = { viewModel.seekWithinSelectedClip(it) },
            onPreviewValues = { t, s, px, py, op, ease ->
                viewModel.previewSelectedClipKeyframeValues(t, s, px, py, op, ease)
            },
            onCommitKeyframes = { action -> viewModel.commitSelectedClipKeyframes(action) },
            onAddOrUpdateMarker = { s, px, py, op, ease ->
                viewModel.addOrUpdateKeyframeAtPlayhead(s, px, py, op, ease)
            },
            onDeleteMarker = { id -> viewModel.deleteKeyframeMarker(id) },
            onJumpToMarker = { kf -> viewModel.jumpToKeyframeMarker(kf) },
            onApplyPreset = { presetId -> viewModel.applyKeyframePreset(presetId) },
            onClearKeyframes = { viewModel.clearSelectedClipKeyframes() }
        )
        3 -> SubtitlePanel(
            project = project,
            selectedClip = selectedClip,
            localOffsetMs = selectedLocalOffsetMs,
            analysisProgress = subtitleAnalysisProgress,
            isDictating = isDictatingSubtitle,
            partialTranscript = partialSubtitleTranscript,
            onSelectClip = { viewModel.selectClip(it) },
            onAutoGenerateSubtitles = { lang, style ->
                viewModel.autoGenerateSubtitlesForSelectedClip(lang, style)
            },
            onStartLiveDictation = { lang, style ->
                viewModel.startLiveSubtitleDictation(lang, style)
            },
            onStopLiveDictation = { viewModel.stopLiveSubtitleDictation() },
            onAutoSyncScript = { script, lang, style ->
                viewModel.autoSyncScriptToSelectedClipSubtitles(script, lang, style)
            },
            onAddManualCue = { text, style, lang ->
                viewModel.addManualSubtitleCueAtPlayhead(text, style, lang)
            },
            onUpdateCue = { cueId, newText, dStart, dEnd ->
                viewModel.updateSubtitleCue(cueId, newText, dStart, dEnd)
            },
            onDeleteCue = { cueId -> viewModel.deleteSubtitleCue(cueId) },
            onChangeSubtitleStyle = { style -> viewModel.setSelectedClipSubtitleStyle(style) },
            onClearSubtitles = { viewModel.clearSelectedClipSubtitles() },
            onJumpToCue = { cue -> viewModel.jumpToSubtitleCue(cue) }
        )
        4 -> ColorGradingPanel(
            project = project,
            selectedClip = selectedClip,
            onSelectClip = { viewModel.selectClip(it) },
            onPreviewGrading = { b, c, s ->
                viewModel.previewSelectedClipColorGrading(
                    brightness = b,
                    contrast = c,
                    saturation = s
                )
            },
            onCommitGrading = { action -> viewModel.commitSelectedClipColorGrading(action) },
            onSelectClipFilter = { filterId -> viewModel.setSelectedClipColorFilter(filterId) },
            onResetClipGrading = { viewModel.resetSelectedClipColorGrading() },
            onApplyGradingToAll = { viewModel.applySelectedClipColorGradingToAll() }
        )
        5 -> StabilizerPanel(
            project = project,
            selectedClip = selectedClip,
            motionProfile = selectedClip?.let { motionProfiles[it.id] },
            analysisProgress = stabilizerAnalysisProgress,
            bypassPreview = bypassStabilizerPreview,
            onSelectClip = { viewModel.selectClip(it) },
            onAnalyzeAndStabilize = { viewModel.analyzeAndStabilizeSelectedClip() },
            onToggleClipStabilizer = { viewModel.toggleSelectedClipStabilizer(it) },
            onSelectMode = { viewModel.selectStabilizerMode(it) },
            onPreviewTuning = { smooth, crop -> viewModel.previewSelectedClipStabilizer(smooth, crop) },
            onCommitTuning = { action -> viewModel.commitSelectedClipStabilizer(action) },
            onToggleBypassPreview = { viewModel.toggleBypassStabilizerPreview() },
            onApplyToAllVideos = { viewModel.applyStabilizerToAllVideoClips() }
        )
        6 -> VoiceoverPanel(
            isRecording = isRecording,
            liveAmplitude = liveAmplitude,
            recordingDurationMs = recordingDurationMs,
            liveWaveform = liveWaveform,
            hardwareNoiseSuppressorAvailable = hwNoiseSuppressor,
            selectedPreset = selectedNoisePreset,
            playheadMs = playheadMs,
            voiceovers = project.voiceovers,
            auditioningId = auditioningAudioId,
            onSelectPreset = { viewModel.setNoiseReductionPreset(it) },
            onStartRecording = { viewModel.startVoiceoverRecording() },
            onStopRecording = { viewModel.stopVoiceoverRecording() },
            onAuditionTrack = { vo -> viewModel.toggleAuditionAudio(vo.id, vo.localPath) },
            onNudgeTrackOffset = { vo, delta ->
                val nextOffset = (vo.timelineOffsetMs + delta).coerceAtLeast(0L)
                viewModel.updateVoiceoverTrack(vo.id, "Menggeser posisi voiceover") {
                    it.copy(timelineOffsetMs = nextOffset)
                }
            },
            onUpdateGain = { vo, gain ->
                viewModel.updateVoiceoverTrack(vo.id, "Mengatur volume voiceover") {
                    it.copy(gain = gain)
                }
            },
            onDeleteTrack = { id -> viewModel.deleteVoiceoverTrack(id) }
        )
        7 -> EffectsFilterPanel(
            project = project,
            onSelectFilter = { filterId ->
                viewModel.updateProjectSettings("Menerapkan filter $filterId") {
                    it.copy(colorFilter = filterId)
                }
            },
            onSelectCinemaFx = { fxId ->
                viewModel.updateProjectSettings("Menerapkan efek film $fxId") {
                    it.copy(cinemaEffect = fxId)
                }
            },
            onSelectTransition = { trId ->
                viewModel.updateProjectSettings("Mengubah transisi $trId") {
                    it.copy(transitionStyle = trId)
                }
            },
            onToggleStabilizer = { enabled ->
                viewModel.updateProjectSettings(
                    if (enabled) "Mengaktifkan stabilizer video" else "Menonaktifkan stabilizer"
                ) { it.copy(stabilizerEnabled = enabled) }
            },
            onStabilizerStrength = { strength ->
                viewModel.updateProjectSettings("Menyesuaikan kekuatan stabilizer") {
                    it.copy(stabilizerStrength = strength)
                }
            }
        )
        8 -> AudioLibraryPanel(
            selectedTrackId = project.musicTrackId,
            musicVolume = project.musicVolume,
            auditioningId = auditioningAudioId,
            onSelectTrack = { id ->
                viewModel.updateProjectSettings("Mengganti trek musik") {
                    it.copy(musicTrackId = id)
                }
            },
            onAuditionPreset = { id -> viewModel.toggleAuditionAudio(id) },
            onVolumeChange = { vol ->
                viewModel.updateProjectSettings("Mengatur volume musik") {
                    it.copy(musicVolume = vol)
                }
            },
            onPickDeviceAudio = onPickAudio
        )
        9 -> WatermarkTemplatePanel(
            project = project,
            onToggleWatermark = { enabled ->
                viewModel.updateProjectSettings(
                    if (enabled) "Mengaktifkan watermark kustom" else "Menghapus watermark"
                ) { it.copy(watermarkEnabled = enabled) }
            },
            onWatermarkTextChange = { text ->
                viewModel.updateProjectSettings("Memperbarui teks watermark") {
                    it.copy(watermarkText = text)
                }
            },
            onWatermarkPositionChange = { pos ->
                viewModel.updateProjectSettings("Mengubah posisi watermark") {
                    it.copy(watermarkPosition = pos)
                }
            },
            onApplyTemplate = { tpl -> viewModel.applyTemplate(tpl) }
        )
    }
}
