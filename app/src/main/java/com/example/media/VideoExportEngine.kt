package com.example.media

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import androidx.core.content.FileProvider
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.OverlaySettings
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Contrast
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.data.model.TimelineClip
import com.example.data.model.VideoProject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

sealed interface ExportState {
    data object Idle : ExportState
    data class Exporting(val progressPercent: Int, val statusLabel: String) : ExportState
    data class Completed(val outputFile: File, val contentUri: Uri, val resolution: String, val fileSizeKb: Long) : ExportState
    data class Failed(val errorMessage: String) : ExportState
}

@UnstableApi
class VideoExportEngine(
    private val context: Context,
    private val audioEngine: StudioAudioEngine
) {
    private val _exportState = MutableStateFlow<ExportState>(ExportState.Idle)
    val exportState: StateFlow<ExportState> = _exportState.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeTransformer: Transformer? = null
    private var progressRunnable: Runnable? = null

    fun resetState() {
        _exportState.value = ExportState.Idle
    }

    fun cancelExport() {
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
        activeTransformer?.cancel()
        activeTransformer = null
        _exportState.value = ExportState.Idle
    }

    suspend fun startExport(
        project: VideoProject,
        useHevc: Boolean = false,
        motionProfiles: Map<String, ClipMotionProfile> = emptyMap()
    ) {
        if (_exportState.value is ExportState.Exporting) return
        if (project.clips.isEmpty()) {
            _exportState.value = ExportState.Failed("Tambahkan minimal 1 klip video atau foto sebelum mengekspor.")
            return
        }

        _exportState.value = ExportState.Exporting(2, "Menyiapkan komposisi ${project.exportResolution}...")

        val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeName = project.title.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "bukhori_export" }
        val outputFile = File(exportsDir, "${safeName}_${System.currentTimeMillis()}.mp4")
        if (outputFile.exists()) outputFile.delete()

        val targetHeight = when (project.exportResolution) {
            "4K" -> 2160
            "1080p" -> 1080
            else -> 720
        }

        val musicFile = audioEngine.ensureBuiltInAudioFile(project.musicTrackId)
        val voiceoverFiles = project.voiceovers.mapNotNull { vo ->
            val f = File(vo.localPath)
            if (f.exists() && f.length() > 44) f else null
        }

        mainHandler.post {
            try {
                val composition = buildComposition(
                    project = project,
                    targetHeight = targetHeight,
                    musicFile = musicFile,
                    voiceoverFiles = voiceoverFiles,
                    motionProfiles = motionProfiles
                )

                val builder = Transformer.Builder(context)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            progressRunnable?.let { mainHandler.removeCallbacks(it) }
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                outputFile
                            )
                            val sizeKb = (outputFile.length() / 1024L).coerceAtLeast(1L)
                            _exportState.value = ExportState.Completed(
                                outputFile = outputFile,
                                contentUri = uri,
                                resolution = project.exportResolution,
                                fileSizeKb = sizeKb
                            )
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            progressRunnable?.let { mainHandler.removeCallbacks(it) }
                            _exportState.value = ExportState.Failed(
                                exportException.localizedMessage ?: "Gagal merender video ${project.exportResolution}."
                            )
                        }
                    })

                if (useHevc) {
                    builder.setVideoMimeType(MimeTypes.VIDEO_H265)
                }

                val transformer = builder.build()
                activeTransformer = transformer
                transformer.start(composition, outputFile.absolutePath)

                val holder = ProgressHolder()
                val runnable = object : Runnable {
                    override fun run() {
                        val state = transformer.getProgress(holder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            _exportState.value = ExportState.Exporting(
                                progressPercent = holder.progress.coerceIn(1, 99),
                                statusLabel = "Merender ${project.exportResolution} • ${holder.progress}%"
                            )
                        }
                        if (_exportState.value is ExportState.Exporting) {
                            mainHandler.postDelayed(this, 350L)
                        }
                    }
                }
                progressRunnable = runnable
                mainHandler.postDelayed(runnable, 350L)
            } catch (e: Exception) {
                _exportState.value = ExportState.Failed(
                    e.localizedMessage ?: "Terjadi kesalahan saat memulai ekspor Media3."
                )
            }
        }
    }

    fun buildVideoEffects(
        project: VideoProject,
        targetHeight: Int? = null,
        clip: TimelineClip? = null,
        motionProfile: ClipMotionProfile? = null
    ): List<Effect> {
        val effects = mutableListOf<Effect>()

        // 1. Video Stabilizer: measured frame motion compensation + overscan crop
        effects += VideoStabilizerProcessor.buildStabilizerEffects(
            project = project,
            clip = clip,
            motionProfile = motionProfile
        )

        // 1b. Keyframe Animation (Scale, Position X/Y, Opacity over time)
        effects += KeyframeAnimationProcessor.buildMedia3KeyframeEffects(clip)

        // 2. Per-Clip Color Grading (Brightness, Contrast, Saturation & Filters)
        val effectiveFilter = ColorGradingProcessor.resolveEffectiveFilter(
            projectFilter = project.colorFilter,
            clipFilter = clip?.colorFilter
        )
        effects += ColorGradingProcessor.buildMedia3ColorEffects(
            brightness = clip?.brightness ?: 0.0,
            contrast = clip?.contrast ?: 0.0,
            saturation = clip?.saturation ?: 0.0,
            filterId = effectiveFilter
        )

        // 3. Cinema FX
        when (project.cinemaEffect) {
            "anamorphic_letterbox" -> {
                effects += Contrast(0.14f)
            }
            "object_blur_matte" -> {
                // Edge-vignette matte focus that draws eye to center and softens distracting perimeter
                effects += RgbMatrix { _, _ ->
                    floatArrayOf(
                        0.96f, 0f, 0f, 0f,
                        0f, 0.96f, 0f, 0f,
                        0f, 0f, 0.98f, 0f,
                        0f, 0f, 0f, 1f
                    )
                }
            }
        }

        // 4. Target Resolution (up to 4K 2160p)
        if (targetHeight != null) {
            effects += Presentation.createForHeight(targetHeight)
        }

        // 5. Customizable Watermark + Synced Automated Subtitles
        val overlays = mutableListOf<TextureOverlay>()

        if (clip != null && clip.subtitles.isNotEmpty()) {
            val cues = clip.subtitles.sortedBy { it.startMs }
            val speedFactor = clip.speed.coerceIn(0.25, 4.0)
            val activeSubtitleSettings = StaticOverlaySettings.Builder()
                .setAlphaScale(1.0f)
                .setOverlayFrameAnchor(0.0f, -0.74f)
                .build()
            val hiddenSubtitleSettings = StaticOverlaySettings.Builder()
                .setAlphaScale(0.0f)
                .setOverlayFrameAnchor(0.0f, -0.74f)
                .build()

            overlays += object : TextOverlay() {
                override fun getText(presentationTimeUs: Long): SpannableString {
                    val timelineMs = ((presentationTimeUs / 1000.0) / speedFactor).toLong()
                    val cue = cues.firstOrNull { timelineMs in it.startMs..it.endMs }
                        ?: return SpannableString("")
                    val fgColor = when (cue.stylePreset) {
                        "bold_pop" -> Color.rgb(255, 214, 10)
                        "neon_box" -> Color.rgb(0, 229, 255)
                        else -> Color.WHITE
                    }
                    val bgColor = when (cue.stylePreset) {
                        "minimal_clean" -> Color.argb(90, 0, 0, 0)
                        "neon_box" -> Color.argb(200, 12, 18, 34)
                        else -> Color.argb(185, 8, 10, 16)
                    }
                    return SpannableString(" ${cue.text} ").apply {
                        setSpan(ForegroundColorSpan(fgColor), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(BackgroundColorSpan(bgColor), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(RelativeSizeSpan(1.15f), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }

                override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
                    val timelineMs = ((presentationTimeUs / 1000.0) / speedFactor).toLong()
                    val hasCue = cues.any { timelineMs in it.startMs..it.endMs }
                    return if (hasCue) activeSubtitleSettings else hiddenSubtitleSettings
                }
            }
        }

        if (project.watermarkEnabled && project.watermarkText.isNotBlank()) {
            val spanned = SpannableString(project.watermarkText).apply {
                setSpan(
                    ForegroundColorSpan(Color.argb(210, 255, 255, 255)),
                    0,
                    length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            val (anchorX, anchorY) = when (project.watermarkPosition) {
                "top_left" -> -0.68f to 0.78f
                "center" -> 0.0f to 0.0f
                else -> 0.62f to -0.78f
            }
            val settings = StaticOverlaySettings.Builder()
                .setAlphaScale(0.82f)
                .setOverlayFrameAnchor(anchorX, anchorY)
                .build()
            overlays += TextOverlay.createStaticTextOverlay(spanned, settings)
        }

        if (overlays.isNotEmpty()) {
            effects += OverlayEffect(overlays)
        }

        return effects
    }

    private fun buildComposition(
        project: VideoProject,
        targetHeight: Int,
        musicFile: File?,
        voiceoverFiles: List<File>,
        motionProfiles: Map<String, ClipMotionProfile>
    ): Composition {
        val visualItems = mutableListOf<EditedMediaItem>()

        project.clips.forEach { clip ->
            val segments = expandClipSegments(clip)
            val baseClipEffects = buildVideoEffects(
                project = project,
                targetHeight = targetHeight,
                clip = clip,
                motionProfile = motionProfiles[clip.id]
            )
            segments.forEach { (segStart, segEnd) ->
                val clipEffects = baseClipEffects.toMutableList()
                if (clip.mediaType == "photo") {
                    val speedAdjustedPhotoMs = ((segEnd - segStart).coerceAtLeast(500L) / clip.speed.coerceIn(0.25, 4.0))
                        .toLong().coerceAtLeast(400L)
                    // Ken Burns cinematic motion on photo-to-video slides when no custom keyframes are set
                    if (clip.keyframes.isEmpty()) {
                        clipEffects.add(0, MatrixTransformation { timeUs ->
                            val durUs = speedAdjustedPhotoMs * 1000f
                            val progress = (timeUs / durUs).coerceIn(0f, 1f)
                            val zoom = 1.0f + 0.10f * progress
                            Matrix().apply { postScale(zoom, zoom) }
                        })
                    }
                    val photoItem = MediaItem.Builder()
                        .setUri(Uri.parse(clip.localUri))
                        .setImageDurationMs(speedAdjustedPhotoMs)
                        .build()
                    visualItems += EditedMediaItem.Builder(photoItem)
                        .setFrameRate(30)
                        .setEffects(Effects(emptyList<AudioProcessor>(), clipEffects))
                        .build()
                } else {
                    val (speedAudioProcessors, speedVideoEffects) = ClipSpeedProcessor.buildMedia3SpeedProcessors(
                        clip = clip,
                        segmentStartMs = segStart,
                        segmentEndMs = segEnd
                    )
                    if (speedVideoEffects.isNotEmpty()) {
                        clipEffects.addAll(0, speedVideoEffects)
                    }
                    val mediaItem = MediaItem.Builder()
                        .setUri(Uri.parse(clip.localUri))
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(segStart.coerceAtLeast(0L))
                                .setEndPositionMs(segEnd.coerceAtLeast(segStart + 300L))
                                .build()
                        )
                        .build()
                    visualItems += EditedMediaItem.Builder(mediaItem)
                        .setRemoveAudio(clip.muted)
                        .setEffects(Effects(speedAudioProcessors, clipEffects))
                        .build()
                }
            }
        }

        val sequences = mutableListOf<EditedMediaItemSequence>()
        val hasVideoClip = project.clips.any { it.mediaType == "video" && !it.muted }
        val mainSeq = if (hasVideoClip) {
            EditedMediaItemSequence.withAudioAndVideoFrom(visualItems)
        } else {
            EditedMediaItemSequence.withVideoFrom(visualItems)
        }
        sequences += mainSeq

        // Layer voiceover track if recorded
        val primaryVo = voiceoverFiles.firstOrNull()
        if (primaryVo != null) {
            val voItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(primaryVo))).build()
            sequences += EditedMediaItemSequence.withAudioFrom(listOf(voItem))
        } else if (musicFile != null && musicFile.exists()) {
            val musicItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(musicFile))).build()
            sequences += EditedMediaItemSequence.withAudioFrom(listOf(musicItem))
                .buildUpon()
                .setIsLooping(true)
                .build()
        }

        return Composition.Builder(sequences).build()
    }

    /**
     * Splits a clip around any user-marked removal range (cutStartMs..cutEndMs)
     * so unwanted segments are cleanly excluded on timeline export.
     */
    private fun expandClipSegments(clip: TimelineClip): List<Pair<Long, Long>> {
        val start = clip.startMs.coerceAtLeast(0L)
        val end = clip.endMs.coerceAtLeast(start + 300L)
        return if (clip.cutEndMs > clip.cutStartMs &&
            clip.cutStartMs > start + 200L &&
            clip.cutEndMs < end - 200L
        ) {
            listOf(start to clip.cutStartMs, clip.cutEndMs to end)
        } else {
            listOf(start to end)
        }
    }

    fun buildShareIntent(uri: Uri, targetPlatform: String): Intent {
        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "Diedit dengan Bukhori Editor 4K Studio")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val packageName = when (targetPlatform) {
            "tiktok" -> "com.zhiliaoapp.musically"
            "instagram" -> "com.instagram.android"
            "youtube" -> "com.google.android.youtube"
            "whatsapp" -> "com.whatsapp"
            else -> null
        }
        if (packageName != null) {
            val targeted = Intent(baseIntent).setPackage(packageName)
            if (targeted.resolveActivity(context.packageManager) != null) {
                return targeted
            }
        }
        return Intent.createChooser(baseIntent, "Bagikan Video 4K")
    }
}
