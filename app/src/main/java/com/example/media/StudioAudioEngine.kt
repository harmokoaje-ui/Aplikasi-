package com.example.media

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import com.example.data.model.AudioPreset
import com.example.data.model.NoiseReductionPreset
import com.example.data.model.VoiceoverTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Handles microphone voiceover recording with hardware NoiseSuppressor + real-time DSP
 * noise-reduction filtering (high-pass rumble filter, adaptive RMS noise gate, soft limiter),
 * plus local WAV synthesis for built-in studio background music and SFX presets.
 */
class StudioAudioEngine(private val context: Context) {

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _liveAmplitude = MutableStateFlow(0f)
    val liveAmplitude: StateFlow<Float> = _liveAmplitude.asStateFlow()

    private val _recordingDurationMs = MutableStateFlow(0L)
    val recordingDurationMs: StateFlow<Long> = _recordingDurationMs.asStateFlow()

    private val _liveWaveform = MutableStateFlow<List<Double>>(emptyList())
    val liveWaveform: StateFlow<List<Double>> = _liveWaveform.asStateFlow()

    private val _hardwareNoiseSuppressorAvailable = MutableStateFlow(NoiseSuppressor.isAvailable())
    val hardwareNoiseSuppressorAvailable: StateFlow<Boolean> = _hardwareNoiseSuppressorAvailable.asStateFlow()

    private var recordingJob: Job? = null
    private var activeRecorder: AudioRecord? = null
    private var activeNoiseSuppressor: NoiseSuppressor? = null
    private var activePcmStream: ByteArrayOutputStream? = null
    private var currentPreset: NoiseReductionPreset = NoiseReductionPreset.STUDIO_CLEAN
    private var currentOffsetMs: Long = 0L
    private var recordingStartWallMs: Long = 0L

    @SuppressLint("MissingPermission")
    fun startVoiceoverRecording(
        scope: CoroutineScope,
        timelineOffsetMs: Long,
        noiseReduction: NoiseReductionPreset
    ): Boolean {
        if (_isRecording.value) return false
        val minBufSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufSize <= 0) return false
        val bufferSize = maxOf(minBufSize * 2, 4096)

        val audioSource = if (noiseReduction != NoiseReductionPreset.OFF) {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        } else {
            MediaRecorder.AudioSource.MIC
        }

        val recorder = try {
            AudioRecord(
                audioSource,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        } catch (_: Exception) {
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return false
        }

        val suppressor = if (noiseReduction != NoiseReductionPreset.OFF && NoiseSuppressor.isAvailable()) {
            try {
                NoiseSuppressor.create(recorder.audioSessionId)?.apply {
                    enabled = true
                }
            } catch (_: Exception) {
                null
            }
        } else null

        activeRecorder = recorder
        activeNoiseSuppressor = suppressor
        activePcmStream = ByteArrayOutputStream()
        currentPreset = noiseReduction
        currentOffsetMs = timelineOffsetMs
        recordingStartWallMs = System.currentTimeMillis()
        _liveWaveform.value = emptyList()
        _recordingDurationMs.value = 0L
        _liveAmplitude.value = 0f
        _isRecording.value = true

        recorder.startRecording()

        recordingJob = scope.launch(Dispatchers.IO) {
            val readBuffer = ShortArray(bufferSize / 2)
            val byteBuffer = ByteArray(readBuffer.size * 2)
            var prevInput = 0f
            var prevOutput = 0f
            var noiseFloorRms = 120f
            var gateEnvelope = 0f
            val peaks = mutableListOf<Double>()

            while (isActive && _isRecording.value) {
                val readCount = recorder.read(readBuffer, 0, readBuffer.size)
                if (readCount > 0) {
                    applyNoiseReductionFilter(
                        samples = readBuffer,
                        count = readCount,
                        preset = noiseReduction,
                        prevInput = prevInput,
                        prevOutput = prevOutput,
                        noiseFloorRms = noiseFloorRms,
                        gateEnvelope = gateEnvelope
                    ).also { state ->
                        prevInput = state.prevInput
                        prevOutput = state.prevOutput
                        noiseFloorRms = state.noiseFloorRms
                        gateEnvelope = state.gateEnvelope
                    }

                    var sumSq = 0.0
                    for (i in 0 until readCount) {
                        val s = readBuffer[i]
                        sumSq += s.toDouble() * s.toDouble()
                        byteBuffer[i * 2] = (s.toInt() and 0xFF).toByte()
                        byteBuffer[i * 2 + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
                    }
                    activePcmStream?.write(byteBuffer, 0, readCount * 2)

                    val rms = sqrt(sumSq / readCount).toFloat()
                    val normalized = (rms / 9000f).coerceIn(0f, 1f)
                    _liveAmplitude.value = normalized
                    _recordingDurationMs.value = System.currentTimeMillis() - recordingStartWallMs

                    if (peaks.size < 48 || readCount > 0) {
                        peaks.add(normalized.toDouble().coerceIn(0.08, 1.0))
                        if (peaks.size > 48) {
                            peaks.removeAt(0)
                        }
                        _liveWaveform.value = peaks.toList()
                    }
                }
            }
        }
        return true
    }

    suspend fun stopVoiceoverRecording(trackTitle: String): VoiceoverTrack? = withContext(Dispatchers.IO) {
        if (!_isRecording.value) return@withContext null
        _isRecording.value = false
        recordingJob?.cancel()
        recordingJob = null

        try {
            activeRecorder?.stop()
        } catch (_: Exception) {
        }
        try {
            activeNoiseSuppressor?.release()
        } catch (_: Exception) {
        }
        try {
            activeRecorder?.release()
        } catch (_: Exception) {
        }
        activeNoiseSuppressor = null
        activeRecorder = null

        val pcmBytes = activePcmStream?.toByteArray() ?: ByteArray(0)
        activePcmStream = null

        if (pcmBytes.size < 1600) {
            return@withContext null
        }

        val dir = File(context.filesDir, "voiceovers").apply { mkdirs() }
        val voId = "vo_${UUID.randomUUID().toString().take(8)}"
        val wavFile = File(dir, "$voId.wav")
        writeWavFile(wavFile, pcmBytes, SAMPLE_RATE, 1, 16)

        val durationMs = ((pcmBytes.size / 2L) * 1000L / SAMPLE_RATE).coerceAtLeast(400L)
        val peaks = _liveWaveform.value.ifEmpty { listOf(0.25, 0.55, 0.8, 0.4, 0.65) }
        _liveAmplitude.value = 0f

        VoiceoverTrack(
            id = voId,
            title = trackTitle,
            localPath = wavFile.absolutePath,
            timelineOffsetMs = currentOffsetMs,
            durationMs = durationMs,
            noiseReductionLevel = currentPreset.id,
            gain = 1.0,
            waveformPeaks = peaks
        )
    }

    private data class DspFilterState(
        val prevInput: Float,
        val prevOutput: Float,
        val noiseFloorRms: Float,
        val gateEnvelope: Float
    )

    private fun applyNoiseReductionFilter(
        samples: ShortArray,
        count: Int,
        preset: NoiseReductionPreset,
        prevInput: Float,
        prevOutput: Float,
        noiseFloorRms: Float,
        gateEnvelope: Float
    ): DspFilterState {
        if (preset == NoiseReductionPreset.OFF) {
            return DspFilterState(prevInput, prevOutput, noiseFloorRms, gateEnvelope)
        }

        // First-order IIR high-pass filter (~85Hz-120Hz) removes mic rumble, wind, and AC hum
        val rcAlpha = when (preset) {
            NoiseReductionPreset.LIGHT -> 0.96f
            NoiseReductionPreset.STUDIO_CLEAN -> 0.94f
            NoiseReductionPreset.BROADCAST -> 0.91f
            NoiseReductionPreset.OFF -> 1.0f
        }
        val gateMultiplier = when (preset) {
            NoiseReductionPreset.LIGHT -> 1.4f
            NoiseReductionPreset.STUDIO_CLEAN -> 2.1f
            NoiseReductionPreset.BROADCAST -> 2.8f
            NoiseReductionPreset.OFF -> 0f
        }
        val floorAttenuation = when (preset) {
            NoiseReductionPreset.LIGHT -> 0.45f
            NoiseReductionPreset.STUDIO_CLEAN -> 0.18f
            NoiseReductionPreset.BROADCAST -> 0.06f
            NoiseReductionPreset.OFF -> 1.0f
        }
        val makeupGain = when (preset) {
            NoiseReductionPreset.LIGHT -> 1.08f
            NoiseReductionPreset.STUDIO_CLEAN -> 1.22f
            NoiseReductionPreset.BROADCAST -> 1.38f
            NoiseReductionPreset.OFF -> 1.0f
        }

        var xPrev = prevInput
        var yPrev = prevOutput
        var sumSq = 0.0
        for (i in 0 until count) {
            val x = samples[i].toFloat()
            val y = rcAlpha * (yPrev + x - xPrev)
            xPrev = x
            yPrev = y
            sumSq += y * y
        }
        val frameRms = sqrt(sumSq / count.coerceAtLeast(1)).toFloat()
        val updatedFloor = if (frameRms < noiseFloorRms * 1.35f) {
            noiseFloorRms * 0.9f + frameRms * 0.1f
        } else {
            noiseFloorRms * 0.995f + frameRms * 0.005f
        }.coerceIn(40f, 1500f)

        val targetGate = if (frameRms > updatedFloor * gateMultiplier) 1.0f else floorAttenuation
        var env = gateEnvelope
        val smoothCoeff = if (targetGate > env) 0.25f else 0.08f
        env += (targetGate - env) * smoothCoeff

        var x2Prev = prevInput
        var y2Prev = prevOutput
        for (i in 0 until count) {
            val x = samples[i].toFloat()
            val hp = rcAlpha * (y2Prev + x - x2Prev)
            x2Prev = x
            y2Prev = hp
            // Soft saturation compressor for crisp broadcast vocal presence
            val boosted = hp * env * makeupGain
            val limited = if (abs(boosted) > 26000f) {
                val sign = if (boosted >= 0f) 1f else -1f
                sign * (26000f + (abs(boosted) - 26000f) * 0.2f)
            } else boosted
            samples[i] = limited.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort()
        }
        return DspFilterState(x2Prev, y2Prev, updatedFloor, env)
    }

    /**
     * Generates real playable WAV files on first access for built-in studio music tracks & SFX
     * so users can preview and export real audio mixes offline or online.
     */
    suspend fun ensureBuiltInAudioFile(presetId: String): File? = withContext(Dispatchers.IO) {
        if (presetId == "none") return@withContext null
        val dir = File(context.filesDir, "studio_audio").apply { mkdirs() }
        val outFile = File(dir, "$presetId.wav")
        if (outFile.exists() && outFile.length() > 1024) return@withContext outFile

        val durationSec = when {
            presetId.startsWith("sfx_") -> 2
            else -> 12
        }
        val totalSamples = SAMPLE_RATE * durationSec
        val pcm = ByteArray(totalSamples * 2)

        when (presetId) {
            "cinema_horizon" -> synthesizeAmbientChords(pcm, totalSamples, floatArrayOf(130.81f, 196.00f, 246.94f, 293.66f), bpm = 92)
            "neon_pulse" -> synthesizeSynthBeat(pcm, totalSamples, baseFreq = 110f, bpm = 124)
            "lofi_midnight" -> synthesizeAmbientChords(pcm, totalSamples, floatArrayOf(146.83f, 220.00f, 261.63f, 329.63f), bpm = 84)
            "acoustic_breeze" -> synthesizeAmbientChords(pcm, totalSamples, floatArrayOf(164.81f, 246.94f, 329.63f, 392.00f), bpm = 108)
            "sfx_whoosh" -> synthesizeWhoosh(pcm, totalSamples)
            "sfx_boom" -> synthesizeBoom(pcm, totalSamples)
            "sfx_shutter" -> synthesizeShutter(pcm, totalSamples)
            else -> synthesizeAmbientChords(pcm, totalSamples, floatArrayOf(130.81f, 196.00f, 261.63f, 329.63f), bpm = 100)
        }

        writeWavFile(outFile, pcm, SAMPLE_RATE, 1, 16)
        outFile
    }

    private fun synthesizeAmbientChords(pcm: ByteArray, totalSamples: Int, freqs: FloatArray, bpm: Int) {
        val beatSamples = (SAMPLE_RATE * 60) / bpm
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val beatPos = (i % beatSamples).toDouble() / beatSamples
            val pulse = 0.65 + 0.35 * sin(PI * beatPos)
            var sampleVal = 0.0
            freqs.forEachIndexed { idx, f ->
                sampleVal += sin(2.0 * PI * f * t + idx * 0.4) * (0.22 / (idx + 1))
            }
            val fadeIn = (t / 0.4).coerceIn(0.0, 1.0)
            val fadeOut = ((totalSamples - i).toDouble() / (SAMPLE_RATE * 0.4)).coerceIn(0.0, 1.0)
            val s = (sampleVal * pulse * fadeIn * fadeOut * 22000.0).toInt().coerceIn(-32767, 32767)
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
    }

    private fun synthesizeSynthBeat(pcm: ByteArray, totalSamples: Int, baseFreq: Float, bpm: Int) {
        val beatSamples = (SAMPLE_RATE * 60) / bpm
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val beatProgress = (i % beatSamples).toDouble() / beatSamples
            val kickEnv = exp(-beatProgress * 9.0)
            val kick = sin(2.0 * PI * (baseFreq * 0.55 + 65.0 * kickEnv) * t) * kickEnv * 0.55
            val arpNote = if (((i / (beatSamples / 2)) % 2) == 0) baseFreq * 2.0 else baseFreq * 3.0
            val synth = sin(2.0 * PI * arpNote * t) * 0.18
            val s = ((kick + synth) * 20000.0).toInt().coerceIn(-32767, 32767)
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
    }

    private fun synthesizeWhoosh(pcm: ByteArray, totalSamples: Int) {
        var seed = 1337
        for (i in 0 until totalSamples) {
            seed = (seed * 1103515245 + 12345) and 0x7fffffff
            val noise = (seed / 1073741824.0) - 1.0
            val p = i.toDouble() / totalSamples
            val env = sin(PI * p)
            val sweep = sin(2.0 * PI * (120.0 + 480.0 * p) * (i.toDouble() / SAMPLE_RATE))
            val s = ((noise * 0.35 + sweep * 0.25) * env * 20000.0).toInt().coerceIn(-32767, 32767)
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
    }

    private fun synthesizeBoom(pcm: ByteArray, totalSamples: Int) {
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 3.2)
            val freq = 95.0 * exp(-t * 2.5) + 36.0
            val s = (sin(2.0 * PI * freq * t) * env * 26000.0).toInt().coerceIn(-32767, 32767)
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
    }

    private fun synthesizeShutter(pcm: ByteArray, totalSamples: Int) {
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val click1 = if (t < 0.04) sin(2.0 * PI * 1400.0 * t) * exp(-t * 90.0) else 0.0
            val click2 = if (t in 0.08..0.13) sin(2.0 * PI * 1900.0 * (t - 0.08)) * exp(-(t - 0.08) * 90.0) else 0.0
            val s = ((click1 + click2) * 26000.0).toInt().coerceIn(-32767, 32767)
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
    }

    private fun writeWavFile(file: File, pcmData: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + pcmData.size)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort())
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmData.size)
        }.array()

        FileOutputStream(file).use { out ->
            out.write(header)
            out.write(pcmData)
        }
    }

    companion object {
        const val SAMPLE_RATE = 44100

        val BUILT_IN_AUDIO_PRESETS = listOf(
            AudioPreset("none", "Tanpa Musik Latar", "Musik", 0, "00:00"),
            AudioPreset("cinema_horizon", "Cinematic Horizon", "Musik", 92, "00:12"),
            AudioPreset("neon_pulse", "Neon Pulse Beat", "Musik", 124, "00:12"),
            AudioPreset("lofi_midnight", "Lo-Fi Midnight", "Musik", 84, "00:12"),
            AudioPreset("acoustic_breeze", "Acoustic Breeze", "Musik", 108, "00:12"),
            AudioPreset("sfx_whoosh", "Transisi Whoosh", "SFX", 0, "00:02"),
            AudioPreset("sfx_boom", "Layar Lebar Boom", "SFX", 0, "00:02"),
            AudioPreset("sfx_shutter", "Kamera Shutter", "SFX", 0, "00:02")
        )
    }
}
