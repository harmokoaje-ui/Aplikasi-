package com.example.media

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.data.model.SubtitleCue
import com.example.data.model.TimelineClip
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.nio.ByteOrder
import kotlin.math.sqrt

data class SubtitleLanguageOption(
    val tag: String,
    val label: String,
    val shortLabel: String
)

data class SpeechWindow(
    val startMs: Long,
    val endMs: Long,
    val energyRms: Float
)

data class SubtitleGenerationResult(
    val cues: List<SubtitleCue>,
    val usedSpeechRecognizer: Boolean,
    val detectedSpeechWindows: Int,
    val statusNote: String
)

/**
 * Extracts audio from timeline video clips using MediaExtractor + MediaCodec,
 * segments spoken voice activity (VAD), runs Android on-device SpeechRecognizer
 * (EXTRA_AUDIO_SOURCE on API 33+ or live microphone dictation), and aligns
 * timed subtitle cues onto the video timeline.
 */
object SubtitleTranscriptionEngine {

    val SUPPORTED_LANGUAGES = listOf(
        SubtitleLanguageOption("id-ID", "Bahasa Indonesia", "ID"),
        SubtitleLanguageOption("en-US", "English (US)", "EN"),
        SubtitleLanguageOption("ar-SA", "Arab (العربية)", "AR"),
        SubtitleLanguageOption("ms-MY", "Bahasa Melayu", "MY")
    )

    suspend fun transcribeVideoClip(
        context: Context,
        clip: TimelineClip,
        languageTag: String,
        stylePreset: String,
        onProgress: (Int) -> Unit
    ): SubtitleGenerationResult {
        val clipDurMs = clip.effectiveDurationMs().coerceAtLeast(1000L)
        if (clip.mediaType != "video") {
            return SubtitleGenerationResult(
                cues = emptyList(),
                usedSpeechRecognizer = false,
                detectedSpeechWindows = 0,
                statusNote = "Klip foto tidak memiliki trek audio; gunakan Dikte Mic atau Sinkronisasi Naskah."
            )
        }

        onProgress(12)
        val (pcm16k, _) = extractPcm16kMono(
            context = context,
            uri = Uri.parse(clip.localUri),
            clipStartMs = clip.startMs,
            clipEndMs = clip.endMs,
            speed = clip.speed,
            onProgress = { extractPct -> onProgress(12 + (extractPct * 0.42f).toInt()) }
        )

        if (pcm16k.isEmpty()) {
            onProgress(100)
            return SubtitleGenerationResult(
                cues = emptyList(),
                usedSpeechRecognizer = false,
                detectedSpeechWindows = 0,
                statusNote = "Tidak ada trek audio yang terdeteksi di klip ini. Coba Dikte Live Mic atau Sinkronisasi Naskah."
            )
        }

        onProgress(60)
        val speechWindows = detectSpeechWindows(
            pcmSamples = pcm16k,
            sampleRateHz = 16000,
            totalDurationMs = clipDurMs
        )

        onProgress(72)
        var recognizedText: String? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            SpeechRecognizer.isRecognitionAvailable(context)
        ) {
            recognizedText = runSpeechRecognizerOnPcm(
                context = context,
                pcm16k = pcm16k,
                languageTag = languageTag
            )
        }

        onProgress(94)
        val cues = if (!recognizedText.isNullOrBlank()) {
            alignTranscriptToWindows(
                transcriptText = recognizedText,
                windows = speechWindows,
                clipDurationMs = clipDurMs,
                stylePreset = stylePreset,
                languageTag = languageTag
            )
        } else if (speechWindows.isNotEmpty()) {
            speechWindows.take(24).mapIndexed { index, window ->
                SubtitleCue(
                    id = "sub_${clip.id.takeLast(4)}_${index + 1}",
                    startMs = window.startMs,
                    endMs = window.endMs,
                    text = "Dialog #${index + 1} (${formatTimeCompact(window.startMs)})",
                    stylePreset = stylePreset,
                    languageTag = languageTag
                )
            }
        } else {
            emptyList()
        }

        onProgress(100)
        val note = when {
            !recognizedText.isNullOrBlank() ->
                "Transkripsi suara selesai: ${cues.size} subtitle tersinkronisasi (${speechWindows.size} segmen vokal)."
            cues.isNotEmpty() ->
                "Terdeteksi ${cues.size} segmen ucapan pada audio. Ketuk segmen untuk sunting teks atau gunakan Dikte Live."
            else ->
                "Audio terlalu senyap untuk dideteksi otomatis. Gunakan Dikte Live Mic atau Tambah Manual."
        }
        return SubtitleGenerationResult(
            cues = cues,
            usedSpeechRecognizer = !recognizedText.isNullOrBlank(),
            detectedSpeechWindows = speechWindows.size,
            statusNote = note
        )
    }

    /**
     * Energy-based Voice Activity Detector (VAD) on 16kHz mono PCM samples.
     * Segments audio into readable, non-overlapping subtitle speech windows.
     */
    fun detectSpeechWindows(
        pcmSamples: ShortArray,
        sampleRateHz: Int = 16000,
        totalDurationMs: Long
    ): List<SpeechWindow> {
        if (pcmSamples.isEmpty() || totalDurationMs <= 0L) return emptyList()
        val frameSamples = (sampleRateHz / 10).coerceAtLeast(320) // 100ms per frame
        val frameRms = ArrayList<Float>((pcmSamples.size / frameSamples) + 1)

        var offset = 0
        while (offset < pcmSamples.size) {
            val end = (offset + frameSamples).coerceAtMost(pcmSamples.size)
            var sumSq = 0.0
            for (i in offset until end) {
                val norm = pcmSamples[i] / 32768.0
                sumSq += norm * norm
            }
            val rms = sqrt(sumSq / (end - offset).coerceAtLeast(1)).toFloat()
            frameRms.add(rms)
            offset = end
        }
        if (frameRms.isEmpty()) return emptyList()

        val sortedRms = frameRms.sorted()
        val noiseFloor = sortedRms[(sortedRms.size * 0.25f).toInt().coerceIn(0, sortedRms.lastIndex)]
        val peakRms = sortedRms.last()
        if (peakRms < 0.008f) return emptyList()

        val threshold = maxOf(0.015f, noiseFloor * 2.1f, peakRms * 0.18f)
        val msPerFrame = totalDurationMs.toDouble() / frameRms.size.coerceAtLeast(1)

        val rawWindows = mutableListOf<SpeechWindow>()
        var activeStartIdx: Int? = null
        var accEnergy = 0f
        var accCount = 0

        for (i in frameRms.indices) {
            val isSpeech = frameRms[i] >= threshold
            if (isSpeech) {
                if (activeStartIdx == null) activeStartIdx = i
                accEnergy += frameRms[i]
                accCount++
            } else if (activeStartIdx != null) {
                val startMs = (activeStartIdx * msPerFrame).toLong().coerceIn(0L, totalDurationMs - 300L)
                val endMs = (i * msPerFrame).toLong().coerceIn(startMs + 350L, totalDurationMs)
                rawWindows += SpeechWindow(
                    startMs = startMs,
                    endMs = endMs,
                    energyRms = if (accCount > 0) accEnergy / accCount else threshold
                )
                activeStartIdx = null
                accEnergy = 0f
                accCount = 0
            }
        }
        if (activeStartIdx != null) {
            val startMs = (activeStartIdx * msPerFrame).toLong().coerceIn(0L, totalDurationMs - 300L)
            rawWindows += SpeechWindow(
                startMs = startMs,
                endMs = totalDurationMs,
                energyRms = if (accCount > 0) accEnergy / accCount else threshold
            )
        }

        if (rawWindows.isEmpty()) return emptyList()

        // Merge tiny pauses (< 280ms)
        val merged = mutableListOf<SpeechWindow>()
        for (w in rawWindows) {
            val prev = merged.lastOrNull()
            if (prev != null && w.startMs - prev.endMs < 280L) {
                merged[merged.lastIndex] = SpeechWindow(
                    startMs = prev.startMs,
                    endMs = w.endMs,
                    energyRms = (prev.energyRms + w.energyRms) / 2f
                )
            } else {
                merged += w
            }
        }

        // Subdivide overly long windows (> 3800ms) into clean subtitle chunks (~2400ms)
        val finalWindows = mutableListOf<SpeechWindow>()
        for (w in merged) {
            val span = w.endMs - w.startMs
            if (span <= 3800L) {
                finalWindows += w.copy(endMs = maxOf(w.startMs + 650L, w.endMs).coerceAtMost(totalDurationMs))
            } else {
                val chunks = ((span + 2399L) / 2400L).toInt().coerceIn(2, 12)
                val step = span / chunks
                for (c in 0 until chunks) {
                    val s = w.startMs + c * step
                    val e = if (c == chunks - 1) w.endMs else (s + step - 40L)
                    if (e - s >= 450L) {
                        finalWindows += SpeechWindow(s, e.coerceAtMost(totalDurationMs), w.energyRms)
                    }
                }
            }
        }
        return finalWindows
    }

    /**
     * Aligns raw transcript text or user script cleanly into timed SubtitleCue slots
     * matching detected vocal windows (or balanced intervals across the clip).
     */
    fun alignTranscriptToWindows(
        transcriptText: String,
        windows: List<SpeechWindow>,
        clipDurationMs: Long,
        stylePreset: String = "cinema_bottom",
        languageTag: String = "id-ID",
        idPrefix: String = "sub"
    ): List<SubtitleCue> {
        val cleaned = transcriptText.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return emptyList()

        val dur = clipDurationMs.coerceAtLeast(800L)
        val phraseChunks = splitIntoSubtitlePhrases(cleaned, targetCount = windows.size.coerceAtLeast(1))
        if (phraseChunks.isEmpty()) return emptyList()

        val slots: List<Pair<Long, Long>> = if (windows.size >= phraseChunks.size) {
            phraseChunks.indices.map { i -> windows[i].startMs to windows[i].endMs }
        } else if (windows.isNotEmpty()) {
            // Distribute phrase chunks inside available speech windows proportionally
            val totalSpeechSpan = windows.sumOf { (it.endMs - it.startMs).coerceAtLeast(300L) }.toDouble()
            val out = mutableListOf<Pair<Long, Long>>()
            var chunkCursor = 0
            windows.forEachIndexed { idx, w ->
                val remainingChunks = phraseChunks.size - chunkCursor
                val remainingWindows = windows.size - idx
                val countHere = if (idx == windows.lastIndex) {
                    remainingChunks
                } else {
                    val share = kotlin.math.round(
                        phraseChunks.size * ((w.endMs - w.startMs) / totalSpeechSpan.coerceAtLeast(1.0))
                    ).toInt().coerceIn(1, (remainingChunks - (remainingWindows - 1)).coerceAtLeast(1))
                    share
                }
                val windowStep = ((w.endMs - w.startMs) / countHere.coerceAtLeast(1)).coerceAtLeast(450L)
                for (k in 0 until countHere) {
                    if (chunkCursor >= phraseChunks.size) break
                    val s = (w.startMs + k * windowStep).coerceIn(0L, dur - 350L)
                    val e = if (k == countHere - 1) w.endMs else (s + windowStep - 30L)
                    out += s to e.coerceIn(s + 350L, dur)
                    chunkCursor++
                }
            }
            out
        } else {
            val slotMs = (dur / phraseChunks.size).coerceAtLeast(600L)
            phraseChunks.indices.map { idx ->
                val s = (idx * slotMs).coerceIn(0L, dur - 350L)
                val e = if (idx == phraseChunks.lastIndex) dur else (s + slotMs - 40L)
                s to e.coerceIn(s + 350L, dur)
            }
        }

        return phraseChunks.zip(slots).mapIndexed { idx, (phrase, range) ->
            SubtitleCue(
                id = "${idPrefix}_${idx + 1}",
                startMs = range.first,
                endMs = range.second.coerceAtLeast(range.first + 350L),
                text = phrase,
                stylePreset = stylePreset,
                languageTag = languageTag
            )
        }
    }

    private fun splitIntoSubtitlePhrases(text: String, targetCount: Int): List<String> {
        val sentenceParts = text
            .split(Regex("(?<=[.!?\\n])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val phrases = mutableListOf<String>()
        for (part in sentenceParts) {
            val words = part.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (words.size <= 7) {
                phrases += words.joinToString(" ")
            } else {
                val maxWordsPerCue = if (targetCount > 4) 5 else 6
                var i = 0
                while (i < words.size) {
                    val end = (i + maxWordsPerCue).coerceAtMost(words.size)
                    phrases += words.subList(i, end).joinToString(" ")
                    i = end
                }
            }
        }
        return phrases.take(36)
    }

    private suspend fun extractPcm16kMono(
        context: Context,
        uri: Uri,
        clipStartMs: Long,
        clipEndMs: Long,
        speed: Double,
        onProgress: (Int) -> Unit
    ): Pair<ShortArray, Long> = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                return@withContext ShortArray(0) to 0L
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: return@withContext ShortArray(0) to 0L
            val sourceSampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            val sourceChannels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 1

            val startUs = clipStartMs.coerceAtLeast(0L) * 1000L
            val endUs = (clipEndMs.coerceAtLeast(clipStartMs + 500L) * 1000L)
                .coerceAtMost(startUs + 45_000_000L) // cap decode window to 45s per pass for fast responsiveness
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(audioFormat, null, null, 0)
                start()
            }

            val bufferInfo = MediaCodec.BufferInfo()
            val outSamples = ArrayList<Short>(16000 * 8)
            var sawInputEos = false
            var sawOutputEos = false
            var accumRatio = 0.0
            val resampleRatio = sourceSampleRate.toDouble() / (16000.0 * speed.coerceIn(0.5, 2.0))
            var lastReportedPct = 0

            while (!sawOutputEos && outSamples.size < 16000 * 45) {
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(8000L)
                    if (inIdx >= 0) {
                        val inputBuf = codec.getInputBuffer(inIdx)
                        if (inputBuf != null) {
                            val sampleSize = extractor.readSampleData(inputBuf, 0)
                            val sampleTimeUs = extractor.sampleTime
                            if (sampleSize < 0 || sampleTimeUs > endUs) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, sampleTimeUs, 0)
                                extractor.advance()
                                val pct = (((sampleTimeUs - startUs).toDouble() / (endUs - startUs).coerceAtLeast(1L)) * 100.0)
                                    .toInt().coerceIn(0, 99)
                                if (pct - lastReportedPct >= 15) {
                                    lastReportedPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 8000L)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && bufferInfo.size > 0 && bufferInfo.presentationTimeUs >= startUs) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val frameCount = shortBuf.remaining() / sourceChannels
                        for (f in 0 until frameCount) {
                            var monoSum = 0L
                            for (c in 0 until sourceChannels) {
                                monoSum += shortBuf.get()
                            }
                            val monoSample = (monoSum / sourceChannels).toInt().toShort()
                            accumRatio += 1.0
                            if (accumRatio >= resampleRatio) {
                                accumRatio -= resampleRatio
                                outSamples.add(monoSample)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEos = true
                    }
                }
            }

            onProgress(100)
            val resultArray = outSamples.toShortArray()
            val decodedDurMs = (resultArray.size * 1000L) / 16000L
            resultArray to decodedDurMs
        } catch (_: Exception) {
            ShortArray(0) to 0L
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun runSpeechRecognizerOnPcm(
        context: Context,
        pcm16k: ShortArray,
        languageTag: String
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull() ?: return null
        val readFd = pipe[0]
        val writeFd = pipe[1]

        val pcmBytes = ByteArrayOutputStream(pcm16k.size * 2).apply {
            for (sample in pcm16k) {
                write(sample.toInt() and 0xFF)
                write((sample.toInt() ushr 8) and 0xFF)
            }
        }.toByteArray()

        return withContext(Dispatchers.Main) {
            val resultDeferred = CompletableDeferred<String?>()
            var recognizer: SpeechRecognizer? = null
            val writerJob = launch(Dispatchers.IO) {
                runCatching {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeFd).use { os ->
                        os.write(pcmBytes)
                        os.flush()
                    }
                }
            }
            try {
                recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                    }
                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        if (!resultDeferred.isCompleted) {
                            resultDeferred.complete(list?.firstOrNull())
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readFd)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                }
                recognizer.startListening(intent)
                withTimeoutOrNull(14_000L) {
                    resultDeferred.await()
                }
            } catch (_: Exception) {
                null
            } finally {
                writerJob.cancel()
                runCatching { readFd.close() }
                runCatching { recognizer?.destroy() }
            }
        }
    }

    private fun formatTimeCompact(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        val tenths = ((ms % 1000L) / 100L).coerceAtLeast(0L)
        return String.format("%d.%ds", sec, tenths)
    }
}

/**
 * Live SpeechRecognizer dictation helper for recording real-time speech-to-text
 * subtitles synced to the current video timeline playhead.
 */
class LiveSubtitleDictationController(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun start(
        languageTag: String,
        onPartial: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        stop()
        if (!isAvailable()) {
            onError("Layanan Speech-to-Text perangkat tidak tersedia.")
            return
        }
        try {
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Gagal membaca mikrofon."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Izin mikrofon diperlukan."
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Tidak ada ucapan terdeteksi."
                        else -> "Dikte suara terhenti (kode $error)."
                    }
                    onError(msg)
                }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) onFinalResult(text) else onError("Ucapan tidak terbaca jelas.")
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (partial.isNotBlank()) onPartial(partial)
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer = sr
            sr.startListening(intent)
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "Gagal memulai SpeechRecognizer.")
        }
    }

    fun stop() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }
}
