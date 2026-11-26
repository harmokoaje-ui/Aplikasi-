package com.example.media

import androidx.compose.ui.graphics.ColorMatrix
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.RgbMatrix
import com.example.data.model.TimelineClip
import com.example.data.model.VideoProject
import kotlin.math.abs

/**
 * Shared color grading processor powering both real-time Compose / ExoPlayer preview
 * and hardware-accelerated Media3 Transformer video export.
 */
object ColorGradingProcessor {

    fun resolveEffectiveFilter(projectFilter: String, clipFilter: String?): String {
        val raw = clipFilter?.takeIf { it.isNotBlank() && it != "inherit" } ?: projectFilter
        return raw.ifBlank { "original" }
    }

    @UnstableApi
    fun buildMedia3ColorEffects(
        brightness: Double,
        contrast: Double,
        saturation: Double,
        filterId: String
    ): List<Effect> {
        val effects = mutableListOf<Effect>()

        // 1. Named Filter Preset
        when (filterId) {
            "teal_orange" -> {
                effects += Contrast(0.18f)
                effects += HslAdjustment.Builder().adjustSaturation(18f).adjustHue(-4f).build()
            }
            "kodak_warm" -> {
                effects += Contrast(0.12f)
                effects += HslAdjustment.Builder().adjustSaturation(12f).adjustHue(8f).adjustLightness(4f).build()
            }
            "cyber_neon" -> {
                effects += Contrast(0.28f)
                effects += HslAdjustment.Builder().adjustSaturation(38f).adjustHue(-14f).build()
            }
            "anamorphic_gold" -> {
                effects += Contrast(0.22f)
                effects += HslAdjustment.Builder().adjustSaturation(14f).adjustHue(12f).build()
            }
            "pastel_pop" -> {
                effects += Contrast(-0.08f)
                effects += HslAdjustment.Builder().adjustSaturation(16f).adjustLightness(8f).build()
            }
            "emerald_film" -> {
                effects += Contrast(0.16f)
                effects += RgbMatrix { _, _ ->
                    floatArrayOf(
                        0.92f, 0f, 0f, 0f,
                        0f, 1.08f, 0f, 0f,
                        0f, 0f, 1.02f, 0f,
                        0f, 0f, 0f, 1f
                    )
                }
            }
            "sunset_amber" -> {
                effects += Contrast(0.14f)
                effects += HslAdjustment.Builder().adjustSaturation(22f).adjustHue(10f).adjustLightness(3f).build()
            }
            "noir_mono" -> {
                effects += RgbFilter.createGrayscaleFilter()
                effects += Contrast(0.32f)
            }
        }

        // 2. Per-Clip Adjustable Saturation (-100..+100 in Media3 HSL)
        val clampedSat = saturation.coerceIn(-1.0, 1.0)
        if (abs(clampedSat) > 0.005) {
            effects += HslAdjustment.Builder()
                .adjustSaturation((clampedSat * 100.0).toFloat())
                .build()
        }

        // 3. Per-Clip Adjustable Contrast (-0.5..+0.8)
        val clampedContrast = contrast.coerceIn(-0.5, 0.8)
        if (abs(clampedContrast) > 0.005) {
            effects += Contrast(clampedContrast.toFloat())
        }

        // 4. Per-Clip Adjustable Brightness (-0.5..+0.5)
        val clampedBrightness = brightness.coerceIn(-0.5, 0.5)
        if (abs(clampedBrightness) > 0.005) {
            effects += Brightness(clampedBrightness.toFloat())
        }

        return effects
    }

    @UnstableApi
    fun buildClipPreviewEffects(project: VideoProject, clip: TimelineClip?): List<Effect> {
        val filterId = resolveEffectiveFilter(project.colorFilter, clip?.colorFilter)
        return buildMedia3ColorEffects(
            brightness = clip?.brightness ?: 0.0,
            contrast = clip?.contrast ?: 0.0,
            saturation = clip?.saturation ?: 0.0,
            filterId = filterId
        )
    }

    fun buildComposeColorMatrix(
        filterId: String,
        brightness: Double = 0.0,
        contrast: Double = 0.0,
        saturation: Double = 0.0
    ): ColorMatrix? {
        val hasFilter = filterId != "original" && filterId.isNotBlank()
        val hasBrightness = abs(brightness) > 0.005
        val hasContrast = abs(contrast) > 0.005
        val hasSaturation = abs(saturation) > 0.005

        if (!hasFilter && !hasBrightness && !hasContrast && !hasSaturation) {
            return null
        }

        val combined = ColorMatrix()

        if (hasBrightness) {
            val offset = (brightness.toFloat().coerceIn(-0.5f, 0.5f)) * 255f
            combined *= ColorMatrix(
                floatArrayOf(
                    1f, 0f, 0f, 0f, offset,
                    0f, 1f, 0f, 0f, offset,
                    0f, 0f, 1f, 0f, offset,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }

        if (hasContrast) {
            val scale = (1f + contrast.toFloat().coerceIn(-0.5f, 0.8f)).coerceAtLeast(0.2f)
            val translate = 128f * (1f - scale)
            combined *= ColorMatrix(
                floatArrayOf(
                    scale, 0f, 0f, 0f, translate,
                    0f, scale, 0f, 0f, translate,
                    0f, 0f, scale, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }

        if (hasSaturation) {
            val satMatrix = ColorMatrix().apply {
                setToSaturation((1f + saturation.toFloat().coerceIn(-1f, 1f)).coerceIn(0f, 2f))
            }
            combined *= satMatrix
        }

        filterColorMatrix(filterId)?.let { filterMat ->
            combined *= filterMat
        }

        return combined
    }

    private fun filterColorMatrix(filterId: String): ColorMatrix? = when (filterId) {
        "noir_mono" -> ColorMatrix().apply { setToSaturation(0f) }
        "teal_orange" -> ColorMatrix(
            floatArrayOf(
                1.15f, 0f, -0.08f, 0f, 8f,
                0f, 1.04f, 0.05f, 0f, 0f,
                -0.05f, 0.08f, 1.18f, 0f, 4f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        "kodak_warm" -> ColorMatrix(
            floatArrayOf(
                1.14f, 0.04f, 0f, 0f, 10f,
                0.02f, 1.05f, 0f, 0f, 4f,
                0f, 0f, 0.88f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        "cyber_neon" -> ColorMatrix(
            floatArrayOf(
                1.22f, 0f, 0.14f, 0f, 6f,
                0f, 0.96f, 0.16f, 0f, 0f,
                0.12f, 0.10f, 1.28f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        "anamorphic_gold" -> ColorMatrix(
            floatArrayOf(
                1.18f, 0.06f, 0f, 0f, 12f,
                0.03f, 1.06f, 0f, 0f, 6f,
                0f, 0f, 0.84f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        "pastel_pop" -> ColorMatrix(
            floatArrayOf(
                1.02f, 0.05f, 0.05f, 0f, 18f,
                0.04f, 1.02f, 0.04f, 0f, 16f,
                0.05f, 0.05f, 1.05f, 0f, 20f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        "emerald_film" -> ColorMatrix(
            floatArrayOf(
                0.92f, 0.02f, 0f, 0f, -2f,
                0f, 1.12f, 0.04f, 0f, 6f,
                0.02f, 0.04f, 1.04f, 0f, 2f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        "sunset_amber" -> ColorMatrix(
            floatArrayOf(
                1.20f, 0.06f, 0f, 0f, 14f,
                0.03f, 1.04f, -0.02f, 0f, 4f,
                0f, 0f, 0.86f, 0f, -4f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        else -> null
    }
}
