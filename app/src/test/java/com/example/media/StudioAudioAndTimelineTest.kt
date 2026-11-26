package com.example.media

import android.content.Context
import androidx.media3.common.C
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.LocalProjectStore
import com.example.data.model.ClipKeyframe
import com.example.data.model.SubtitleCue
import com.example.data.model.TimelineClip
import com.example.data.model.VideoProject
import com.example.data.model.VoiceoverTrack
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StudioAudioAndTimelineTest {

    @Test
    fun timelineClip_effectiveDuration_respectsSpeedAndRemovedSegment() {
        val clip = TimelineClip(
            id = "c1",
            title = "Klip Test",
            mediaType = "video",
            localUri = "content://test/1",
            startMs = 1000L,
            endMs = 9000L,
            durationMs = 10000L,
            speed = 2.0,
            cutStartMs = 3000L,
            cutEndMs = 5000L
        )
        // Base = 8000ms, removed = 2000ms -> 6000ms at 2.0x = 3000ms
        assertEquals(3000L, clip.effectiveDurationMs())
    }

    @Test
    fun studioAudioEngine_generatesValidWavPresetFile() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = StudioAudioEngine(context)
        val wav = engine.ensureBuiltInAudioFile("cinema_horizon")
        assertNotNull(wav)
        assertTrue(wav!!.exists())
        assertTrue(wav.length() > 44L)
        val header = wav.inputStream().use { stream ->
            ByteArray(4).also { stream.read(it) }
        }
        assertEquals("RIFF", String(header, Charsets.US_ASCII))
    }

    @Test
    fun colorGradingProcessor_buildsEffectsAndMatrixForAdjustedClip() {
        val clip = TimelineClip(
            id = "c2",
            title = "Scene 2",
            mediaType = "video",
            localUri = "content://test/2",
            brightness = 0.25,
            contrast = 0.30,
            saturation = -0.40,
            colorFilter = "teal_orange"
        )
        assertTrue(clip.hasCustomColorGrading())
        val map = clip.toMap()
        assertEquals(0.25, map["brightness"])
        assertEquals(0.30, map["contrast"])
        assertEquals(-0.40, map["saturation"])
        assertEquals("teal_orange", map["colorFilter"])

        val resolved = ColorGradingProcessor.resolveEffectiveFilter("kodak_warm", clip.colorFilter)
        assertEquals("teal_orange", resolved)
        assertEquals("kodak_warm", ColorGradingProcessor.resolveEffectiveFilter("kodak_warm", "inherit"))

        val effects = ColorGradingProcessor.buildMedia3ColorEffects(
            brightness = clip.brightness,
            contrast = clip.contrast,
            saturation = clip.saturation,
            filterId = resolved
        )
        // teal_orange adds 2 effects (Contrast + HslAdjustment), plus Sat + Contrast + Brightness = 5
        assertEquals(5, effects.size)

        val matrix = ColorGradingProcessor.buildComposeColorMatrix(
            filterId = resolved,
            brightness = clip.brightness,
            contrast = clip.contrast,
            saturation = clip.saturation
        )
        assertNotNull(matrix)
    }

    @Test
    fun videoStabilizerProcessor_smoothsShakyTrajectoryAndBuildsEffects() {
        // Simulated alternating hand jitter across 12 frames
        val jitterSteps = (0 until 12).map { idx ->
            val dx = if (idx == 0) 0f else if (idx % 2 == 0) 0.025f else -0.025f
            val dy = if (idx == 0) 0f else if (idx % 2 == 0) -0.018f else 0.018f
            Triple(idx * 250_000L, dx, dy)
        }
        val profile = VideoStabilizerProcessor.smoothTrajectoryAndComputeCorrection(
            clipId = "clip_shaky",
            stepDeltas = jitterSteps,
            smoothness = 0.85,
            cropMargin = 0.12,
            analyzedRealFrames = true
        )
        assertEquals(12, profile.samples.size)
        assertTrue(profile.residualShakeRms < profile.rawShakeRms)
        assertTrue(profile.reductionPercent >= 30)

        val clip = TimelineClip(
            id = "clip_shaky",
            title = "Handheld Walk",
            mediaType = "video",
            stabilized = true,
            stabilizerMode = "cinema_gimbal",
            stabilizerSmoothness = 0.85,
            stabilizerCropMargin = 0.12,
            shakeReductionPercent = profile.reductionPercent
        )
        val map = clip.toMap()
        assertEquals(true, map["stabilized"])
        assertEquals("cinema_gimbal", map["stabilizerMode"])

        val project = com.example.data.model.VideoProject(stabilizerEnabled = true)
        val effects = VideoStabilizerProcessor.buildStabilizerEffects(
            project = project,
            clip = clip,
            motionProfile = profile,
            bypassForComparison = false
        )
        assertEquals(2, effects.size)

        val bypassed = VideoStabilizerProcessor.buildStabilizerEffects(
            project = project,
            clip = clip,
            motionProfile = profile,
            bypassForComparison = true
        )
        assertTrue(bypassed.isEmpty())
    }

    @Test
    fun keyframeAnimationProcessor_interpolatesPropertiesAndBuildsEffects() {
        val keyframes = listOf(
            com.example.data.model.ClipKeyframe(
                id = "kf1",
                timeOffsetMs = 0L,
                scale = 1.0,
                positionX = -0.2,
                positionY = 0.0,
                opacity = 0.0,
                easing = "linear"
            ),
            com.example.data.model.ClipKeyframe(
                id = "kf2",
                timeOffsetMs = 2000L,
                scale = 2.0,
                positionX = 0.2,
                positionY = 0.4,
                opacity = 1.0,
                easing = "linear"
            )
        )
        val mid = KeyframeAnimationProcessor.evaluateAt(keyframes, 1000L)
        assertEquals(1.5f, mid.scale, 0.01f)
        assertEquals(0.0f, mid.positionX, 0.01f)
        assertEquals(0.2f, mid.positionY, 0.01f)
        assertEquals(0.5f, mid.opacity, 0.01f)

        val clampedBefore = KeyframeAnimationProcessor.evaluateAt(keyframes, 0L)
        assertEquals(1.0f, clampedBefore.scale, 0.01f)
        assertEquals(0.0f, clampedBefore.opacity, 0.01f)

        val clip = TimelineClip(id = "c_kf", keyframes = keyframes)
        assertTrue(clip.hasKeyframes())
        val map = clip.toMap()
        assertEquals(2, (map["keyframes"] as List<*>).size)

        val effects = KeyframeAnimationProcessor.buildMedia3KeyframeEffects(clip)
        assertEquals(2, effects.size) // MatrixTransformation + RgbMatrix opacity

        val preset = KeyframeAnimationProcessor.generatePresetKeyframes("fade_zoom_reveal", 4000L)
        assertEquals(3, preset.size)
    }

    @Test
    fun subtitleTranscriptionEngine_detectsSpeechWindowsAndAlignsTranscript() {
        val sampleRate = 16000
        val totalDurationMs = 4000L
        val samples = ShortArray(sampleRate * 4)
        // Generate two vocal bursts: 0.4s..1.4s and 2.2s..3.5s
        for (i in (sampleRate * 4 / 10) until (sampleRate * 14 / 10)) {
            samples[i] = (kotlin.math.sin(i * 0.08) * 14000).toInt().toShort()
        }
        for (i in (sampleRate * 22 / 10) until (sampleRate * 35 / 10)) {
            samples[i] = (kotlin.math.sin(i * 0.09) * 14000).toInt().toShort()
        }

        val windows = SubtitleTranscriptionEngine.detectSpeechWindows(
            pcmSamples = samples,
            sampleRateHz = sampleRate,
            totalDurationMs = totalDurationMs
        )
        assertEquals(2, windows.size)
        assertTrue(windows[0].startMs in 200L..600L)
        assertTrue(windows[1].startMs in 2000L..2400L)

        val cues = SubtitleTranscriptionEngine.alignTranscriptToWindows(
            transcriptText = "Selamat datang di Bukhori Studio. Mari mulai mengedit video sinematik Anda!",
            windows = windows,
            clipDurationMs = totalDurationMs,
            stylePreset = "bold_pop",
            languageTag = "id-ID"
        )
        assertTrue(cues.size >= 2)
        assertTrue(cues.all { it.startMs < it.endMs && it.stylePreset == "bold_pop" })

        val clip = TimelineClip(id = "c_sub", subtitles = cues)
        assertTrue(clip.hasSubtitles())
        val map = clip.toMap()
        assertEquals(cues.size, (map["subtitles"] as List<*>).size)
    }

    @Test
    fun clipSpeedProcessor_evaluatesSlowFastRampsAndBuildsMedia3Processors() {
        val slowClip = TimelineClip(
            id = "c_slow",
            mediaType = "video",
            startMs = 0L,
            endMs = 8000L,
            durationMs = 8000L,
            speed = 0.5,
            speedMode = "uniform",
            preserveAudioPitch = true
        )
        assertTrue(slowClip.hasCustomSpeed())
        assertEquals(16000L, slowClip.effectiveDurationMs())
        assertEquals("0.5x", ClipSpeedProcessor.formatMultiplier(slowClip.speed))

        val fastClip = slowClip.copy(id = "c_fast", speed = 4.0, speedMode = "ramp_pulse")
        assertEquals(2000L, fastClip.effectiveDurationMs())
        assertEquals("4.0x", ClipSpeedProcessor.formatMultiplier(fastClip.speed))
        assertEquals(1.0f, ClipSpeedProcessor.evaluateSpeedAt(4.0, "ramp_pulse", 0.0f), 0.01f)
        assertEquals(4.0f, ClipSpeedProcessor.evaluateSpeedAt(4.0, "ramp_pulse", 0.5f), 0.01f)

        val (audioProcs, videoEffects) = ClipSpeedProcessor.buildMedia3SpeedProcessors(fastClip, 0L, 8000L)
        assertEquals(1, audioProcs.size)
        assertEquals(1, videoEffects.size)

        val map = fastClip.toMap()
        assertEquals(4.0, map["speed"])
        assertEquals("ramp_pulse", map["speedMode"])
        assertEquals(true, map["preserveAudioPitch"])
    }

    @Test
    fun media3WaveformProcessor_computesRmsAndBucketizesEnvelope() {
        // 16-bit PCM buffer (~0.5 amplitude)
        val pcm16 = ByteBuffer.allocateDirect(64 * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 64) {
            pcm16.putShort((16384 * kotlin.math.sin(i * 0.25)).toInt().toShort())
        }
        pcm16.flip()
        val rms16 = RealTimeWaveformAudioProcessor.computeBufferRms(pcm16, C.ENCODING_PCM_16BIT)
        assertTrue(rms16 in 0.20f..0.55f)

        // Float PCM buffer (~0.75 peak sine)
        val pcmFloat = ByteBuffer.allocateDirect(64 * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 64) {
            pcmFloat.putFloat(0.75f * kotlin.math.sin(i * 0.25).toFloat())
        }
        pcmFloat.flip()
        val rmsFloat = RealTimeWaveformAudioProcessor.computeBufferRms(pcmFloat, C.ENCODING_PCM_FLOAT)
        assertTrue(rmsFloat in 0.35f..0.75f)

        // Bucketization normalizes into 64 bars with relative peaks preserved
        val samples = (0 until 512).map { idx ->
            if (idx in 200..280) 0.9f else 0.15f
        }
        val buckets = Media3AudioWaveformExtractor.bucketizeAmplitudes(samples, 64)
        assertEquals(64, buckets.size)
        assertTrue(buckets.all { it in 0.06f..1.0f })
        assertTrue(buckets[30] > buckets[5])
    }

    @Test
    fun localProjectStore_persistsFullVersionProjectsWithoutAuth() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = LocalProjectStore(context)
        val clip = TimelineClip(
            id = "clip_local_1",
            title = "Clip Full Version",
            mediaType = "video",
            localUri = "content://media/1",
            speed = 2.0,
            speedMode = "ramp_ease_in",
            stabilized = true,
            keyframes = listOf(ClipKeyframe(id = "kf_1", timeOffsetMs = 500L, scale = 1.4)),
            subtitles = listOf(SubtitleCue(id = "sub_1", startMs = 0L, endMs = 1200L, text = "Halo Studio"))
        )
        val project = VideoProject(
            title = "Film Offline 4K",
            exportResolution = "4K",
            clips = listOf(clip),
            voiceovers = listOf(VoiceoverTrack(id = "vo_1", title = "Narasi 1", durationMs = 2400L))
        )
        val createdId = store.createProject(project).getOrThrow()

        // Reload fresh LocalProjectStore instance from disk to verify JSON persistence
        val reloadedStore = LocalProjectStore(context)
        val list = reloadedStore.projectsFlow.first()
        val restored = list.find { it.id == createdId }
        assertNotNull(restored)
        assertEquals("Film Offline 4K", restored!!.title)
        assertEquals(LocalProjectStore.LOCAL_OWNER_ID, restored.ownerId)
        assertEquals(2.0, restored.clips.first().speed, 0.001)
        assertEquals("ramp_ease_in", restored.clips.first().speedMode)
        assertTrue(restored.clips.first().stabilized)
        assertEquals(1, restored.clips.first().keyframes.size)
        assertEquals(1, restored.clips.first().subtitles.size)
        assertEquals(1, restored.voiceovers.size)

        // Update & delete
        reloadedStore.updateProject(restored.copy(title = "Film Offline Revised"), "Revisi judul").getOrThrow()
        assertEquals("Film Offline Revised", reloadedStore.observeProject(createdId).first()?.title)

        reloadedStore.deleteProject(createdId).getOrThrow()
        assertTrue(reloadedStore.projectsFlow.first().none { it.id == createdId })
    }
}
