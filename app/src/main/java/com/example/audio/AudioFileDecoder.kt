package com.example.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.example.dsp.KomaSystem
import com.example.dsp.PitchFrame
import com.example.dsp.PitchTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Decodes local mp3/wav/m4a/aac audio files via MediaExtractor + MediaCodec
 * through the exact same pYIN pitch-tracking pipeline as live microphone audio.
 * Zero network transfer; runs completely offline on device.
 */
class AudioFileDecoder(private val context: Context) {

    data class DecodeProgress(
        val progress: Float,
        val frame: PitchFrame?,
        val totalDurationMs: Long
    )

    suspend fun analyzeAudioFile(
        uri: Uri,
        confidenceThreshold: Double,
        voiceRange: KomaSystem.VoiceRange,
        engineMode: com.example.data.PitchEngineMode = com.example.data.PitchEngineMode.PYIN_FAST,
        vibratoSmoothing: Boolean = true,
        analysisProfile: com.example.data.AnalysisProfile = com.example.data.AnalysisProfile.DENGELI,
        onProgress: suspend (DecodeProgress) -> Unit
    ): Long = withContext(Dispatchers.Default) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = trackFormat
                    break
                }
            }
            if (audioTrackIndex == -1 || format == null) {
                throw IllegalArgumentException("Seçilen dosyada desteklenen ses izi bulunamadı.")
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val durationMs = durationUs / 1000L

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val targetRate = PitchTracker.TARGET_SAMPLE_RATE
            val tracker = PitchTracker(targetRate)
            val resampledList = ArrayList<Float>(16384)
            var readCursor = 0
            var totalTargetSamples = 0L

            var inputChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1
            var inputSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else targetRate

            var sawInputEOS = false
            var sawOutputEOS = false
            val info = MediaCodec.BufferInfo()
            var lastProgressEmitMs = 0L
            val resampleRatio = inputSampleRate.toDouble() / targetRate.toDouble()
            var currentRatio = resampleRatio
            var resamplePhase = 0.0
            var lastMonoSample = 0f

            val frameBuf = FloatArray(PitchTracker.FRAME_SIZE)

            while (!sawOutputEOS && currentCoroutineContext().isActive) {
                if (!sawInputEOS) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                sawInputEOS = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        inputChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        inputSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        currentRatio = inputSampleRate.toDouble() / targetRate.toDouble()
                    }
                } else if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val totalShorts = shortBuf.remaining()
                        val framesInChunk = totalShorts / inputChannels

                        val monoChunk = FloatArray(framesInChunk)
                        for (f in 0 until framesInChunk) {
                            var sum = 0f
                            for (ch in 0 until inputChannels) {
                                sum += shortBuf.get() / 32768.0f
                            }
                            monoChunk[f] = sum / inputChannels
                        }

                        // Linear interpolation resample to 22050 Hz
                        var pos = resamplePhase
                        while (pos < framesInChunk.toDouble()) {
                            val idx = pos.toInt()
                            val frac = (pos - idx).toFloat()
                            val s0 = if (idx == 0) lastMonoSample else monoChunk[idx - 1]
                            val s1 = monoChunk[min(idx, framesInChunk - 1)]
                            resampledList.add(s0 + (s1 - s0) * frac)
                            pos += currentRatio
                        }
                        resamplePhase = pos - framesInChunk.toDouble()
                        if (framesInChunk > 0) {
                            lastMonoSample = monoChunk[framesInChunk - 1]
                        }

                        // Process complete 10ms frames
                        while (resampledList.size - readCursor >= PitchTracker.FRAME_SIZE) {
                            for (k in 0 until PitchTracker.FRAME_SIZE) {
                                frameBuf[k] = resampledList[readCursor + k]
                            }
                            val tsMs = (totalTargetSamples * 1000L) / targetRate
                            val pitchFrame = tracker.processFrame(
                                pcm = frameBuf,
                                offset = 0,
                                timestampMs = tsMs,
                                confidenceThreshold = confidenceThreshold,
                                voiceRange = voiceRange,
                                engineMode = engineMode,
                                vibratoSmoothing = vibratoSmoothing,
                                profile = analysisProfile
                            )
                            readCursor += PitchTracker.HOP_SIZE
                            totalTargetSamples += PitchTracker.HOP_SIZE

                            val progress = if (durationMs > 0) {
                                (tsMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                            } else 0f

                            // Emit every frame to classifier; throttle UI progress callbacks if needed
                            if (tsMs - lastProgressEmitMs >= 10L) {
                                lastProgressEmitMs = tsMs
                                onProgress(DecodeProgress(progress, pitchFrame, durationMs))
                            }
                        }

                        // Compact consumed samples periodically to keep memory tiny
                        if (readCursor > 16384) {
                            val remaining = resampledList.subList(readCursor, resampledList.size).toList()
                            resampledList.clear()
                            resampledList.addAll(remaining)
                            readCursor = 0
                        }
                    }

                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEOS = true
                    }
                }
            }

            val finalDuration = if (durationMs > 0) durationMs else (totalTargetSamples * 1000L) / targetRate
            onProgress(DecodeProgress(1f, null, finalDuration))
            finalDuration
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
}
