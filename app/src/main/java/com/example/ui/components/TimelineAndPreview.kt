package com.example.ui.components

import android.content.Context
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.media.ClipMotionProfile
import com.example.media.ClipSpeedProcessor
import com.example.media.ColorGradingProcessor
import com.example.media.KeyframeAnimationProcessor
import com.example.media.RealTimeWaveformAudioProcessor
import com.example.media.StudioAudioEngine
import com.example.media.StudioCatalog
import com.example.media.VideoStabilizerProcessor
import com.example.data.model.SubtitleCue
import com.example.data.model.TimelineClip
import com.example.data.model.VideoProject
import com.example.data.model.VoiceoverTrack
import com.example.ui.theme.CoralRecord
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSync
import kotlin.math.abs
import kotlin.math.roundToInt

private val SubtitleAccent = Color(0xFFA855F7)

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun StudioPreviewStage(
    project: VideoProject,
    playheadMs: Long,
    totalDurationMs: Long,
    isPlaying: Boolean,
    motionProfiles: Map<String, ClipMotionProfile> = emptyMap(),
    bypassStabilizerPreview: Boolean = false,
    clipWaveforms: Map<String, List<Float>> = emptyMap(),
    waveformCacheKey: (TimelineClip, String) -> String = { clip, music ->
        "${clip.id}_${clip.startMs}_${clip.endMs}_${clip.muted}_$music"
    },
    onRequestWaveform: (TimelineClip?, String) -> Unit = { _, _ -> },
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleAspectRatio: () -> Unit
) {
    val context = LocalContext.current
    val activeClipLocation = remember(project.clips, playheadMs) {
        findClipLocationAtPlayhead(project.clips, playheadMs)
    }
    val activeClip = activeClipLocation?.first
    val clipStartOnTimelineMs = activeClipLocation?.second ?: 0L
    val localOffsetMs = activeClipLocation?.third ?: 0L

    val waveformProcessor = remember { RealTimeWaveformAudioProcessor() }
    val liveAudioAmp by waveformProcessor.liveAmplitude.collectAsStateWithLifecycle()
    val liveAudioDb by waveformProcessor.liveDb.collectAsStateWithLifecycle()

    val exoPlayer = remember {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(waveformProcessor))
                    .build()
            }
        }
        ExoPlayer.Builder(context, renderersFactory).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }

    LaunchedEffect(
        activeClip?.id,
        activeClip?.startMs,
        activeClip?.endMs,
        activeClip?.muted,
        project.musicTrackId
    ) {
        onRequestWaveform(activeClip, project.musicTrackId)
    }

    val effectiveFilter = remember(project.colorFilter, activeClip?.colorFilter) {
        ColorGradingProcessor.resolveEffectiveFilter(project.colorFilter, activeClip?.colorFilter)
    }

    val activeMotionProfile = activeClip?.let { motionProfiles[it.id] }
    val isStabilizationActive = activeClip?.isStabilizationActive(project.stabilizerEnabled) ?: project.stabilizerEnabled

    val evaluatedKeyframe = remember(activeClip?.keyframes, localOffsetMs) {
        KeyframeAnimationProcessor.evaluateAt(activeClip?.keyframes.orEmpty(), localOffsetMs)
    }

    LaunchedEffect(
        activeClip?.id,
        activeClip?.localUri,
        activeClip?.muted,
        effectiveFilter,
        activeClip?.brightness,
        activeClip?.contrast,
        activeClip?.saturation,
        isStabilizationActive,
        activeClip?.stabilizerSmoothness,
        activeClip?.stabilizerCropMargin,
        activeMotionProfile,
        bypassStabilizerPreview,
        activeClip?.keyframes
    ) {
        if (activeClip != null && activeClip.mediaType == "video") {
            val stabilizerEffects = VideoStabilizerProcessor.buildStabilizerEffects(
                project = project,
                clip = activeClip,
                motionProfile = activeMotionProfile,
                bypassForComparison = bypassStabilizerPreview
            )
            val keyframeEffects = KeyframeAnimationProcessor.buildMedia3KeyframeEffects(activeClip)
            val colorEffects = ColorGradingProcessor.buildClipPreviewEffects(project, activeClip)
            runCatching { exoPlayer.setVideoEffects(stabilizerEffects + keyframeEffects + colorEffects) }
            exoPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(activeClip.localUri)))
            exoPlayer.volume = if (activeClip.muted) 0f else 1f
            exoPlayer.prepare()
        } else {
            exoPlayer.stop()
        }
    }

    LaunchedEffect(isPlaying, activeClip?.id) {
        if (activeClip?.mediaType == "video") {
            exoPlayer.playWhenReady = isPlaying
        } else {
            exoPlayer.playWhenReady = false
        }
    }

    val evaluatedSpeed = remember(activeClip?.speed, activeClip?.speedMode, localOffsetMs, activeClip?.id) {
        if (activeClip == null) {
            1.0f
        } else {
            val dur = activeClip.effectiveDurationMs().coerceAtLeast(300L).toFloat()
            val progress = (localOffsetMs.toFloat() / dur).coerceIn(0f, 1f)
            ClipSpeedProcessor.evaluateSpeedAt(activeClip.speed, activeClip.speedMode, progress)
        }
    }

    LaunchedEffect(activeClip?.id, evaluatedSpeed, activeClip?.preserveAudioPitch) {
        if (activeClip?.mediaType == "video") {
            val pitch = if (activeClip.preserveAudioPitch) 1.0f else evaluatedSpeed.coerceIn(0.5f, 2.0f)
            runCatching {
                exoPlayer.playbackParameters = PlaybackParameters(evaluatedSpeed.coerceIn(0.25f, 4.0f), pitch)
            }
        }
    }

    val canvasRatio = when (project.aspectRatio) {
        "9:16" -> 9f / 16f
        "1:1" -> 1f
        "2.39:1" -> 2.39f
        else -> 16f / 9f
    }

    val colorMatrix = remember(
        effectiveFilter,
        activeClip?.brightness,
        activeClip?.contrast,
        activeClip?.saturation
    ) {
        ColorGradingProcessor.buildComposeColorMatrix(
            filterId = effectiveFilter,
            brightness = activeClip?.brightness ?: 0.0,
            contrast = activeClip?.contrast ?: 0.0,
            saturation = activeClip?.saturation ?: 0.0
        )
    }
    val kenBurnsScale by animateFloatAsState(
        targetValue = if (activeClip?.mediaType == "photo" && isPlaying && activeClip.keyframes.isEmpty()) 1.09f else 1.0f,
        animationSpec = tween(durationMillis = 1800),
        label = "ken_burns"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF07090D))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Preview Viewport
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(canvasRatio, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
                    .border(1.dp, Color(0xFF263042), RoundedCornerShape(14.dp))
            ) {
                if (activeClip == null) {
                    val tpl = StudioCatalog.templates.find { it.id == project.templateId }
                    Image(
                        painter = painterResource(
                            id = StudioCatalog.drawableForTemplate(tpl?.previewDrawableResName ?: "img_hero_studio")
                        ),
                        contentDescription = "Pratinjau studio kosong",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        colorFilter = colorMatrix?.let { ColorFilter.colorMatrix(it) }
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0x77000000)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Tambah video atau foto di timeline bawah",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                } else if (activeClip.mediaType == "video") {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                player = exoPlayer
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                if (activeClip.keyframes.isNotEmpty()) {
                                    scaleX = evaluatedKeyframe.scale
                                    scaleY = evaluatedKeyframe.scale
                                    translationX = evaluatedKeyframe.positionX * size.width
                                    translationY = evaluatedKeyframe.positionY * size.height
                                }
                            }
                    )
                } else {
                    val photoScale = if (activeClip.keyframes.isNotEmpty()) evaluatedKeyframe.scale else kenBurnsScale
                    AsyncImage(
                        model = Uri.parse(activeClip.localUri),
                        contentDescription = activeClip.title,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = photoScale
                                scaleY = photoScale
                                translationX = evaluatedKeyframe.positionX * size.width
                                translationY = evaluatedKeyframe.positionY * size.height
                                alpha = evaluatedKeyframe.opacity
                            },
                        contentScale = ContentScale.Crop,
                        colorFilter = colorMatrix?.let { ColorFilter.colorMatrix(it) }
                    )
                }

                // Smooth keyframe opacity veil for video clips (SurfaceView compatible)
                if (activeClip != null && activeClip.mediaType == "video" && activeClip.keyframes.isNotEmpty() && evaluatedKeyframe.opacity < 0.995f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = (1f - evaluatedKeyframe.opacity).coerceIn(0f, 1f)))
                    )
                }

                // Anamorphic 2.39:1 Letterbox Bars
                if (project.cinemaEffect == "anamorphic_letterbox") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(18.dp)
                            .align(Alignment.TopCenter)
                            .background(Color.Black)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(18.dp)
                            .align(Alignment.BottomCenter)
                            .background(Color.Black)
                    )
                }

                // Stabilizer & Active Filter HUD
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isStabilizationActive) {
                        val hudColor = if (bypassStabilizerPreview) CoralRecord else EmeraldSync
                        val reductionSuffix = if (!bypassStabilizerPreview && (activeClip?.shakeReductionPercent ?: 0) > 0) {
                            " -${activeClip!!.shakeReductionPercent}%"
                        } else ""
                        val hudText = if (bypassStabilizerPreview) "ASLI (COMPARE)" else "STABIL$reductionSuffix"
                        Surface(
                            color = Color(0xAA0B0E14),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.testTag("preview_stabilizer_hud")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Vibration,
                                    contentDescription = null,
                                    tint = hudColor,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(hudText, style = MaterialTheme.typography.labelSmall, color = hudColor)
                            }
                        }
                    }
                    val hasGradingAdjustments = activeClip != null && (
                        abs(activeClip.brightness) > 0.005 ||
                            abs(activeClip.contrast) > 0.005 ||
                            abs(activeClip.saturation) > 0.005
                        )
                    if (activeClip != null && activeClip.hasCustomSpeed()) {
                        val speedColor = if (evaluatedSpeed < 1.0f) CyanPulse else Color(0xFFFFB347)
                        val modeLabel = when {
                            evaluatedSpeed < 0.96f -> "SLOW"
                            evaluatedSpeed > 3.2f -> "TIMELAPSE"
                            evaluatedSpeed > 1.04f -> "FAST"
                            else -> "RAMP"
                        }
                        Surface(
                            color = Color(0xAA0B0E14),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.testTag("preview_speed_hud")
                        ) {
                            Text(
                                text = "${ClipSpeedProcessor.formatMultiplier(evaluatedSpeed.toDouble())} $modeLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = speedColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (activeClip != null && activeClip.keyframes.isNotEmpty()) {
                        Surface(
                            color = Color(0xAA0B0E14),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.testTag("preview_keyframe_hud")
                        ) {
                            Text(
                                text = "◆ KF ${activeClip.keyframes.size} • ${String.format("%.1f", evaluatedKeyframe.scale)}x",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanPulse,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (activeClip != null && activeClip.subtitles.isNotEmpty()) {
                        Surface(
                            color = Color(0xAA0B0E14),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.testTag("preview_subtitle_hud")
                        ) {
                            Text(
                                text = "CC ${activeClip.subtitles.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SubtitleAccent,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (effectiveFilter != "original" || hasGradingAdjustments) {
                        val badgeText = buildString {
                            if (effectiveFilter != "original") {
                                append(effectiveFilter.uppercase())
                            } else {
                                append("GRADE")
                            }
                            if (hasGradingAdjustments && activeClip != null) {
                                val bVal = (activeClip.brightness * 100.0).roundToInt()
                                val cVal = (activeClip.contrast * 100.0).roundToInt()
                                val sVal = (activeClip.saturation * 100.0).roundToInt()
                                append(" • B:$bVal C:$cVal S:$sVal")
                            }
                        }
                        Surface(
                            color = Color(0xAA0B0E14),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.testTag("preview_color_hud")
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFFFB347),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                // Live Synced Subtitle Overlay
                val activeSubtitleCue = remember(activeClip?.subtitles, localOffsetMs) {
                    activeClip?.subtitles?.firstOrNull { localOffsetMs in it.startMs..it.endMs }
                }
                if (activeSubtitleCue != null) {
                    val bottomOffset = if (project.cinemaEffect == "anamorphic_letterbox") 24.dp else 14.dp
                    val (bgColor, fgColor, borderColor) = when (activeSubtitleCue.stylePreset) {
                        "bold_pop" -> Triple(Color(0xD80A0D12), Color(0xFFFFD60A), Color(0x66FFD60A))
                        "neon_box" -> Triple(Color(0xDD0B1222), CyanPulse, CyanPulse.copy(alpha = 0.7f))
                        "minimal_clean" -> Triple(Color(0x55000000), Color.White, Color.Transparent)
                        else -> Triple(Color(0xCC090C12), Color.White, Color.White.copy(alpha = 0.22f))
                    }
                    Surface(
                        color = bgColor,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 14.dp, vertical = bottomOffset)
                            .then(
                                if (borderColor != Color.Transparent) {
                                    Modifier.border(1.dp, borderColor, RoundedCornerShape(8.dp))
                                } else Modifier
                            )
                            .testTag("preview_subtitle_overlay")
                    ) {
                        Text(
                            text = activeSubtitleCue.text,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = fgColor,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                // Live Customizable Watermark Overlay
                if (project.watermarkEnabled && project.watermarkText.isNotBlank()) {
                    val wmAlignment = when (project.watermarkPosition) {
                        "top_left" -> Alignment.TopStart
                        "center" -> Alignment.Center
                        else -> Alignment.BottomEnd
                    }
                    Surface(
                        color = Color(0x66000000),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(wmAlignment)
                            .padding(horizontal = 10.dp, vertical = 22.dp)
                    ) {
                        Text(
                            text = project.watermarkText,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }

        // Real-Time Media3 Audio Waveform Visualizer beneath the video preview window
        val activeWaveformBars = remember(activeClip, project.musicTrackId, clipWaveforms) {
            if (activeClip != null) {
                clipWaveforms[waveformCacheKey(activeClip, project.musicTrackId)].orEmpty()
            } else {
                emptyList()
            }
        }
        Media3AudioWaveformVisualizer(
            amplitudes = activeWaveformBars,
            liveAmplitude = liveAudioAmp,
            liveDb = liveAudioDb,
            isPlaying = isPlaying,
            isMuted = activeClip?.muted == true,
            sourceLabel = when {
                activeClip == null -> "TANPA KLIP"
                activeClip.muted && project.musicTrackId == "none" -> "AUDIO BISU"
                activeClip.mediaType == "video" && !activeClip.muted -> "AUDIO KLIP"
                project.musicTrackId != "none" -> "MUSIK LATAR"
                else -> "AUDIO"
            },
            localOffsetMs = localOffsetMs,
            clipDurationMs = activeClip?.effectiveDurationMs() ?: 0L,
            onSeekWithinClip = { fraction ->
                val clipDur = activeClip?.effectiveDurationMs() ?: totalDurationMs
                if (clipDur > 0L) {
                    val target = clipStartOnTimelineMs + (fraction.coerceIn(0f, 1f) * clipDur).toLong()
                    onSeek(target)
                }
            }
        )

        // Transport Controls + Timecode + Aspect Ratio
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onTogglePlay,
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .testTag("play_pause_button")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Jeda pratinjau" else "Putar pratinjau",
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }

            Text(
                text = "${formatMs(playheadMs)} / ${formatMs(totalDurationMs)}",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White
            )

            Slider(
                value = playheadMs.toFloat().coerceIn(0f, totalDurationMs.coerceAtLeast(1000L).toFloat()),
                onValueChange = { onSeek(it.toLong()) },
                valueRange = 0f..totalDurationMs.coerceAtLeast(1000L).toFloat(),
                modifier = Modifier.weight(1f)
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .clickable(onClick = onCycleAspectRatio)
                    .testTag("aspect_ratio_pill")
            ) {
                Text(
                    text = project.aspectRatio,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun Media3AudioWaveformVisualizer(
    amplitudes: List<Float>,
    liveAmplitude: Float,
    liveDb: Float,
    isPlaying: Boolean,
    isMuted: Boolean,
    sourceLabel: String,
    localOffsetMs: Long,
    clipDurationMs: Long,
    onSeekWithinClip: (Float) -> Unit
) {
    val barCount = 64
    val progress = if (clipDurationMs > 0L) {
        (localOffsetMs.toFloat() / clipDurationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val dbText = if (isPlaying && !isMuted && liveAmplitude > 0.01f) {
        "${liveDb.roundToInt()} dB"
    } else if (isMuted) {
        "MUTED"
    } else {
        "READY"
    }

    Surface(
        color = Color(0xFF0E131D),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFF1F2A3C), RoundedCornerShape(10.dp))
            .testTag("media3_waveform_visualizer")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = "Visualisasi Gelombang Audio Media3",
                        tint = if (isPlaying && !isMuted) EmeraldSync else CyanPulse,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "WAVEFORM • $sourceLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFCBD5E1)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Compact live Media3 AudioSink VU meter
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color(0xFF1E293B))
                    ) {
                        val vuFraction = if (isMuted) 0f else liveAmplitude.coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(vuFraction)
                                .background(
                                    if (vuFraction > 0.8f) CoralRecord else EmeraldSync
                                )
                        )
                    }
                    Text(
                        text = dbText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isPlaying && !isMuted && liveAmplitude > 0.01f) EmeraldSync else Color(0xFF94A3B8)
                    )
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .pointerInput(clipDurationMs) {
                        detectTapGestures { offset ->
                            if (size.width > 0) {
                                onSeekWithinClip((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                    .pointerInput(clipDurationMs) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            if (size.width > 0) {
                                onSeekWithinClip((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
            ) {
                val width = size.width
                val height = size.height
                val midY = height / 2f
                val step = width / barCount.toFloat()
                val barW = (step * 0.58f).coerceAtLeast(2f)
                val playheadIdx = (progress * (barCount - 1)).roundToInt()

                for (i in 0 until barCount) {
                    val baseAmp = if (amplitudes.isNotEmpty()) {
                        val srcIdx = ((i.toFloat() / barCount) * amplitudes.size)
                            .toInt()
                            .coerceIn(0, amplitudes.lastIndex)
                        amplitudes[srcIdx]
                    } else if (isPlaying && !isMuted && liveAmplitude > 0.02f) {
                        val dist = abs(i - playheadIdx)
                        val wave = (1f - (dist / 22f)).coerceIn(0.12f, 1f)
                        (0.1f + liveAmplitude * wave * 0.8f).coerceIn(0.08f, 1f)
                    } else {
                        0.10f
                    }

                    val liveBoost = if (isPlaying && !isMuted) {
                        val proximity = (1f - (abs(i - playheadIdx) / 5f)).coerceIn(0f, 1f)
                        liveAmplitude * proximity * 0.45f
                    } else 0f

                    val finalAmp = if (isMuted) 0.08f else (baseAmp + liveBoost).coerceIn(0.08f, 1f)
                    val barH = (finalAmp * height).coerceIn(3f, height)
                    val barColor = when {
                        isMuted -> Color(0xFF334155)
                        i <= playheadIdx -> if (abs(i - playheadIdx) <= 2 && isPlaying) EmeraldSync else CyanPulse
                        else -> Color(0xFF3B4A62)
                    }
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(i * step + (step - barW) / 2f, midY - barH / 2f),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                    )
                }

                // Active Playhead Cursor Line
                val cursorX = (progress * width).coerceIn(1f, (width - 1f).coerceAtLeast(1f))
                drawLine(
                    color = Color.White,
                    start = Offset(cursorX, 0f),
                    end = Offset(cursorX, height),
                    strokeWidth = 2.5f
                )
            }
        }
    }
}

@Composable
fun MultiTrackTimelineDeck(
    project: VideoProject,
    selectedClipId: String?,
    onSelectClip: (String) -> Unit,
    onAddMediaClick: () -> Unit,
    onJumpToVoiceoverTab: () -> Unit,
    onJumpToSubtitleTab: () -> Unit = {},
    onSelectSubtitleCue: (String, SubtitleCue) -> Unit = { _, _ -> }
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Track 1: Video / Foto Clips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .height(52.dp)
                    .clickable(onClick = onAddMediaClick)
                    .testTag("add_media_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Tambah klip", tint = MaterialTheme.colorScheme.primary)
                    Text("Tambah", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }

            project.clips.forEachIndexed { index, clip ->
                val isSelected = clip.id == selectedClipId
                val widthDp = ((clip.effectiveDurationMs() / 1000f) * 34f).coerceIn(78f, 190f).dp
                Surface(
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .width(widthDp)
                        .height(52.dp)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectClip(clip.id) }
                        .testTag("timeline_clip_${clip.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (clip.mediaType == "video") Icons.Rounded.Movie else Icons.Rounded.Photo,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = clip.title,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = buildString {
                                    append(formatMs(clip.effectiveDurationMs()))
                                    if (clip.hasCustomSpeed()) {
                                        append(" • ${ClipSpeedProcessor.formatMultiplier(clip.speed)}")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (clip.hasCustomSpeed()) CyanPulse else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (clip.hasSubtitles()) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(SubtitleAccent)
                                    )
                                }
                                if (clip.hasKeyframes()) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(CyanPulse)
                                    )
                                }
                                if (clip.isStabilizationActive(project.stabilizerEnabled)) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(EmeraldSync)
                                    )
                                }
                                if (clip.hasCustomColorGrading()) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFFFB347))
                                    )
                                }
                            }
                        }
                    }
                }
                if (index < project.clips.lastIndex) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = "Transisi ${project.transitionStyle}",
                        tint = CyanPulse,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Track 2: Voiceover Narasi 🎙️ with Waveform Bars
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = CoralRecord.copy(alpha = 0.16f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .height(38.dp)
                    .clickable(onClick = onJumpToVoiceoverTab)
                    .testTag("timeline_voiceover_track_cta")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null, tint = CoralRecord, modifier = Modifier.size(15.dp))
                    Text(
                        text = if (project.voiceovers.isEmpty()) "+ Rekam Voiceover" else "Voiceover (${project.voiceovers.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = CoralRecord
                    )
                }
            }

            project.voiceovers.forEach { vo ->
                VoiceoverTimelineBlock(vo = vo, onClick = onJumpToVoiceoverTab)
            }
        }

        // Track 3: Music & SFX Strip
        val activeMusicTitle = StudioAudioEngine.BUILT_IN_AUDIO_PRESETS
            .find { it.id == project.musicTrackId }?.title ?: "Audio Kustom"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Musik: $activeMusicTitle",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    if (project.beatSyncEnabled) {
                        Text(
                            text = "BEAT-SYNC",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Track 4: Automated Subtitle / CC Strip
        val allSubtitles = remember(project.clips) {
            project.clips.flatMap { clip -> clip.subtitles.map { cue -> clip.id to cue } }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = SubtitleAccent.copy(alpha = 0.16f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .height(34.dp)
                    .clickable(onClick = onJumpToSubtitleTab)
                    .testTag("timeline_subtitle_track_cta")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Rounded.ClosedCaption,
                        contentDescription = null,
                        tint = SubtitleAccent,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (allSubtitles.isEmpty()) "+ Auto Subtitle" else "Subtitle (${allSubtitles.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = SubtitleAccent
                    )
                }
            }

            allSubtitles.forEach { (clipId, cue) ->
                val cueWidth = (((cue.endMs - cue.startMs) / 1000f) * 44f).coerceIn(96f, 200f).dp
                Surface(
                    color = SubtitleAccent.copy(alpha = 0.22f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .width(cueWidth)
                        .height(34.dp)
                        .border(1.dp, SubtitleAccent.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .clickable {
                            onSelectSubtitleCue(clipId, cue)
                            onJumpToSubtitleTab()
                        }
                        .testTag("timeline_subtitle_cue_${cue.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = cue.text,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceoverTimelineBlock(vo: VoiceoverTrack, onClick: () -> Unit) {
    val blockWidth = ((vo.durationMs / 1000f) * 32f).coerceIn(110f, 220f).dp
    Surface(
        color = CoralRecord.copy(alpha = 0.22f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .width(blockWidth)
            .height(38.dp)
            .border(1.dp, CoralRecord.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = vo.title,
                style = MaterialTheme.typography.labelSmall,
                color = CoralRecord,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Canvas(
                modifier = Modifier
                    .width(44.dp)
                    .height(20.dp)
            ) {
                val peaks = vo.waveformPeaks.ifEmpty { listOf(0.3, 0.7, 0.5, 0.9, 0.4, 0.6) }
                val step = size.width / peaks.size.coerceAtLeast(1)
                peaks.take(12).forEachIndexed { idx, p ->
                    val h = (p.toFloat() * size.height).coerceIn(3f, size.height)
                    drawRoundRect(
                        color = CoralRecord,
                        topLeft = Offset(idx * step, (size.height - h) / 2f),
                        size = Size((step * 0.6f).coerceAtLeast(2f), h),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }
            }
        }
    }
}

private fun findClipLocationAtPlayhead(
    clips: List<TimelineClip>,
    playheadMs: Long
): Triple<TimelineClip, Long, Long>? {
    var cursor = 0L
    for (clip in clips) {
        val dur = clip.effectiveDurationMs()
        if (playheadMs < cursor + dur) {
            return Triple(clip, cursor, playheadMs - cursor)
        }
        cursor += dur
    }
    return clips.lastOrNull()?.let { last ->
        val lastStart = (cursor - last.effectiveDurationMs()).coerceAtLeast(0L)
        Triple(last, lastStart, 0L)
    }
}
