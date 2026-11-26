package com.example.media

import com.example.R
import com.example.data.model.StudioTemplate

object StudioCatalog {

    val templates = listOf(
        StudioTemplate(
            id = "tpl_cinema",
            name = "Golden Cinema Reel",
            subtitle = "Layar lebar 2.39:1 • Transisi film & flare hangat",
            category = "Layar Lebar",
            projectType = "photo_cinema",
            aspectRatio = "2.39:1",
            colorFilter = "anamorphic_gold",
            cinemaEffect = "anamorphic_letterbox",
            transitionStyle = "cinema_fade",
            musicTrackId = "cinema_horizon",
            beatSyncEnabled = true,
            defaultPhotoDurationMs = 2600L,
            previewDrawableResName = "img_tpl_cinema"
        ),
        StudioTemplate(
            id = "tpl_neon",
            name = "Neon Night Beat",
            subtitle = "Sinkronisasi ketukan 124 BPM • Cyber teal & amber",
            category = "Foto → Video",
            projectType = "photo_cinema",
            aspectRatio = "9:16",
            colorFilter = "cyber_neon",
            cinemaEffect = "film_grain",
            transitionStyle = "zoom_whip",
            musicTrackId = "neon_pulse",
            beatSyncEnabled = true,
            defaultPhotoDurationMs = 1935L, // 4 beats at 124 BPM
            previewDrawableResName = "img_tpl_neon"
        ),
        StudioTemplate(
            id = "tpl_travel",
            name = "Coastal Travel Story",
            subtitle = "Tone Kodak hangat • Ken Burns halus & cerita perjalanan",
            category = "Foto → Video",
            projectType = "photo_cinema",
            aspectRatio = "16:9",
            colorFilter = "kodak_warm",
            cinemaEffect = "vignette_soft",
            transitionStyle = "dissolve",
            musicTrackId = "acoustic_breeze",
            beatSyncEnabled = true,
            defaultPhotoDurationMs = 2222L,
            previewDrawableResName = "img_tpl_travel"
        ),
        StudioTemplate(
            id = "tpl_blockbuster",
            name = "Layar Lebar Epic",
            subtitle = "Teal & Orange Hollywood + Stabilizer aktif",
            category = "Video",
            projectType = "video",
            aspectRatio = "16:9",
            colorFilter = "teal_orange",
            cinemaEffect = "anamorphic_letterbox",
            transitionStyle = "crossfade",
            musicTrackId = "cinema_horizon",
            beatSyncEnabled = false,
            defaultPhotoDurationMs = 3000L,
            previewDrawableResName = "img_hero_studio"
        ),
        StudioTemplate(
            id = "tpl_vlog",
            name = "Daily Creator Pop",
            subtitle = "Vertikal 9:16 siap TikTok/Reels • Warna cerah",
            category = "Video",
            projectType = "video",
            aspectRatio = "9:16",
            colorFilter = "pastel_pop",
            cinemaEffect = "none",
            transitionStyle = "slide_left",
            musicTrackId = "lofi_midnight",
            beatSyncEnabled = true,
            defaultPhotoDurationMs = 2000L,
            previewDrawableResName = "img_tpl_travel"
        )
    )

    fun drawableForTemplate(resName: String): Int = when (resName) {
        "img_tpl_cinema" -> R.drawable.img_tpl_cinema
        "img_tpl_neon" -> R.drawable.img_tpl_neon
        "img_tpl_travel" -> R.drawable.img_tpl_travel
        else -> R.drawable.img_hero_studio
    }

    data class FilterPreset(
        val id: String,
        val label: String,
        val accentHex: Long,
        val secondaryHex: Long = 0xFF1E293B
    )
    val colorFilters = listOf(
        FilterPreset("original", "Original", 0xFF94A3B8, 0xFF475569),
        FilterPreset("teal_orange", "Teal & Orange", 0xFF06B6D4, 0xFFF97316),
        FilterPreset("kodak_warm", "Kodak Warm", 0xFFF59E0B, 0xFFB45309),
        FilterPreset("cyber_neon", "Cyber Neon", 0xFFEC4899, 0xFF6366F1),
        FilterPreset("anamorphic_gold", "Anamorphic Gold", 0xFFEAB308, 0xFF78350F),
        FilterPreset("pastel_pop", "Pastel Trendi", 0xFFA78BFA, 0xFFF472B6),
        FilterPreset("emerald_film", "Emerald Film", 0xFF10B981, 0xFF0F766E),
        FilterPreset("sunset_amber", "Sunset Amber", 0xFFFB7185, 0xFFF59E0B),
        FilterPreset("noir_mono", "Noir Layar Lebar", 0xFFE2E8F0, 0xFF1E293B)
    )

    data class CinemaFxPreset(val id: String, val label: String, val subtitle: String)
    val cinemaEffects = listOf(
        CinemaFxPreset("none", "Bersih", "Tanpa efek film tambahan"),
        CinemaFxPreset("anamorphic_letterbox", "Layar Lebar 2.39:1", "Bar sinematik & kontras film"),
        CinemaFxPreset("film_grain", "35mm Film Grain", "Tekstur seluloid klasik"),
        CinemaFxPreset("vignette_soft", "Vignette Fokus", "Gelapkan tepi bingkai lembut"),
        CinemaFxPreset("object_blur_matte", "Matte Penghapus Tepi", "Samarkan objek pinggir/distraksi")
    )

    data class TransitionPreset(val id: String, val label: String)
    val transitions = listOf(
        TransitionPreset("crossfade", "Crossfade Mulus"),
        TransitionPreset("dissolve", "Film Dissolve"),
        TransitionPreset("slide_left", "Slide Dinamis"),
        TransitionPreset("zoom_whip", "Zoom Whip"),
        TransitionPreset("cinema_fade", "Fade to Black")
    )

    data class ResolutionOption(val id: String, val label: String, val heightPx: Int, val badge: String)
    val resolutions = listOf(
        ResolutionOption("4K", "4K Ultra HD (2160p)", 2160, "UHD 4K"),
        ResolutionOption("1080p", "Full HD (1080p)", 1080, "FHD"),
        ResolutionOption("720p", "HD Ringan (720p)", 720, "HD")
    )
}
