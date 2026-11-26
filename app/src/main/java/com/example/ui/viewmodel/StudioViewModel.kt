package com.example.ui.viewmodel

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.example.data.local.LocalProjectStore
import com.example.data.model.ClipKeyframe
import com.example.data.model.NoiseReductionPreset
import com.example.data.model.SpeedRampPreset
import com.example.data.model.StabilizerModePreset
import com.example.data.model.StudioTemplate
import com.example.data.model.SubtitleCue
import com.example.data.model.TimelineClip
import com.example.data.model.VideoProject
import com.example.data.model.VoiceoverTrack
import com.example.data.preferences.StudioPreferences
import com.example.data.repository.ProjectRepository
import com.example.media.ClipMotionProfile
import com.example.media.ExportState
import com.example.media.KeyframeAnimationProcessor
import com.example.media.LiveSubtitleDictationController
import com.example.media.Media3AudioWaveformExtractor
import com.example.media.StudioAudioEngine
import com.example.media.StudioCatalog
import com.example.media.SubtitleTranscriptionEngine
import com.example.media.VideoExportEngine
import com.example.media.VideoStabilizerProcessor
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface ProjectsUiState {
    data object Loading : ProjectsUiState
    data class Success(val projects: List<VideoProject>) : ProjectsUiState
    data class Error(val message: String) : ProjectsUiState
}

@OptIn(UnstableApi::class)
class StudioViewModel(
    private val appContext: Context,
    private val repository: ProjectRepository?,
    private val localStore: LocalProjectStore,
    private val preferences: StudioPreferences,
    val audioEngine: StudioAudioEngine,
    val exportEngine: VideoExportEngine,
    val currentUserId: String?
) : ViewModel() {

    val isCloudSynced: Boolean
        get() = repository != null && !currentUserId.isNullOrBlank()

    val effectiveOwnerId: String
        get() = currentUserId?.takeIf { it.isNotBlank() } ?: LocalProjectStore.LOCAL_OWNER_ID

    val darkMode: StateFlow<Boolean> = preferences.darkModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    val projectsState: StateFlow<ProjectsUiState> = (
        repository?.observeUserProjects() ?: localStore.projectsFlow
        )
        .map<List<VideoProject>, ProjectsUiState> { ProjectsUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(ProjectsUiState.Error(rootError.message ?: "Gagal memuat proyek."))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), ProjectsUiState.Loading)

    private val _activeProject = MutableStateFlow<VideoProject?>(null)
    val activeProject: StateFlow<VideoProject?> = _activeProject.asStateFlow()

    private val _selectedClipId = MutableStateFlow<String?>(null)
    val selectedClipId: StateFlow<String?> = _selectedClipId.asStateFlow()

    private val _playheadMs = MutableStateFlow(0L)
    val playheadMs: StateFlow<Long> = _playheadMs.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _selectedNoiseReduction = MutableStateFlow(NoiseReductionPreset.STUDIO_CLEAN)
    val selectedNoiseReduction: StateFlow<NoiseReductionPreset> = _selectedNoiseReduction.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _auditioningAudioId = MutableStateFlow<String?>(null)
    val auditioningAudioId: StateFlow<String?> = _auditioningAudioId.asStateFlow()

    private val _motionProfiles = MutableStateFlow<Map<String, ClipMotionProfile>>(emptyMap())
    val motionProfiles: StateFlow<Map<String, ClipMotionProfile>> = _motionProfiles.asStateFlow()

    private val _stabilizerAnalysisProgress = MutableStateFlow<Int?>(null)
    val stabilizerAnalysisProgress: StateFlow<Int?> = _stabilizerAnalysisProgress.asStateFlow()

    private val _bypassStabilizerPreview = MutableStateFlow(false)
    val bypassStabilizerPreview: StateFlow<Boolean> = _bypassStabilizerPreview.asStateFlow()

    private val _subtitleAnalysisProgress = MutableStateFlow<Int?>(null)
    val subtitleAnalysisProgress: StateFlow<Int?> = _subtitleAnalysisProgress.asStateFlow()

    private val _isDictatingSubtitle = MutableStateFlow(false)
    val isDictatingSubtitle: StateFlow<Boolean> = _isDictatingSubtitle.asStateFlow()

    private val _partialSubtitleTranscript = MutableStateFlow("")
    val partialSubtitleTranscript: StateFlow<String> = _partialSubtitleTranscript.asStateFlow()

    private val _clipWaveforms = MutableStateFlow<Map<String, List<Float>>>(emptyMap())
    val clipWaveforms: StateFlow<Map<String, List<Float>>> = _clipWaveforms.asStateFlow()

    private val waveformInFlight = mutableSetOf<String>()
    private val liveDictationController = LiveSubtitleDictationController(appContext)
    private var activeProjectJob: Job? = null
    private var playbackTickerJob: Job? = null
    private var auditionPlayer: MediaPlayer? = null

    init {
        if (repository != null) {
            viewModelScope.launch {
                repository.ensureUserProfile(darkMode.value)
            }
        }
    }

    fun waveformCacheKey(clip: TimelineClip, musicTrackId: String): String {
        return "${clip.id}_${clip.startMs}_${clip.endMs}_${clip.muted}_$musicTrackId"
    }

    fun ensureClipWaveformLoaded(clip: TimelineClip?, musicTrackId: String) {
        if (clip == null) return
        val key = waveformCacheKey(clip, musicTrackId)
        if (_clipWaveforms.value.containsKey(key) || !waveformInFlight.add(key)) return

        viewModelScope.launch {
            try {
                val extracted = if (clip.mediaType == "video" && !clip.muted) {
                    Media3AudioWaveformExtractor.extractClipWaveform(
                        context = appContext,
                        clip = clip,
                        bucketCount = 64
                    )
                } else {
                    emptyList()
                }
                val finalBars = if (extracted.isNotEmpty()) {
                    extracted
                } else if (musicTrackId != "none") {
                    val musicUri = if (musicTrackId.startsWith("content://") || musicTrackId.startsWith("file://")) {
                        Uri.parse(musicTrackId)
                    } else {
                        audioEngine.ensureBuiltInAudioFile(musicTrackId)?.let { Uri.fromFile(it) }
                    }
                    if (musicUri != null) {
                        Media3AudioWaveformExtractor.extractUriWaveform(
                            context = appContext,
                            uri = musicUri,
                            startMs = 0L,
                            endMs = clip.effectiveDurationMs().coerceIn(1500L, 12_000L),
                            bucketCount = 64
                        )
                    } else {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
                _clipWaveforms.value = _clipWaveforms.value + (key to finalBars)
            } finally {
                waveformInFlight.remove(key)
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun toggleDarkMode() {
        viewModelScope.launch {
            val next = !darkMode.value
            preferences.setDarkMode(next)
            repository?.updateUserPreferences(
                darkMode = next,
                defaultResolution = _activeProject.value?.exportResolution ?: "4K"
            )
        }
    }

    fun openProject(projectId: String) {
        activeProjectJob?.cancel()
        _playheadMs.value = 0L
        _isPlaying.value = false
        activeProjectJob = viewModelScope.launch {
            val sourceFlow = repository?.observeProject(projectId) ?: localStore.observeProject(projectId)
            sourceFlow
                .catch { error ->
                    _statusMessage.value = error.localizedMessage ?: "Gagal membuka proyek."
                }
                .collect { project ->
                    _activeProject.value = project
                    if (project != null && _selectedClipId.value == null) {
                        _selectedClipId.value = project.clips.firstOrNull()?.id
                    }
                }
        }
    }

    fun closeActiveProject() {
        activeProjectJob?.cancel()
        stopPlayback()
        stopAuditionAudio()
        stopLiveSubtitleDictation()
        _activeProject.value = null
        _selectedClipId.value = null
    }

    fun createNewProject(
        title: String,
        template: StudioTemplate? = null,
        initialMediaUris: List<Pair<Uri, Boolean>> = emptyList(),
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            val resolvedClips = buildClipsFromUris(
                uris = initialMediaUris,
                photoDurationMs = template?.defaultPhotoDurationMs ?: 2500L
            )
            val tpl = template ?: StudioCatalog.templates.first()
            val newProject = VideoProject(
                title = title,
                projectType = if (resolvedClips.all { it.mediaType == "photo" } && resolvedClips.isNotEmpty()) {
                    "photo_cinema"
                } else {
                    tpl.projectType
                },
                templateId = tpl.id,
                aspectRatio = tpl.aspectRatio,
                exportResolution = "4K",
                stabilizerEnabled = tpl.id == "tpl_blockbuster",
                stabilizerStrength = 0.7,
                cinemaEffect = tpl.cinemaEffect,
                colorFilter = tpl.colorFilter,
                transitionStyle = tpl.transitionStyle,
                musicTrackId = tpl.musicTrackId,
                musicVolume = 0.6,
                beatSyncEnabled = tpl.beatSyncEnabled,
                watermarkEnabled = true,
                watermarkText = "Bukhori Studio",
                watermarkPosition = "bottom_right",
                clips = resolvedClips,
                voiceovers = emptyList(),
                lastSyncAction = "Proyek '${title}' dibuat"
            )
            val result = repository?.createProject(newProject) ?: localStore.createProject(newProject)
            result.onSuccess { id ->
                onCreated(id)
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Gagal membuat proyek baru."
            }
        }
    }

    fun addMediaToActiveProject(uris: List<Pair<Uri, Boolean>>) {
        val current = _activeProject.value ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val tpl = StudioCatalog.templates.find { it.id == current.templateId }
            val photoDur = if (current.beatSyncEnabled) {
                beatSyncedPhotoDuration(current.musicTrackId)
            } else {
                tpl?.defaultPhotoDurationMs ?: 2500L
            }
            val newClips = buildClipsFromUris(uris, photoDur)
            val merged = (current.clips + newClips).take(25)
            val updated = current.copy(
                clips = merged,
                projectType = if (merged.all { it.mediaType == "photo" }) "photo_cinema" else "video"
            )
            _selectedClipId.value = newClips.firstOrNull()?.id ?: _selectedClipId.value
            syncProjectUpdate(updated, "Menambahkan ${newClips.size} media ke timeline")
        }
    }

    fun selectClip(clipId: String) {
        _selectedClipId.value = clipId
    }

    fun updateSelectedClip(transform: (TimelineClip) -> TimelineClip, syncAction: String) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { if (it.id == clipId) transform(it) else it }
        syncProjectUpdate(current.copy(clips = updatedClips), syncAction)
    }

    fun previewSelectedClipSpeed(
        speed: Double,
        speedMode: String? = null,
        preserveAudioPitch: Boolean? = null
    ) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val clamped = speed.coerceIn(0.25, 4.0)
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(
                    speed = clamped,
                    speedMode = speedMode ?: clip.speedMode,
                    preserveAudioPitch = preserveAudioPitch ?: clip.preserveAudioPitch
                )
            } else {
                clip
            }
        }
        _activeProject.value = current.copy(clips = updatedClips)
    }

    fun commitSelectedClipSpeed(syncAction: String = "Mengubah kecepatan pemutaran klip") {
        val current = _activeProject.value ?: return
        syncProjectUpdate(current, syncAction)
    }

    fun setSelectedClipSpeedPreset(speed: Double) {
        val clamped = speed.coerceIn(0.25, 4.0)
        val formatted = com.example.media.ClipSpeedProcessor.formatMultiplier(clamped)
        updateSelectedClip(
            transform = { it.copy(speed = clamped) },
            syncAction = "Mengatur kecepatan klip $formatted"
        )
    }

    fun setSelectedClipSpeedMode(mode: SpeedRampPreset) {
        updateSelectedClip(
            transform = { it.copy(speedMode = mode.id) },
            syncAction = "Mengubah kurva kecepatan ${mode.label}"
        )
    }

    fun toggleSelectedClipPreservePitch(preserve: Boolean) {
        updateSelectedClip(
            transform = { it.copy(preserveAudioPitch = preserve) },
            syncAction = if (preserve) "Menjaga nada audio klip" else "Menyesuaikan nada audio dengan kecepatan"
        )
    }

    fun resetSelectedClipSpeed() {
        updateSelectedClip(
            transform = { it.copy(speed = 1.0, speedMode = "uniform", preserveAudioPitch = true) },
            syncAction = "Mereset kecepatan klip ke 1.0x"
        )
    }

    fun applySpeedToAllClips() {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val source = current.clips.find { it.id == clipId } ?: return
        val updatedClips = current.clips.map { clip ->
            clip.copy(
                speed = source.speed,
                speedMode = source.speedMode,
                preserveAudioPitch = source.preserveAudioPitch
            )
        }
        val label = com.example.media.ClipSpeedProcessor.formatMultiplier(source.speed)
        syncProjectUpdate(current.copy(clips = updatedClips), "Menerapkan kecepatan $label ke semua klip")
    }

    fun previewSelectedClipColorGrading(
        brightness: Double? = null,
        contrast: Double? = null,
        saturation: Double? = null,
        colorFilter: String? = null
    ) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(
                    brightness = brightness?.coerceIn(-0.5, 0.5) ?: clip.brightness,
                    contrast = contrast?.coerceIn(-0.5, 0.8) ?: clip.contrast,
                    saturation = saturation?.coerceIn(-1.0, 1.0) ?: clip.saturation,
                    colorFilter = colorFilter ?: clip.colorFilter
                )
            } else {
                clip
            }
        }
        _activeProject.value = current.copy(clips = updatedClips)
    }

    fun commitSelectedClipColorGrading(syncAction: String = "Menyesuaikan color grading klip") {
        val current = _activeProject.value ?: return
        syncProjectUpdate(current, syncAction)
    }

    fun setSelectedClipColorFilter(filterId: String) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) clip.copy(colorFilter = filterId) else clip
        }
        val label = StudioCatalog.colorFilters.find { it.id == filterId }?.label ?: "Ikuti Proyek"
        syncProjectUpdate(current.copy(clips = updatedClips), "Menerapkan filter '$label' pada klip")
    }

    fun resetSelectedClipColorGrading() {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(
                    brightness = 0.0,
                    contrast = 0.0,
                    saturation = 0.0,
                    colorFilter = "inherit"
                )
            } else {
                clip
            }
        }
        syncProjectUpdate(current.copy(clips = updatedClips), "Mereset color grading klip")
    }

    fun applySelectedClipColorGradingToAll() {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val source = current.clips.find { it.id == clipId } ?: return
        val resolvedFilter = com.example.media.ColorGradingProcessor.resolveEffectiveFilter(
            projectFilter = current.colorFilter,
            clipFilter = source.colorFilter
        )
        val updatedClips = current.clips.map { clip ->
            clip.copy(
                brightness = source.brightness,
                contrast = source.contrast,
                saturation = source.saturation,
                colorFilter = source.colorFilter
            )
        }
        val updated = current.copy(
            colorFilter = if (source.colorFilter != "inherit") resolvedFilter else current.colorFilter,
            clips = updatedClips
        )
        syncProjectUpdate(updated, "Menerapkan color grading ke semua klip")
    }

    fun analyzeAndStabilizeSelectedClip() {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val clip = current.clips.find { it.id == clipId } ?: return
        if (_stabilizerAnalysisProgress.value != null) return

        viewModelScope.launch {
            _stabilizerAnalysisProgress.value = 5
            _bypassStabilizerPreview.value = false
            val profile = VideoStabilizerProcessor.analyzeClipMotion(
                context = appContext,
                clip = clip,
                smoothness = clip.stabilizerSmoothness,
                cropMargin = clip.stabilizerCropMargin,
                onProgress = { pct -> _stabilizerAnalysisProgress.value = pct }
            )
            _motionProfiles.value = _motionProfiles.value + (clip.id to profile)

            val recommendedCrop = profile.recommendedCropRatio.toDouble().coerceIn(0.06, 0.22)
            val latest = _activeProject.value ?: current
            val updatedClips = latest.clips.map { c ->
                if (c.id == clip.id) {
                    c.copy(
                        stabilized = true,
                        stabilizerCropMargin = recommendedCrop,
                        shakeReductionPercent = profile.reductionPercent
                    )
                } else {
                    c
                }
            }
            _stabilizerAnalysisProgress.value = null
            syncProjectUpdate(
                latest.copy(stabilizerEnabled = true, clips = updatedClips),
                "Menstabilkan '${clip.title}' (-${profile.reductionPercent}% guncangan)"
            )
        }
    }

    fun toggleSelectedClipStabilizer(enabled: Boolean) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(
                    stabilized = enabled,
                    shakeReductionPercent = if (enabled && clip.shakeReductionPercent == 0) 72 else clip.shakeReductionPercent
                )
            } else {
                clip
            }
        }
        val anyStabilized = updatedClips.any { it.stabilized }
        _bypassStabilizerPreview.value = false
        syncProjectUpdate(
            current.copy(stabilizerEnabled = anyStabilized, clips = updatedClips),
            if (enabled) "Mengaktifkan stabilizer pada klip" else "Menonaktifkan stabilizer klip"
        )
    }

    fun selectStabilizerMode(mode: StabilizerModePreset) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(
                    stabilized = true,
                    stabilizerMode = mode.id,
                    stabilizerSmoothness = mode.defaultSmoothness,
                    stabilizerCropMargin = mode.defaultCropMargin,
                    shakeReductionPercent = (mode.defaultSmoothness * 88).toInt().coerceIn(45, 96)
                )
            } else {
                clip
            }
        }
        _bypassStabilizerPreview.value = false
        syncProjectUpdate(
            current.copy(
                stabilizerEnabled = true,
                stabilizerStrength = mode.defaultSmoothness,
                clips = updatedClips
            ),
            "Mode stabilizer ${mode.label}"
        )
    }

    fun previewSelectedClipStabilizer(smoothness: Double? = null, cropMargin: Double? = null) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                val nextSmooth = smoothness?.coerceIn(0.2, 1.0) ?: clip.stabilizerSmoothness
                val nextCrop = cropMargin?.coerceIn(0.04, 0.22) ?: clip.stabilizerCropMargin
                clip.copy(
                    stabilized = true,
                    stabilizerSmoothness = nextSmooth,
                    stabilizerCropMargin = nextCrop,
                    shakeReductionPercent = (nextSmooth * 88).toInt().coerceIn(25, 96)
                )
            } else {
                clip
            }
        }
        _activeProject.value = current.copy(stabilizerEnabled = true, clips = updatedClips)
    }

    fun commitSelectedClipStabilizer(syncAction: String = "Menyesuaikan stabilizer klip") {
        val current = _activeProject.value ?: return
        syncProjectUpdate(current, syncAction)
    }

    fun toggleBypassStabilizerPreview() {
        _bypassStabilizerPreview.value = !_bypassStabilizerPreview.value
    }

    fun applyStabilizerToAllVideoClips() {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val source = current.clips.find { it.id == clipId } ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.mediaType == "video") {
                clip.copy(
                    stabilized = true,
                    stabilizerMode = source.stabilizerMode,
                    stabilizerSmoothness = source.stabilizerSmoothness,
                    stabilizerCropMargin = source.stabilizerCropMargin,
                    shakeReductionPercent = source.shakeReductionPercent.coerceAtLeast(68)
                )
            } else {
                clip
            }
        }
        syncProjectUpdate(
            current.copy(
                stabilizerEnabled = true,
                stabilizerStrength = source.stabilizerSmoothness,
                clips = updatedClips
            ),
            "Menerapkan stabilizer ke semua klip video"
        )
    }

    fun selectedClipStartOnTimelineMs(clipId: String? = _selectedClipId.value): Long {
        val clips = _activeProject.value?.clips.orEmpty()
        var acc = 0L
        for (clip in clips) {
            if (clip.id == clipId) return acc
            acc += clip.effectiveDurationMs()
        }
        return 0L
    }

    fun selectedClipLocalOffsetMs(): Long {
        val current = _activeProject.value ?: return 0L
        val clipId = _selectedClipId.value ?: return 0L
        val clip = current.clips.find { it.id == clipId } ?: return 0L
        val clipStart = selectedClipStartOnTimelineMs(clipId)
        return (_playheadMs.value - clipStart).coerceIn(0L, clip.effectiveDurationMs())
    }

    fun seekWithinSelectedClip(localOffsetMs: Long) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val clip = current.clips.find { it.id == clipId } ?: return
        val clipStart = selectedClipStartOnTimelineMs(clipId)
        val clampedLocal = localOffsetMs.coerceIn(0L, clip.effectiveDurationMs())
        _playheadMs.value = clipStart + clampedLocal
    }

    fun previewSelectedClipKeyframeValues(
        localTimeMs: Long,
        scale: Double? = null,
        positionX: Double? = null,
        positionY: Double? = null,
        opacity: Double? = null,
        easing: String? = null
    ) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                val nextKeyframes = upsertKeyframeList(
                    existing = clip.keyframes,
                    clipDurationMs = clip.effectiveDurationMs(),
                    localTimeMs = localTimeMs,
                    scale = scale,
                    positionX = positionX,
                    positionY = positionY,
                    opacity = opacity,
                    easing = easing
                )
                clip.copy(keyframes = nextKeyframes)
            } else {
                clip
            }
        }
        _activeProject.value = current.copy(clips = updatedClips)
    }

    fun commitSelectedClipKeyframes(syncAction: String = "Memperbarui keyframe animasi klip") {
        val current = _activeProject.value ?: return
        syncProjectUpdate(current, syncAction)
    }

    fun addOrUpdateKeyframeAtPlayhead(
        scale: Double,
        positionX: Double,
        positionY: Double,
        opacity: Double,
        easing: String
    ) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val localTime = selectedClipLocalOffsetMs()
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                val nextKeyframes = upsertKeyframeList(
                    existing = clip.keyframes,
                    clipDurationMs = clip.effectiveDurationMs(),
                    localTimeMs = localTime,
                    scale = scale,
                    positionX = positionX,
                    positionY = positionY,
                    opacity = opacity,
                    easing = easing
                )
                clip.copy(keyframes = nextKeyframes)
            } else {
                clip
            }
        }
        syncProjectUpdate(current.copy(clips = updatedClips), "Menetapkan marker keyframe")
    }

    fun deleteKeyframeMarker(keyframeId: String) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(keyframes = clip.keyframes.filterNot { it.id == keyframeId })
            } else {
                clip
            }
        }
        syncProjectUpdate(current.copy(clips = updatedClips), "Menghapus marker keyframe")
    }

    fun jumpToKeyframeMarker(marker: ClipKeyframe) {
        seekWithinSelectedClip(marker.timeOffsetMs)
    }

    fun applyKeyframePreset(presetId: String) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                val generated = KeyframeAnimationProcessor.generatePresetKeyframes(
                    presetId = presetId,
                    clipDurationMs = clip.effectiveDurationMs(),
                    idPrefix = "kf_${UUID.randomUUID().toString().take(4)}"
                )
                clip.copy(keyframes = generated)
            } else {
                clip
            }
        }
        val label = KeyframeAnimationProcessor.PRESETS.find { it.id == presetId }?.label ?: presetId
        syncProjectUpdate(current.copy(clips = updatedClips), "Menerapkan preset animasi '$label'")
    }

    fun clearSelectedClipKeyframes() {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) clip.copy(keyframes = emptyList()) else clip
        }
        syncProjectUpdate(current.copy(clips = updatedClips), "Menghapus semua keyframe klip")
    }

    fun autoGenerateSubtitlesForSelectedClip(languageTag: String, stylePreset: String) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val clip = current.clips.find { it.id == clipId } ?: return
        if (_subtitleAnalysisProgress.value != null) return

        viewModelScope.launch {
            _subtitleAnalysisProgress.value = 5
            val result = SubtitleTranscriptionEngine.transcribeVideoClip(
                context = appContext,
                clip = clip,
                languageTag = languageTag,
                stylePreset = stylePreset,
                onProgress = { pct -> _subtitleAnalysisProgress.value = pct }
            )
            _subtitleAnalysisProgress.value = null
            _statusMessage.value = result.statusNote

            if (result.cues.isNotEmpty()) {
                val latest = _activeProject.value ?: current
                val updatedClips = latest.clips.map { c ->
                    if (c.id == clip.id) c.copy(subtitles = result.cues) else c
                }
                syncProjectUpdate(
                    latest.copy(clips = updatedClips),
                    "Membuat ${result.cues.size} subtitle otomatis untuk '${clip.title}'"
                )
            }
        }
    }

    fun startLiveSubtitleDictation(languageTag: String, stylePreset: String) {
        val clipId = _selectedClipId.value ?: run {
            _statusMessage.value = "Pilih klip di timeline sebelum mendiktekan subtitle."
            return
        }
        val startOffsetMs = selectedClipLocalOffsetMs()
        _isDictatingSubtitle.value = true
        _partialSubtitleTranscript.value = ""
        liveDictationController.start(
            languageTag = languageTag,
            onPartial = { partial ->
                _partialSubtitleTranscript.value = partial
            },
            onFinalResult = { spokenText ->
                _isDictatingSubtitle.value = false
                _partialSubtitleTranscript.value = ""
                val current = _activeProject.value ?: return@start
                val clip = current.clips.find { it.id == clipId } ?: return@start
                val dur = clip.effectiveDurationMs().coerceAtLeast(800L)
                val endOffsetMs = (startOffsetMs + (spokenText.length * 65L).coerceIn(1400L, 4200L))
                    .coerceIn(startOffsetMs + 500L, dur)
                val newCue = SubtitleCue(
                    id = "sub_${UUID.randomUUID().toString().take(6)}",
                    startMs = startOffsetMs.coerceIn(0L, (dur - 500L).coerceAtLeast(0L)),
                    endMs = endOffsetMs,
                    text = spokenText.take(200),
                    stylePreset = stylePreset,
                    languageTag = languageTag
                )
                val updatedClips = current.clips.map { c ->
                    if (c.id == clipId) {
                        c.copy(subtitles = (c.subtitles + newCue).sortedBy { it.startMs }.take(40))
                    } else {
                        c
                    }
                }
                syncProjectUpdate(current.copy(clips = updatedClips), "Menambahkan subtitle dikte suara")
            },
            onError = { err ->
                _isDictatingSubtitle.value = false
                _partialSubtitleTranscript.value = ""
                _statusMessage.value = err
            }
        )
    }

    fun stopLiveSubtitleDictation() {
        liveDictationController.stop()
        _isDictatingSubtitle.value = false
        _partialSubtitleTranscript.value = ""
    }

    fun autoSyncScriptToSelectedClipSubtitles(
        scriptText: String,
        languageTag: String,
        stylePreset: String
    ) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val clip = current.clips.find { it.id == clipId } ?: return
        val cues = SubtitleTranscriptionEngine.alignTranscriptToWindows(
            transcriptText = scriptText,
            windows = emptyList(),
            clipDurationMs = clip.effectiveDurationMs(),
            stylePreset = stylePreset,
            languageTag = languageTag,
            idPrefix = "sub_${UUID.randomUUID().toString().take(4)}"
        )
        if (cues.isEmpty()) {
            _statusMessage.value = "Masukkan teks naskah terlebih dahulu."
            return
        }
        val updatedClips = current.clips.map { c ->
            if (c.id == clipId) c.copy(subtitles = cues) else c
        }
        syncProjectUpdate(
            current.copy(clips = updatedClips),
            "Menyinkronkan ${cues.size} baris subtitle ke '${clip.title}'"
        )
    }

    fun addManualSubtitleCueAtPlayhead(
        text: String,
        stylePreset: String,
        languageTag: String
    ) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val clip = current.clips.find { it.id == clipId } ?: return
        val dur = clip.effectiveDurationMs().coerceAtLeast(800L)
        val localStart = selectedClipLocalOffsetMs().coerceIn(0L, (dur - 500L).coerceAtLeast(0L))
        val localEnd = (localStart + 2200L).coerceIn(localStart + 500L, dur)
        val newCue = SubtitleCue(
            id = "sub_${UUID.randomUUID().toString().take(6)}",
            startMs = localStart,
            endMs = localEnd,
            text = cleaned.take(200),
            stylePreset = stylePreset,
            languageTag = languageTag
        )
        val updatedClips = current.clips.map { c ->
            if (c.id == clipId) {
                c.copy(subtitles = (c.subtitles + newCue).sortedBy { it.startMs }.take(40))
            } else {
                c
            }
        }
        syncProjectUpdate(current.copy(clips = updatedClips), "Menambah subtitle pada ${localStart / 1000.0}s")
    }

    fun updateSubtitleCue(
        cueId: String,
        newText: String? = null,
        startDeltaMs: Long = 0L,
        endDeltaMs: Long = 0L
    ) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                val maxDur = clip.effectiveDurationMs().coerceAtLeast(800L)
                val updatedSubs = clip.subtitles.map { cue ->
                    if (cue.id == cueId) {
                        val nextStart = (cue.startMs + startDeltaMs).coerceIn(0L, (maxDur - 350L).coerceAtLeast(0L))
                        val nextEnd = (cue.endMs + endDeltaMs).coerceIn(nextStart + 350L, maxDur)
                        cue.copy(
                            text = newText?.take(200) ?: cue.text,
                            startMs = nextStart,
                            endMs = nextEnd
                        )
                    } else {
                        cue
                    }
                }.sortedBy { it.startMs }
                clip.copy(subtitles = updatedSubs)
            } else {
                clip
            }
        }
        syncProjectUpdate(current.copy(clips = updatedClips), "Memperbarui subtitle")
    }

    fun deleteSubtitleCue(cueId: String) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(subtitles = clip.subtitles.filterNot { it.id == cueId })
            } else {
                clip
            }
        }
        syncProjectUpdate(current.copy(clips = updatedClips), "Menghapus baris subtitle")
    }

    fun setSelectedClipSubtitleStyle(stylePreset: String) {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(subtitles = clip.subtitles.map { it.copy(stylePreset = stylePreset) })
            } else {
                clip
            }
        }
        syncProjectUpdate(current.copy(clips = updatedClips), "Mengubah gaya subtitle")
    }

    fun clearSelectedClipSubtitles() {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedClips = current.clips.map { clip ->
            if (clip.id == clipId) clip.copy(subtitles = emptyList()) else clip
        }
        syncProjectUpdate(current.copy(clips = updatedClips), "Menghapus semua subtitle klip")
    }

    fun jumpToSubtitleCue(cue: SubtitleCue) {
        seekWithinSelectedClip(cue.startMs)
    }

    private fun upsertKeyframeList(
        existing: List<ClipKeyframe>,
        clipDurationMs: Long,
        localTimeMs: Long,
        scale: Double?,
        positionX: Double?,
        positionY: Double?,
        opacity: Double?,
        easing: String?
    ): List<ClipKeyframe> {
        val clampedTime = localTimeMs.coerceIn(0L, clipDurationMs.coerceAtLeast(300L))
        val evaluated = KeyframeAnimationProcessor.evaluateAt(existing, clampedTime)
        val snapIdx = existing.indexOfFirst { kotlin.math.abs(it.timeOffsetMs - clampedTime) <= 140L }
        val mutable = existing.toMutableList()

        if (snapIdx >= 0) {
            val prev = mutable[snapIdx]
            mutable[snapIdx] = prev.copy(
                scale = (scale ?: prev.scale).coerceIn(0.4, 2.5),
                positionX = (positionX ?: prev.positionX).coerceIn(-0.5, 0.5),
                positionY = (positionY ?: prev.positionY).coerceIn(-0.5, 0.5),
                opacity = (opacity ?: prev.opacity).coerceIn(0.0, 1.0),
                easing = easing ?: prev.easing
            )
        } else {
            mutable += ClipKeyframe(
                id = "kf_${UUID.randomUUID().toString().take(6)}",
                timeOffsetMs = clampedTime,
                scale = (scale ?: evaluated.scale.toDouble()).coerceIn(0.4, 2.5),
                positionX = (positionX ?: evaluated.positionX.toDouble()).coerceIn(-0.5, 0.5),
                positionY = (positionY ?: evaluated.positionY.toDouble()).coerceIn(-0.5, 0.5),
                opacity = (opacity ?: evaluated.opacity.toDouble()).coerceIn(0.0, 1.0),
                easing = easing ?: "ease_in_out"
            )
        }
        return mutable.sortedBy { it.timeOffsetMs }.take(24)
    }

    fun splitSelectedClipAtPlayhead() {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val idx = current.clips.indexOfFirst { it.id == clipId }
        if (idx < 0) return
        val clip = current.clips[idx]
        val totalBefore = current.clips.take(idx).sumOf { it.effectiveDurationMs() }
        val offsetInClip = (_playheadMs.value - totalBefore).coerceIn(400L, (clip.endMs - clip.startMs) - 400L)
        if (clip.endMs - clip.startMs < 900L) {
            _statusMessage.value = "Klip terlalu pendek untuk dipisah."
            return
        }
        val splitPoint = clip.startMs + offsetInClip
        val firstHalf = clip.copy(
            title = "${clip.title} (A)",
            endMs = splitPoint
        )
        val secondHalf = clip.copy(
            id = "clip_${UUID.randomUUID().toString().take(6)}",
            title = "${clip.title} (B)",
            startMs = splitPoint
        )
        val updatedList = current.clips.toMutableList().apply {
            removeAt(idx)
            add(idx, secondHalf)
            add(idx, firstHalf)
        }.take(25)
        _selectedClipId.value = firstHalf.id
        syncProjectUpdate(current.copy(clips = updatedList), "Memotong klip '${clip.title}'")
    }

    fun deleteSelectedClip() {
        val current = _activeProject.value ?: return
        val clipId = _selectedClipId.value ?: return
        val updatedList = current.clips.filterNot { it.id == clipId }
        _selectedClipId.value = updatedList.firstOrNull()?.id
        syncProjectUpdate(current.copy(clips = updatedList), "Menghapus klip dari timeline")
    }

    fun updateProjectSettings(syncAction: String, transform: (VideoProject) -> VideoProject) {
        val current = _activeProject.value ?: return
        var updated = transform(current)
        if (updated.beatSyncEnabled && updated.clips.any { it.mediaType == "photo" }) {
            val beatDur = beatSyncedPhotoDuration(updated.musicTrackId)
            updated = updated.copy(
                clips = updated.clips.map { clip ->
                    if (clip.mediaType == "photo") {
                        clip.copy(startMs = 0L, endMs = beatDur, durationMs = beatDur)
                    } else clip
                }
            )
        }
        syncProjectUpdate(updated, syncAction)
    }

    fun applyTemplate(template: StudioTemplate) {
        val current = _activeProject.value ?: return
        val beatDur = if (template.beatSyncEnabled) beatSyncedPhotoDuration(template.musicTrackId) else template.defaultPhotoDurationMs
        val updatedClips = current.clips.map { clip ->
            if (clip.mediaType == "photo") {
                clip.copy(startMs = 0L, endMs = beatDur, durationMs = beatDur)
            } else clip
        }
        val updated = current.copy(
            templateId = template.id,
            aspectRatio = template.aspectRatio,
            colorFilter = template.colorFilter,
            cinemaEffect = template.cinemaEffect,
            transitionStyle = template.transitionStyle,
            musicTrackId = template.musicTrackId,
            beatSyncEnabled = template.beatSyncEnabled,
            stabilizerEnabled = template.id == "tpl_blockbuster" || current.stabilizerEnabled,
            clips = updatedClips
        )
        syncProjectUpdate(updated, "Menerapkan template ${template.name}")
    }

    fun setNoiseReductionPreset(preset: NoiseReductionPreset) {
        _selectedNoiseReduction.value = preset
    }

    fun startVoiceoverRecording(): Boolean {
        val offsetMs = _playheadMs.value
        val started = audioEngine.startVoiceoverRecording(
            scope = viewModelScope,
            timelineOffsetMs = offsetMs,
            noiseReduction = _selectedNoiseReduction.value
        )
        if (started) {
            startPlayback()
        } else {
            _statusMessage.value = "Gagal mengakses mikrofon. Pastikan izin mikrofon aktif."
        }
        return started
    }

    fun stopVoiceoverRecording() {
        viewModelScope.launch {
            stopPlayback()
            val count = (_activeProject.value?.voiceovers?.size ?: 0) + 1
            val track = audioEngine.stopVoiceoverRecording("Narasi #$count")
            if (track == null) {
                _statusMessage.value = "Rekaman terlalu singkat, tidak disimpan."
                return@launch
            }
            val current = _activeProject.value ?: return@launch
            val updated = current.copy(voiceovers = (current.voiceovers + track).take(25))
            syncProjectUpdate(
                updated,
                "Menambahkan voiceover '${track.title}' (${_selectedNoiseReduction.value.label})"
            )
        }
    }

    fun updateVoiceoverTrack(trackId: String, syncAction: String, transform: (VoiceoverTrack) -> VoiceoverTrack) {
        val current = _activeProject.value ?: return
        val updatedList = current.voiceovers.map { if (it.id == trackId) transform(it) else it }
        syncProjectUpdate(current.copy(voiceovers = updatedList), syncAction)
    }

    fun deleteVoiceoverTrack(trackId: String) {
        val current = _activeProject.value ?: return
        val updatedList = current.voiceovers.filterNot { it.id == trackId }
        syncProjectUpdate(current.copy(voiceovers = updatedList), "Menghapus trek voiceover")
    }

    fun toggleAuditionAudio(id: String, localPath: String? = null) {
        if (_auditioningAudioId.value == id) {
            stopAuditionAudio()
            return
        }
        stopAuditionAudio()
        viewModelScope.launch {
            val filePath = localPath ?: audioEngine.ensureBuiltInAudioFile(id)?.absolutePath
            if (filePath == null) return@launch
            try {
                val player = MediaPlayer().apply {
                    setDataSource(filePath)
                    prepare()
                    setOnCompletionListener {
                        _auditioningAudioId.value = null
                    }
                    start()
                }
                auditionPlayer = player
                _auditioningAudioId.value = id
            } catch (e: Exception) {
                _statusMessage.value = "Audio pratinjau tidak tersedia: ${e.localizedMessage}"
            }
        }
    }

    fun stopAuditionAudio() {
        try {
            auditionPlayer?.stop()
            auditionPlayer?.release()
        } catch (_: Exception) {
        }
        auditionPlayer = null
        _auditioningAudioId.value = null
    }

    fun togglePlayback() {
        if (_isPlaying.value) stopPlayback() else startPlayback()
    }

    fun seekTo(ms: Long) {
        val total = totalTimelineDurationMs()
        _playheadMs.value = ms.coerceIn(0L, total.coerceAtLeast(1L))
    }

    fun startPlayback() {
        val total = totalTimelineDurationMs().coerceAtLeast(1000L)
        if (_playheadMs.value >= total) _playheadMs.value = 0L
        _isPlaying.value = true
        playbackTickerJob?.cancel()
        playbackTickerJob = viewModelScope.launch {
            while (_isPlaying.value) {
                delay(50L)
                val next = _playheadMs.value + 50L
                val maxDur = totalTimelineDurationMs().coerceAtLeast(1000L)
                if (next >= maxDur) {
                    _playheadMs.value = 0L
                    if (!audioEngine.isRecording.value) {
                        _isPlaying.value = false
                    }
                } else {
                    _playheadMs.value = next
                }
            }
        }
    }

    fun stopPlayback() {
        _isPlaying.value = false
        playbackTickerJob?.cancel()
        playbackTickerJob = null
    }

    fun totalTimelineDurationMs(): Long {
        val clipsDur = _activeProject.value?.clips?.sumOf { it.effectiveDurationMs() } ?: 0L
        val voDur = _activeProject.value?.voiceovers?.maxOfOrNull { it.timelineOffsetMs + it.durationMs } ?: 0L
        return maxOf(clipsDur, voDur, 0L)
    }

    fun publishInviteCode(onResult: (String) -> Unit) {
        val repo = repository
        if (repo == null) {
            _statusMessage.value = "Hubungkan Cloud Sync Google untuk membagikan kode kolaborasi real-time."
            return
        }
        val current = _activeProject.value ?: return
        viewModelScope.launch {
            repo.publishProjectInvite(current)
                .onSuccess { code -> onResult(code) }
                .onFailure { e -> _statusMessage.value = e.localizedMessage ?: "Gagal membuat kode kolaborasi." }
        }
    }

    fun joinCollaborationByCode(code: String, onJoined: (String) -> Unit) {
        val repo = repository
        if (repo == null) {
            _statusMessage.value = "Masuk dengan Google terlebih dahulu untuk bergabung ke proyek tim."
            return
        }
        viewModelScope.launch {
            repo.joinProjectByInviteCode(code)
                .onSuccess { projectId ->
                    _statusMessage.value = "Berhasil bergabung ke proyek kolaborasi!"
                    onJoined(projectId)
                }
                .onFailure { e ->
                    _statusMessage.value = e.localizedMessage ?: "Kode kolaborasi tidak ditemukan."
                }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            val result = repository?.deleteProject(projectId) ?: localStore.deleteProject(projectId)
            result.onFailure { e -> _statusMessage.value = e.localizedMessage ?: "Gagal menghapus proyek." }
        }
    }

    fun startExport(useHevc: Boolean) {
        val project = _activeProject.value ?: return
        viewModelScope.launch {
            exportEngine.startExport(project, useHevc, _motionProfiles.value)
        }
    }

    private fun syncProjectUpdate(updated: VideoProject, syncAction: String) {
        _activeProject.value = updated
        viewModelScope.launch {
            val result = repository?.updateProject(updated, syncAction)
                ?: localStore.updateProject(updated, syncAction)
            result.onFailure { e ->
                _statusMessage.value = e.localizedMessage ?: "Penyimpanan proyek tertunda."
            }
        }
    }

    private fun beatSyncedPhotoDuration(musicTrackId: String): Long {
        val bpm = StudioAudioEngine.BUILT_IN_AUDIO_PRESETS.find { it.id == musicTrackId }?.bpm ?: 100
        return if (bpm > 0) (60_000L * 4L / bpm).coerceIn(900L, 4000L) else 2400L
    }

    private suspend fun buildClipsFromUris(
        uris: List<Pair<Uri, Boolean>>,
        photoDurationMs: Long
    ): List<TimelineClip> = withContext(Dispatchers.IO) {
        uris.mapIndexed { index, (uri, isVideo) ->
            val title = queryDisplayName(uri) ?: if (isVideo) "Klip Video ${index + 1}" else "Foto ${index + 1}"
            val durationMs = if (isVideo) extractVideoDurationMs(uri) else photoDurationMs
            TimelineClip(
                id = "clip_${UUID.randomUUID().toString().take(8)}",
                title = title.take(36),
                mediaType = if (isVideo) "video" else "photo",
                localUri = uri.toString(),
                startMs = 0L,
                endMs = durationMs,
                durationMs = durationMs
            )
        }
    }

    private fun extractVideoDurationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            durStr?.toLongOrNull()?.coerceIn(500L, 600_000L) ?: 6000L
        } catch (_: Exception) {
            6000L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx)?.substringBeforeLast(".") else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopPlayback()
        stopAuditionAudio()
        stopLiveSubtitleDictation()
        exportEngine.cancelExport()
    }

    companion object {
        fun factory(appContext: Context, currentUserId: String?): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val repository = if (!currentUserId.isNullOrBlank()) {
                        val databaseId = appContext.getString(com.example.R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        ProjectRepository(db)
                    } else {
                        null
                    }
                    val localStore = LocalProjectStore(appContext)
                    val prefs = StudioPreferences(appContext)
                    val audioEngine = StudioAudioEngine(appContext)
                    val exportEngine = VideoExportEngine(appContext, audioEngine)
                    return StudioViewModel(
                        appContext = appContext,
                        repository = repository,
                        localStore = localStore,
                        preferences = prefs,
                        audioEngine = audioEngine,
                        exportEngine = exportEngine,
                        currentUserId = currentUserId
                    ) as T
                }
            }
    }
}
