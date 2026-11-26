package com.example.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val darkMode: Boolean = true,
    val defaultResolution: String = "4K",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class TimelineClip(
    val id: String = "",
    val title: String = "",
    val mediaType: String = "video", // "video" | "photo"
    val localUri: String = "",
    val startMs: Long = 0L,
    val endMs: Long = 5000L,
    val durationMs: Long = 5000L,
    val speed: Double = 1.0,
    val speedMode: String = "uniform", // "uniform" | "ramp_ease_in" | "ramp_ease_out" | "ramp_pulse"
    val preserveAudioPitch: Boolean = true,
    val muted: Boolean = false,
    val cutStartMs: Long = 0L,
    val cutEndMs: Long = 0L,
    val brightness: Double = 0.0, // -0.5..0.5
    val contrast: Double = 0.0, // -0.5..0.8
    val saturation: Double = 0.0, // -1.0..1.0
    val colorFilter: String = "inherit", // "inherit" | filter preset id
    val stabilized: Boolean = false,
    val stabilizerMode: String = "standard", // "standard" | "cinema_gimbal" | "locked_tripod"
    val stabilizerSmoothness: Double = 0.70, // 0.2..1.0
    val stabilizerCropMargin: Double = 0.10, // 0.04..0.22
    val shakeReductionPercent: Int = 0,
    val keyframes: List<ClipKeyframe> = emptyList(),
    val subtitles: List<SubtitleCue> = emptyList()
) {
    fun effectiveDurationMs(): Long {
        val base = (endMs - startMs).coerceAtLeast(300L)
        val removed = if (cutEndMs > cutStartMs) (cutEndMs - cutStartMs).coerceAtMost(base - 300L) else 0L
        return ((base - removed) / speed.coerceIn(0.25, 4.0)).toLong().coerceAtLeast(300L)
    }

    fun hasCustomSpeed(): Boolean {
        return kotlin.math.abs(speed - 1.0) > 0.01 || (speedMode.isNotBlank() && speedMode != "uniform")
    }

    fun hasCustomColorGrading(): Boolean {
        return kotlin.math.abs(brightness) > 0.005 ||
            kotlin.math.abs(contrast) > 0.005 ||
            kotlin.math.abs(saturation) > 0.005 ||
            (colorFilter.isNotBlank() && colorFilter != "inherit")
    }

    fun isStabilizationActive(projectStabilizerEnabled: Boolean): Boolean {
        return stabilized || (projectStabilizerEnabled && mediaType == "video")
    }

    fun hasKeyframes(): Boolean = keyframes.isNotEmpty()

    fun hasSubtitles(): Boolean = subtitles.isNotEmpty()

    fun toMap(): Map<String, Any> = mapOf(
        "id" to id,
        "title" to title,
        "mediaType" to mediaType,
        "localUri" to localUri,
        "startMs" to startMs,
        "endMs" to endMs,
        "durationMs" to durationMs,
        "speed" to speed,
        "speedMode" to speedMode,
        "preserveAudioPitch" to preserveAudioPitch,
        "muted" to muted,
        "cutStartMs" to cutStartMs,
        "cutEndMs" to cutEndMs,
        "brightness" to brightness,
        "contrast" to contrast,
        "saturation" to saturation,
        "colorFilter" to colorFilter,
        "stabilized" to stabilized,
        "stabilizerMode" to stabilizerMode,
        "stabilizerSmoothness" to stabilizerSmoothness,
        "stabilizerCropMargin" to stabilizerCropMargin,
        "shakeReductionPercent" to shakeReductionPercent,
        "keyframes" to keyframes.sortedBy { it.timeOffsetMs }.take(24).map { it.toMap() },
        "subtitles" to subtitles.sortedBy { it.startMs }.take(40).map { it.toMap() }
    )
}

enum class SpeedRampPreset(
    val id: String,
    val label: String,
    val description: String
) {
    UNIFORM("uniform", "Konstan", "Kecepatan seragam sepanjang seluruh klip."),
    RAMP_EASE_IN("ramp_ease_in", "Masuk Halus", "Mulai normal 1.0x lalu perlahan berubah ke target kecepatan."),
    RAMP_EASE_OUT("ramp_ease_out", "Keluar Halus", "Mulai dengan target kecepatan lalu kembali halus ke 1.0x."),
    RAMP_PULSE("ramp_pulse", "Pulsa Aksi", "Memuncak ke target kecepatan di bagian tengah klip.")
}

@IgnoreExtraProperties
data class SubtitleCue(
    val id: String = "",
    val startMs: Long = 0L,
    val endMs: Long = 2000L,
    val text: String = "",
    val stylePreset: String = "cinema_bottom", // "cinema_bottom" | "bold_pop" | "neon_box" | "minimal_clean"
    val languageTag: String = "id-ID"
) {
    fun toMap(): Map<String, Any> = mapOf(
        "id" to id,
        "startMs" to startMs,
        "endMs" to endMs,
        "text" to text.take(200),
        "stylePreset" to stylePreset,
        "languageTag" to languageTag
    )
}

enum class SubtitleStylePreset(val id: String, val label: String) {
    CINEMA_BOTTOM("cinema_bottom", "Sinema Bawah"),
    BOLD_POP("bold_pop", "Bold Kuning"),
    NEON_BOX("neon_box", "Kotak Neon"),
    MINIMAL_CLEAN("minimal_clean", "Minimalis")
}

@IgnoreExtraProperties
data class ClipKeyframe(
    val id: String = "",
    val timeOffsetMs: Long = 0L,
    val scale: Double = 1.0, // 0.5..2.5
    val positionX: Double = 0.0, // -0.5..0.5
    val positionY: Double = 0.0, // -0.5..0.5
    val opacity: Double = 1.0, // 0.0..1.0
    val easing: String = "ease_in_out" // "linear" | "ease_in" | "ease_out" | "ease_in_out"
) {
    fun toMap(): Map<String, Any> = mapOf(
        "id" to id,
        "timeOffsetMs" to timeOffsetMs,
        "scale" to scale,
        "positionX" to positionX,
        "positionY" to positionY,
        "opacity" to opacity,
        "easing" to easing
    )
}

enum class KeyframeEasingPreset(val id: String, val label: String) {
    LINEAR("linear", "Linear"),
    EASE_IN("ease_in", "Ease In"),
    EASE_OUT("ease_out", "Ease Out"),
    EASE_IN_OUT("ease_in_out", "Ease In-Out")
}

enum class StabilizerModePreset(
    val id: String,
    val label: String,
    val description: String,
    val defaultSmoothness: Double,
    val defaultCropMargin: Double
) {
    STANDARD(
        id = "standard",
        label = "Handheld Halus",
        description = "Redam getaran langkah & tangan sambil mempertahankan sudut pandang lebar.",
        defaultSmoothness = 0.68,
        defaultCropMargin = 0.08
    ),
    CINEMA_GIMBAL(
        id = "cinema_gimbal",
        label = "Gimbal Sinematik",
        description = "Jalur kamera mengambang mulus seperti memakai gimbal 3-axis profesional.",
        defaultSmoothness = 0.86,
        defaultCropMargin = 0.12
    ),
    LOCKED_TRIPOD(
        id = "locked_tripod",
        label = "Kunci Tripod",
        description = "Kunci guncangan maksimal untuk bidikan diam bebas getar.",
        defaultSmoothness = 0.98,
        defaultCropMargin = 0.16
    )
}

@IgnoreExtraProperties
data class VoiceoverTrack(
    val id: String = "",
    val title: String = "",
    val localPath: String = "",
    val timelineOffsetMs: Long = 0L,
    val durationMs: Long = 0L,
    val noiseReductionLevel: String = "studio_clean", // "off" | "light" | "studio_clean" | "broadcast"
    val gain: Double = 1.0,
    val waveformPeaks: List<Double> = emptyList()
) {
    fun toMap(): Map<String, Any> = mapOf(
        "id" to id,
        "title" to title,
        "localPath" to localPath,
        "timelineOffsetMs" to timelineOffsetMs,
        "durationMs" to durationMs,
        "noiseReductionLevel" to noiseReductionLevel,
        "gain" to gain,
        "waveformPeaks" to waveformPeaks
    )
}

@IgnoreExtraProperties
data class VideoProject(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val collaboratorIds: List<String> = emptyList(),
    val inviteCode: String = "",
    val title: String = "Proyek Baru",
    val projectType: String = "video", // "video" | "photo_cinema"
    val templateId: String = "tpl_cinema",
    val aspectRatio: String = "16:9", // "9:16" | "16:9" | "1:1" | "2.39:1"
    val exportResolution: String = "4K", // "4K" | "1080p" | "720p"
    val stabilizerEnabled: Boolean = false,
    val stabilizerStrength: Double = 0.65,
    val cinemaEffect: String = "none",
    val colorFilter: String = "original",
    val transitionStyle: String = "crossfade",
    val musicTrackId: String = "none",
    val musicVolume: Double = 0.6,
    val beatSyncEnabled: Boolean = false,
    val watermarkEnabled: Boolean = true,
    val watermarkText: String = "Bukhori Studio",
    val watermarkPosition: String = "bottom_right",
    val clips: List<TimelineClip> = emptyList(),
    val voiceovers: List<VoiceoverTrack> = emptyList(),
    val updatedBy: String = "",
    val updatedByName: String = "",
    val lastSyncAction: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class ProjectInvite(
    @DocumentId val id: String = "",
    val inviteCode: String = "",
    val projectId: String = "",
    val ownerId: String = "",
    val projectTitle: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

data class StudioTemplate(
    val id: String,
    val name: String,
    val subtitle: String,
    val category: String, // "Video" | "Foto → Video" | "Layar Lebar"
    val projectType: String,
    val aspectRatio: String,
    val colorFilter: String,
    val cinemaEffect: String,
    val transitionStyle: String,
    val musicTrackId: String,
    val beatSyncEnabled: Boolean,
    val defaultPhotoDurationMs: Long,
    val previewDrawableResName: String
)

data class AudioPreset(
    val id: String,
    val title: String,
    val category: String, // "Musik" | "SFX"
    val bpm: Int,
    val durationLabel: String
)

enum class NoiseReductionPreset(val id: String, val label: String, val description: String) {
    OFF("off", "Mati", "Audio mentah tanpa filter"),
    LIGHT("light", "Ringan", "Kurangi desis latar halus"),
    STUDIO_CLEAN("studio_clean", "Studio Clean", "Filter vokal jernih + high-pass 85Hz"),
    BROADCAST("broadcast", "Broadcast", "Isolasi suara maksimal + kompresor")
}
