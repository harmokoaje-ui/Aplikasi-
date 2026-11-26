package com.example.data.local

import android.content.Context
import com.example.data.model.ClipKeyframe
import com.example.data.model.SubtitleCue
import com.example.data.model.TimelineClip
import com.example.data.model.VideoProject
import com.example.data.model.VoiceoverTrack
import com.google.firebase.Timestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Date
import java.util.UUID

/**
 * Local full-version project repository stored on device (JSON file in filesDir)
 * so the studio opens immediately without requiring login or registration,
 * while preserving every timeline clip, keyframe, subtitle, speed ramp, stabilizer,
 * color grading, and voiceover edit across app restarts.
 */
class LocalProjectStore(context: Context) {

    private val storeFile = File(context.applicationContext.filesDir, "bukhori_local_projects.json")
    private val mutex = Mutex()
    private val _projects = MutableStateFlow(loadFromDisk())

    val projectsFlow: Flow<List<VideoProject>> = _projects

    fun observeProject(projectId: String): Flow<VideoProject?> =
        _projects.map { list -> list.find { it.id == projectId } }

    suspend fun createProject(project: VideoProject): Result<String> = withContext(Dispatchers.IO) {
        try {
            val id = project.id.ifBlank { "local_${UUID.randomUUID().toString().take(8)}" }
            val nowTs = Timestamp(Date())
            val code = project.inviteCode.ifBlank {
                "BK" + UUID.randomUUID().toString().replace("-", "").take(6).uppercase()
            }
            val saved = project.copy(
                id = id,
                ownerId = LOCAL_OWNER_ID,
                collaboratorIds = listOf(LOCAL_OWNER_ID),
                inviteCode = code,
                updatedBy = LOCAL_OWNER_ID,
                updatedByName = "Editor Lokal",
                lastSyncAction = project.lastSyncAction.ifBlank { "Tersimpan lokal (Full Version)" },
                createdAt = project.createdAt ?: nowTs,
                updatedAt = nowTs
            )
            mutex.withLock {
                val next = listOf(saved) + _projects.value.filterNot { it.id == id }
                _projects.value = next
                writeToDisk(next)
            }
            Result.success(id)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateProject(project: VideoProject, syncAction: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val nowTs = Timestamp(Date())
            val updated = project.copy(
                updatedBy = LOCAL_OWNER_ID,
                updatedByName = "Editor Lokal",
                lastSyncAction = syncAction.take(140),
                updatedAt = nowTs
            )
            mutex.withLock {
                val next = _projects.value.map { if (it.id == updated.id) updated else it }
                _projects.value = next
                writeToDisk(next)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            mutex.withLock {
                val next = _projects.value.filterNot { it.id == projectId }
                _projects.value = next
                writeToDisk(next)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun loadFromDisk(): List<VideoProject> {
        if (!storeFile.exists()) return emptyList()
        return try {
            val raw = storeFile.readText()
            if (raw.isBlank()) return emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                runCatching { decodeProject(arr.getJSONObject(i)) }.getOrNull()
            }.sortedByDescending { it.updatedAt?.seconds ?: 0L }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeToDisk(projects: List<VideoProject>) {
        val arr = JSONArray()
        projects.forEach { arr.put(encodeProject(it)) }
        storeFile.writeText(arr.toString())
    }

    private fun encodeProject(p: VideoProject): JSONObject {
        return JSONObject().apply {
            put("id", p.id)
            put("ownerId", p.ownerId)
            put("collaboratorIds", JSONArray(p.collaboratorIds))
            put("inviteCode", p.inviteCode)
            put("title", p.title)
            put("projectType", p.projectType)
            put("templateId", p.templateId)
            put("aspectRatio", p.aspectRatio)
            put("exportResolution", p.exportResolution)
            put("stabilizerEnabled", p.stabilizerEnabled)
            put("stabilizerStrength", p.stabilizerStrength)
            put("cinemaEffect", p.cinemaEffect)
            put("colorFilter", p.colorFilter)
            put("transitionStyle", p.transitionStyle)
            put("musicTrackId", p.musicTrackId)
            put("musicVolume", p.musicVolume)
            put("beatSyncEnabled", p.beatSyncEnabled)
            put("watermarkEnabled", p.watermarkEnabled)
            put("watermarkText", p.watermarkText)
            put("watermarkPosition", p.watermarkPosition)
            put("updatedBy", p.updatedBy)
            put("updatedByName", p.updatedByName)
            put("lastSyncAction", p.lastSyncAction)
            put("createdAtSec", p.createdAt?.seconds ?: (System.currentTimeMillis() / 1000L))
            put("updatedAtSec", p.updatedAt?.seconds ?: (System.currentTimeMillis() / 1000L))
            put("clips", JSONArray().apply { p.clips.forEach { put(encodeClip(it)) } })
            put("voiceovers", JSONArray().apply { p.voiceovers.forEach { put(encodeVoiceover(it)) } })
        }
    }

    private fun decodeProject(o: JSONObject): VideoProject {
        val collabArr = o.optJSONArray("collaboratorIds") ?: JSONArray()
        val collabs = (0 until collabArr.length()).map { collabArr.optString(it) }.filter { it.isNotBlank() }
        val clipsArr = o.optJSONArray("clips") ?: JSONArray()
        val clips = (0 until clipsArr.length()).map { decodeClip(clipsArr.getJSONObject(it)) }
        val voArr = o.optJSONArray("voiceovers") ?: JSONArray()
        val vos = (0 until voArr.length()).map { decodeVoiceover(voArr.getJSONObject(it)) }
        return VideoProject(
            id = o.optString("id"),
            ownerId = o.optString("ownerId", LOCAL_OWNER_ID),
            collaboratorIds = collabs.ifEmpty { listOf(LOCAL_OWNER_ID) },
            inviteCode = o.optString("inviteCode"),
            title = o.optString("title", "Proyek Baru"),
            projectType = o.optString("projectType", "video"),
            templateId = o.optString("templateId", "tpl_cinema"),
            aspectRatio = o.optString("aspectRatio", "16:9"),
            exportResolution = o.optString("exportResolution", "4K"),
            stabilizerEnabled = o.optBoolean("stabilizerEnabled", false),
            stabilizerStrength = o.optDouble("stabilizerStrength", 0.65),
            cinemaEffect = o.optString("cinemaEffect", "none"),
            colorFilter = o.optString("colorFilter", "original"),
            transitionStyle = o.optString("transitionStyle", "crossfade"),
            musicTrackId = o.optString("musicTrackId", "none"),
            musicVolume = o.optDouble("musicVolume", 0.6),
            beatSyncEnabled = o.optBoolean("beatSyncEnabled", false),
            watermarkEnabled = o.optBoolean("watermarkEnabled", true),
            watermarkText = o.optString("watermarkText", "Bukhori Studio"),
            watermarkPosition = o.optString("watermarkPosition", "bottom_right"),
            clips = clips,
            voiceovers = vos,
            updatedBy = o.optString("updatedBy", LOCAL_OWNER_ID),
            updatedByName = o.optString("updatedByName", "Editor Lokal"),
            lastSyncAction = o.optString("lastSyncAction"),
            createdAt = Timestamp(o.optLong("createdAtSec", 0L), 0),
            updatedAt = Timestamp(o.optLong("updatedAtSec", 0L), 0)
        )
    }

    private fun encodeClip(c: TimelineClip): JSONObject {
        return JSONObject().apply {
            put("id", c.id)
            put("title", c.title)
            put("mediaType", c.mediaType)
            put("localUri", c.localUri)
            put("startMs", c.startMs)
            put("endMs", c.endMs)
            put("durationMs", c.durationMs)
            put("speed", c.speed)
            put("speedMode", c.speedMode)
            put("preserveAudioPitch", c.preserveAudioPitch)
            put("muted", c.muted)
            put("cutStartMs", c.cutStartMs)
            put("cutEndMs", c.cutEndMs)
            put("brightness", c.brightness)
            put("contrast", c.contrast)
            put("saturation", c.saturation)
            put("colorFilter", c.colorFilter)
            put("stabilized", c.stabilized)
            put("stabilizerMode", c.stabilizerMode)
            put("stabilizerSmoothness", c.stabilizerSmoothness)
            put("stabilizerCropMargin", c.stabilizerCropMargin)
            put("shakeReductionPercent", c.shakeReductionPercent)
            put("keyframes", JSONArray().apply {
                c.keyframes.forEach { kf ->
                    put(JSONObject().apply {
                        put("id", kf.id)
                        put("timeOffsetMs", kf.timeOffsetMs)
                        put("scale", kf.scale)
                        put("positionX", kf.positionX)
                        put("positionY", kf.positionY)
                        put("opacity", kf.opacity)
                        put("easing", kf.easing)
                    })
                }
            })
            put("subtitles", JSONArray().apply {
                c.subtitles.forEach { sub ->
                    put(JSONObject().apply {
                        put("id", sub.id)
                        put("startMs", sub.startMs)
                        put("endMs", sub.endMs)
                        put("text", sub.text)
                        put("stylePreset", sub.stylePreset)
                        put("languageTag", sub.languageTag)
                    })
                }
            })
        }
    }

    private fun decodeClip(o: JSONObject): TimelineClip {
        val kfArr = o.optJSONArray("keyframes") ?: JSONArray()
        val kfs = (0 until kfArr.length()).map { idx ->
            val k = kfArr.getJSONObject(idx)
            ClipKeyframe(
                id = k.optString("id"),
                timeOffsetMs = k.optLong("timeOffsetMs"),
                scale = k.optDouble("scale", 1.0),
                positionX = k.optDouble("positionX", 0.0),
                positionY = k.optDouble("positionY", 0.0),
                opacity = k.optDouble("opacity", 1.0),
                easing = k.optString("easing", "ease_in_out")
            )
        }
        val subArr = o.optJSONArray("subtitles") ?: JSONArray()
        val subs = (0 until subArr.length()).map { idx ->
            val s = subArr.getJSONObject(idx)
            SubtitleCue(
                id = s.optString("id"),
                startMs = s.optLong("startMs"),
                endMs = s.optLong("endMs"),
                text = s.optString("text"),
                stylePreset = s.optString("stylePreset", "cinema_bottom"),
                languageTag = s.optString("languageTag", "id-ID")
            )
        }
        return TimelineClip(
            id = o.optString("id"),
            title = o.optString("title"),
            mediaType = o.optString("mediaType", "video"),
            localUri = o.optString("localUri"),
            startMs = o.optLong("startMs", 0L),
            endMs = o.optLong("endMs", 5000L),
            durationMs = o.optLong("durationMs", 5000L),
            speed = o.optDouble("speed", 1.0),
            speedMode = o.optString("speedMode", "uniform"),
            preserveAudioPitch = o.optBoolean("preserveAudioPitch", true),
            muted = o.optBoolean("muted", false),
            cutStartMs = o.optLong("cutStartMs", 0L),
            cutEndMs = o.optLong("cutEndMs", 0L),
            brightness = o.optDouble("brightness", 0.0),
            contrast = o.optDouble("contrast", 0.0),
            saturation = o.optDouble("saturation", 0.0),
            colorFilter = o.optString("colorFilter", "inherit"),
            stabilized = o.optBoolean("stabilized", false),
            stabilizerMode = o.optString("stabilizerMode", "standard"),
            stabilizerSmoothness = o.optDouble("stabilizerSmoothness", 0.70),
            stabilizerCropMargin = o.optDouble("stabilizerCropMargin", 0.10),
            shakeReductionPercent = o.optInt("shakeReductionPercent", 0),
            keyframes = kfs,
            subtitles = subs
        )
    }

    private fun encodeVoiceover(v: VoiceoverTrack): JSONObject {
        return JSONObject().apply {
            put("id", v.id)
            put("title", v.title)
            put("localPath", v.localPath)
            put("timelineOffsetMs", v.timelineOffsetMs)
            put("durationMs", v.durationMs)
            put("noiseReductionLevel", v.noiseReductionLevel)
            put("gain", v.gain)
            put("waveformPeaks", JSONArray(v.waveformPeaks))
        }
    }

    private fun decodeVoiceover(o: JSONObject): VoiceoverTrack {
        val peaksArr = o.optJSONArray("waveformPeaks") ?: JSONArray()
        val peaks = (0 until peaksArr.length()).map { peaksArr.optDouble(it, 0.2) }
        return VoiceoverTrack(
            id = o.optString("id"),
            title = o.optString("title"),
            localPath = o.optString("localPath"),
            timelineOffsetMs = o.optLong("timelineOffsetMs", 0L),
            durationMs = o.optLong("durationMs", 0L),
            noiseReductionLevel = o.optString("noiseReductionLevel", "studio_clean"),
            gain = o.optDouble("gain", 1.0),
            waveformPeaks = peaks
        )
    }

    companion object {
        const val LOCAL_OWNER_ID = "local_full_studio"
    }
}
