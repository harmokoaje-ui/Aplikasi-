package com.example.media

import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Effects
import com.example.data.model.TimelineClip
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

data class SpeedPresetOption(
    val multiplier: Double,
    val label: String,
    val categoryTag: String
)

/**
 * Evaluates slow-motion / fast-motion playback speed multipliers and builds
 * synchronized Media3 audio & video speed-changing effects for Transformer export
 * and live ExoPlayer preview.
 */
object ClipSpeedProcessor {

    val PRESET_SPEEDS = listOf(
        SpeedPresetOption(0.25, "0.25x", "Ultra Slow"),
        SpeedPresetOption(0.5, "0.5x", "Slow-Mo"),
        SpeedPresetOption(0.75, "0.75x", "Halus"),
        SpeedPresetOption(1.0, "1.0x", "Normal"),
        SpeedPresetOption(1.5, "1.5x", "Cepat"),
        SpeedPresetOption(2.0, "2.0x", "Fast-Mo"),
        SpeedPresetOption(4.0, "4.0x", "Timelapse")
    )

    fun formatMultiplier(speed: Double): String {
        val clamped = speed.coerceIn(0.25, 4.0)
        return when {
            abs(clamped - 0.25) < 0.02 -> "0.25x"
            abs(clamped - 0.75) < 0.02 -> "0.75x"
            abs(clamped - 1.25) < 0.02 -> "1.25x"
            abs(clamped - clamped.toInt()) < 0.03 -> "${clamped.toInt()}.0x"
            else -> String.format("%.1fx", clamped)
        }
    }

    fun speedCategoryLabel(speed: Double, speedMode: String = "uniform"): String {
        val base = when {
            speed < 0.45 -> "Ultra Slow-Mo"
            speed < 0.96 -> "Slow-Motion"
            speed > 3.2 -> "Timelapse Ekstrem"
            speed > 1.04 -> "Fast-Motion"
            else -> "Kecepatan Normal"
        }
        return if (speedMode != "uniform" && abs(speed - 1.0) > 0.01) {
            "$base • Ramp"
        } else {
            base
        }
    }

    fun evaluateSpeedAt(
        baseSpeed: Double,
        speedMode: String,
        normalizedProgress: Float
    ): Float {
        val target = baseSpeed.coerceIn(0.25, 4.0).toFloat()
        val p = normalizedProgress.coerceIn(0f, 1f)
        val raw = when (speedMode) {
            "ramp_ease_in" -> {
                val smooth = p * p * (3f - 2f * p)
                1.0f + (target - 1.0f) * smooth
            }
            "ramp_ease_out" -> {
                val smooth = p * p * (3f - 2f * p)
                target + (1.0f - target) * smooth
            }
            "ramp_pulse" -> {
                val bell = sin(p * PI).toFloat().coerceIn(0f, 1f)
                1.0f + (target - 1.0f) * bell
            }
            else -> target
        }
        return raw.coerceIn(0.25f, 4.0f)
    }

    fun sampleCurvePoints(
        baseSpeed: Double,
        speedMode: String,
        sampleCount: Int = 24
    ): List<Float> {
        val count = sampleCount.coerceAtLeast(2)
        return (0 until count).map { i ->
            val progress = i.toFloat() / (count - 1).toFloat()
            evaluateSpeedAt(baseSpeed, speedMode, progress)
        }
    }

    @UnstableApi
    fun createSpeedProvider(clip: TimelineClip, clipSourceDurationMs: Long): SpeedProvider {
        val durUs = (clipSourceDurationMs.coerceAtLeast(300L)) * 1000L
        val stepCount = if (clip.speedMode == "uniform") 1 else 12
        val stepUs = (durUs / stepCount).coerceAtLeast(50_000L)

        return object : SpeedProvider {
            override fun getSpeed(timeUs: Long): Float {
                val progress = if (clip.speedMode == "uniform") {
                    1f
                } else {
                    (timeUs.toFloat() / durUs.toFloat()).coerceIn(0f, 1f)
                }
                return evaluateSpeedAt(clip.speed, clip.speedMode, progress)
            }

            override fun getNextSpeedChangeTimeUs(timeUs: Long): Long {
                if (clip.speedMode == "uniform") return C.TIME_UNSET
                val nextBoundary = ((timeUs / stepUs) + 1L) * stepUs
                return if (nextBoundary < durUs) nextBoundary else C.TIME_UNSET
            }
        }
    }

    @UnstableApi
    fun buildMedia3SpeedProcessors(
        clip: TimelineClip,
        segmentStartMs: Long,
        segmentEndMs: Long
    ): Pair<List<AudioProcessor>, List<Effect>> {
        if (clip.mediaType != "video" || !clip.hasCustomSpeed()) {
            return emptyList<AudioProcessor>() to emptyList()
        }
        val segmentDurMs = (segmentEndMs - segmentStartMs).coerceAtLeast(300L)
        val speedProvider = createSpeedProvider(clip, segmentDurMs)
        val speedPair = Effects.createExperimentalSpeedChangingEffect(speedProvider)
        val audioList = if (clip.muted) emptyList() else listOf(speedPair.first)
        val videoList = listOf(speedPair.second)
        return audioList to videoList
    }
}
