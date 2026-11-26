package com.example.media

import android.graphics.Matrix
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.RgbMatrix
import com.example.data.model.ClipKeyframe
import com.example.data.model.TimelineClip

data class EvaluatedTransform(
    val scale: Float = 1.0f,
    val positionX: Float = 0.0f,
    val positionY: Float = 0.0f,
    val opacity: Float = 1.0f
)

data class KeyframePresetTemplate(
    val id: String,
    val label: String
)

/**
 * Evaluates keyframe-animated transform properties (scale, X/Y position, opacity)
 * with easing interpolation for both live Compose preview and Media3 Transformer export.
 */
object KeyframeAnimationProcessor {

    val PRESETS = listOf(
        KeyframePresetTemplate("zoom_in_smooth", "Zoom In Halus"),
        KeyframePresetTemplate("fade_zoom_reveal", "Fade & Zoom Masuk"),
        KeyframePresetTemplate("pan_cinematic", "Geser Sinematik"),
        KeyframePresetTemplate("pulse_out", "Fade Out Penutup")
    )

    fun evaluateAt(keyframes: List<ClipKeyframe>, localTimeMs: Long): EvaluatedTransform {
        if (keyframes.isEmpty()) return EvaluatedTransform()
        val sorted = keyframes.sortedBy { it.timeOffsetMs }
        val clampedTime = localTimeMs.coerceAtLeast(0L)

        if (sorted.size == 1 || clampedTime <= sorted.first().timeOffsetMs) {
            val first = sorted.first()
            return EvaluatedTransform(
                scale = first.scale.toFloat().coerceIn(0.4f, 2.5f),
                positionX = first.positionX.toFloat().coerceIn(-0.5f, 0.5f),
                positionY = first.positionY.toFloat().coerceIn(-0.5f, 0.5f),
                opacity = first.opacity.toFloat().coerceIn(0f, 1f)
            )
        }

        if (clampedTime >= sorted.last().timeOffsetMs) {
            val last = sorted.last()
            return EvaluatedTransform(
                scale = last.scale.toFloat().coerceIn(0.4f, 2.5f),
                positionX = last.positionX.toFloat().coerceIn(-0.5f, 0.5f),
                positionY = last.positionY.toFloat().coerceIn(-0.5f, 0.5f),
                opacity = last.opacity.toFloat().coerceIn(0f, 1f)
            )
        }

        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (clampedTime in a.timeOffsetMs..b.timeOffsetMs) {
                val span = (b.timeOffsetMs - a.timeOffsetMs).coerceAtLeast(1L).toFloat()
                val rawT = ((clampedTime - a.timeOffsetMs) / span).coerceIn(0f, 1f)
                val eased = applyEasing(rawT, b.easing)
                return EvaluatedTransform(
                    scale = lerp(a.scale.toFloat(), b.scale.toFloat(), eased).coerceIn(0.4f, 2.5f),
                    positionX = lerp(a.positionX.toFloat(), b.positionX.toFloat(), eased).coerceIn(-0.5f, 0.5f),
                    positionY = lerp(a.positionY.toFloat(), b.positionY.toFloat(), eased).coerceIn(-0.5f, 0.5f),
                    opacity = lerp(a.opacity.toFloat(), b.opacity.toFloat(), eased).coerceIn(0f, 1f)
                )
            }
        }
        return EvaluatedTransform()
    }

    fun applyEasing(t: Float, easing: String): Float {
        val x = t.coerceIn(0f, 1f)
        return when (easing) {
            "linear" -> x
            "ease_in" -> x * x
            "ease_out" -> 1f - (1f - x) * (1f - x)
            else -> x * x * (3f - 2f * x) // smoothstep ease_in_out
        }
    }

    @UnstableApi
    fun buildMedia3KeyframeEffects(clip: TimelineClip?): List<Effect> {
        if (clip == null || clip.keyframes.isEmpty()) return emptyList()
        val sorted = clip.keyframes.sortedBy { it.timeOffsetMs }
        val speedFactor = clip.speed.coerceIn(0.25, 4.0)
        val effects = mutableListOf<Effect>()

        // 1. Keyframe-animated Scale + Position
        effects += MatrixTransformation { timeUs ->
            val timelineMs = ((timeUs / 1000.0) / speedFactor).toLong()
            val eval = evaluateAt(sorted, timelineMs)
            Matrix().apply {
                postScale(eval.scale, eval.scale)
                // OpenGL NDC spans [-1, 1] (width/height = 2.0), Y is up
                postTranslate(eval.positionX * 2f, -eval.positionY * 2f)
            }
        }

        // 2. Keyframe-animated Opacity (if any marker dips below 100%)
        if (sorted.any { it.opacity < 0.995 }) {
            effects += RgbMatrix { timeUs, _ ->
                val timelineMs = ((timeUs / 1000.0) / speedFactor).toLong()
                val alpha = evaluateAt(sorted, timelineMs).opacity.coerceIn(0f, 1f)
                floatArrayOf(
                    alpha, 0f, 0f, 0f,
                    0f, alpha, 0f, 0f,
                    0f, 0f, alpha, 0f,
                    0f, 0f, 0f, 1f
                )
            }
        }

        return effects
    }

    fun generatePresetKeyframes(
        presetId: String,
        clipDurationMs: Long,
        idPrefix: String = "kf"
    ): List<ClipKeyframe> {
        val dur = clipDurationMs.coerceAtLeast(1000L)
        return when (presetId) {
            "zoom_in_smooth" -> listOf(
                ClipKeyframe("${idPrefix}_1", 0L, scale = 1.0, positionX = 0.0, positionY = 0.0, opacity = 1.0, easing = "ease_in_out"),
                ClipKeyframe("${idPrefix}_2", dur, scale = 1.38, positionX = 0.0, positionY = 0.0, opacity = 1.0, easing = "ease_in_out")
            )
            "fade_zoom_reveal" -> listOf(
                ClipKeyframe("${idPrefix}_1", 0L, scale = 1.28, positionX = 0.0, positionY = 0.04, opacity = 0.0, easing = "ease_out"),
                ClipKeyframe("${idPrefix}_2", (dur * 0.38).toLong(), scale = 1.04, positionX = 0.0, positionY = 0.0, opacity = 1.0, easing = "ease_out"),
                ClipKeyframe("${idPrefix}_3", dur, scale = 1.0, positionX = 0.0, positionY = 0.0, opacity = 1.0, easing = "ease_in_out")
            )
            "pan_cinematic" -> listOf(
                ClipKeyframe("${idPrefix}_1", 0L, scale = 1.28, positionX = -0.16, positionY = 0.0, opacity = 1.0, easing = "ease_in_out"),
                ClipKeyframe("${idPrefix}_2", dur, scale = 1.28, positionX = 0.16, positionY = 0.0, opacity = 1.0, easing = "ease_in_out")
            )
            "pulse_out" -> listOf(
                ClipKeyframe("${idPrefix}_1", 0L, scale = 1.0, positionX = 0.0, positionY = 0.0, opacity = 1.0, easing = "ease_in"),
                ClipKeyframe("${idPrefix}_2", (dur * 0.62).toLong(), scale = 1.0, positionX = 0.0, positionY = 0.0, opacity = 1.0, easing = "ease_in"),
                ClipKeyframe("${idPrefix}_3", dur, scale = 0.82, positionX = 0.0, positionY = 0.0, opacity = 0.0, easing = "ease_in")
            )
            else -> emptyList()
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
