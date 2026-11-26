package com.example.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.data.model.TimelineClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Media3 AudioProcessor attached to ExoPlayer's DefaultAudioSink to measure real-time
 * PCM audio RMS & peak amplitude directly from Media3 playback buffers at ~60fps.
 */
@UnstableApi
class RealTimeWaveformAudioProcessor : BaseAudioProcessor() {

    private val _liveAmplitude = MutableStateFlow(0f)
    val liveAmplitude: StateFlow<Float> = _liveAmplitude.asStateFlow()

    private val _liveDb = MutableStateFlow(-60f)
    val liveDb: StateFlow<Float> = _liveDb.asStateFlow()

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        return if (supported) inputAudioFormat else AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val dup = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val rms = computeBufferRms(dup, inputAudioFormat.encoding)
        val boosted = (rms * 2.6f).coerceIn(0f, 1f)
        val smoothed = (_liveAmplitude.value * 0.45f + boosted * 0.55f).coerceIn(0f, 1f)
        _liveAmplitude.value = smoothed
        _liveDb.value = if (rms > 0.0005f) {
            (20f * log10(rms)).coerceIn(-60f, 0f)
        } else {
            -60f
        }

        val out = replaceOutputBuffer(remaining)
        out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() {
        _liveAmplitude.value = 0f
        _liveDb.value = -60f
    }

    override fun onReset() {
        _liveAmplitude.value = 0f
        _liveDb.value = -60f
    }

    companion object {
        fun computeBufferRms(buffer: ByteBuffer, encoding: Int): Float {
            return when (encoding) {
                C.ENCODING_PCM_FLOAT -> {
                    val floatBuf = buffer.asFloatBuffer()
                    val count = floatBuf.remaining()
                    if (count == 0) return 0f
                    val step = (count / 64).coerceAtLeast(1)
                    var sumSq = 0.0
                    var sampled = 0
                    var i = 0
                    while (i < count) {
                        val s = floatBuf.get(i).toDouble().coerceIn(-1.0, 1.0)
                        sumSq += s * s
                        sampled++
                        i += step
                    }
                    if (sampled == 0) 0f else sqrt(sumSq / sampled).toFloat()
                }
                C.ENCODING_PCM_16BIT -> {
                    val shortBuf = buffer.asShortBuffer()
                    val count = shortBuf.remaining()
                    if (count == 0) return 0f
                    val step = (count / 64).coerceAtLeast(1)
                    var sumSq = 0.0
                    var sampled = 0
                    var i = 0
                    while (i < count) {
                        val s = shortBuf.get(i) / 32768.0
                        sumSq += s * s
                        sampled++
                        i += step
                    }
                    if (sampled == 0) 0f else sqrt(sumSq / sampled).toFloat()
                }
                else -> 0f
            }
        }
    }
}

/**
 * Extracts normalized audio amplitude envelope bars across a clip's [startMs, endMs]
 * using Android media decoding so the waveform visualizer beneath the preview window
 * reflects actual audio peaks along the timeline.
 */
object Media3AudioWaveformExtractor {

    suspend fun extractClipWaveform(
        context: Context,
        clip: TimelineClip,
        bucketCount: Int = 64
    ): List<Float> = withContext(Dispatchers.IO) {
        if (clip.mediaType != "video" || clip.muted || clip.localUri.isBlank()) {
            return@withContext emptyList()
        }
        extractUriWaveform(
            context = context,
            uri = Uri.parse(clip.localUri),
            startMs = clip.startMs,
            endMs = clip.endMs,
            bucketCount = bucketCount
        )
    }

    suspend fun extractUriWaveform(
        context: Context,
        uri: Uri,
        startMs: Long = 0L,
        endMs: Long = 30_000L,
        bucketCount: Int = 64
    ): List<Float> = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrack < 0 || audioFormat == null) return@withContext emptyList()

            extractor.selectTrack(audioTrack)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: return@withContext emptyList()
            val sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else 44100
            val channels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 1

            val safeStartMs = startMs.coerceAtLeast(0L)
            val safeEndMs = endMs.coerceAtLeast(safeStartMs + 500L).coerceAtMost(safeStartMs + 90_000L)
            val startUs = safeStartMs * 1000L
            val endUs = safeEndMs * 1000L
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(audioFormat, null, null, 0)
                start()
            }

            val info = MediaCodec.BufferInfo()
            val downsampled = ArrayList<Float>(1024)
            var sawInEos = false
            var sawOutEos = false
            val stride = (sampleRate * channels / 80).coerceAtLeast(channels)

            while (!sawOutEos && downsampled.size < 4096) {
                if (!sawInEos) {
                    val inIdx = codec.dequeueInputBuffer(5000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val size = extractor.readSampleData(inBuf, 0)
                            val pts = extractor.sampleTime
                            if (size < 0 || pts > endUs) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5000L)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0 && info.presentationTimeUs >= startUs) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val totalShorts = shortBuf.remaining()
                        var idx = 0
                        while (idx < totalShorts) {
                            val norm = abs(shortBuf.get(idx) / 32768f)
                            downsampled.add(norm)
                            idx += stride
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutEos = true
                    }
                }
            }

            bucketizeAmplitudes(downsampled, bucketCount)
        } catch (_: Exception) {
            emptyList()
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

    fun bucketizeAmplitudes(samples: List<Float>, bucketCount: Int): List<Float> {
        if (samples.isEmpty() || bucketCount <= 0) return emptyList()
        val buckets = MutableList(bucketCount) { 0f }
        for (b in 0 until bucketCount) {
            val from = (b * samples.size) / bucketCount
            val to = (((b + 1) * samples.size) / bucketCount).coerceAtLeast(from + 1).coerceAtMost(samples.size)
            var sumSq = 0.0
            var peak = 0f
            for (i in from until to) {
                val v = samples[i].coerceIn(0f, 1f)
                sumSq += v * v
                if (v > peak) peak = v
            }
            val rms = sqrt(sumSq / (to - from).coerceAtLeast(1)).toFloat()
            buckets[b] = (rms * 0.65f + peak * 0.35f).coerceIn(0f, 1f)
        }
        val maxVal = buckets.maxOrNull()?.coerceAtLeast(0.04f) ?: 1f
        return buckets.map { (it / maxVal).coerceIn(0.06f, 1.0f) }
    }
}
