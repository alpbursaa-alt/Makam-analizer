package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import com.example.dsp.KomaSystem
import com.example.dsp.PitchFrame
import com.example.dsp.PitchTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Smooth microphone capture tuned for natural human voice/ezan recitation:
 * uses VOICE_RECOGNITION (fallback MIC / UNPROCESSED) with OEM speech effects disabled,
 * then applies a lightweight DC-blocker/high-pass (~65 Hz) and gentle low-pass pre-filter
 * before pitch analysis so breath pops and harsh hiss never disturb the pitch curve.
 * Optionally writes the raw local WAV recording only when user enables "Kayıtları sakla".
 */
class AudioEngine(private val context: Context) {

    data class MicSessionResult(
        val savedAudioPath: String? = null
    )

    @Volatile
    var lastSavedAudioPath: String? = null
        private set

    @Volatile
    var activeSampleRate: Int = PitchTracker.TARGET_SAMPLE_RATE
        private set

    @SuppressLint("MissingPermission")
    fun capturePitchStream(
        confidenceThresholdProvider: () -> Double,
        voiceRangeProvider: () -> KomaSystem.VoiceRange,
        engineModeProvider: () -> com.example.data.PitchEngineMode,
        vibratoSmoothingProvider: () -> Boolean,
        analysisProfileProvider: () -> com.example.data.AnalysisProfile = { com.example.data.AnalysisProfile.DENGELI },
        saveRawAudio: Boolean
    ): Flow<PitchFrame> = flow {
        val sampleRate = PitchTracker.TARGET_SAMPLE_RATE
        activeSampleRate = sampleRate
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT

        val minBufBytes = AudioRecord.getMinBufferSize(sampleRate, channelConfig, encoding)
            .coerceAtLeast(PitchTracker.FRAME_SIZE * 4)

        val audioRecord = createRawAudioRecord(sampleRate, channelConfig, encoding, minBufBytes)
            ?: throw IllegalStateException("Mikrofon başlatılamadı. Lütfen izinleri ve cihazı kontrol edin.")

        // Explicitly disable voice processing effects if attached to session
        val sessionId = audioRecord.audioSessionId
        var aec: AcousticEchoCanceler? = null
        var ns: NoiseSuppressor? = null
        var agc: AutomaticGainControl? = null
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = false }
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(sessionId)?.apply { enabled = false }
            }
            if (AutomaticGainControl.isAvailable()) {
                agc = AutomaticGainControl.create(sessionId)?.apply { enabled = false }
            }
        } catch (_: Exception) {
            // Some emulators/devices disallow querying effects; raw source still applies.
        }

        val wavFile: File? = if (saveRawAudio) {
            val dir = File(context.filesDir, "recordings").apply { mkdirs() }
            File(dir, "icra_${System.currentTimeMillis()}.wav")
        } else {
            null
        }
        lastSavedAudioPath = wavFile?.absolutePath
        val wavOut = wavFile?.let { f ->
            FileOutputStream(f).also { out ->
                out.write(ByteArray(44)) // reserve WAV header
            }
        }
        var totalPcmBytesWritten = 0L

        val tracker = PitchTracker(sampleRate)
        val readShorts = ShortArray(PitchTracker.HOP_SIZE * 2)
        val ringBuffer = FloatArray(PitchTracker.FRAME_SIZE * 4)
        var ringWrite = 0
        var samplesSinceHop = 0
        var totalSamples = 0L

        // Lightweight musical vocal pre-conditioning filter (HPF ~65 Hz + LPF ~1.6/2.4 kHz)
        var prevIn = 0f
        var hpfOut = 0f
        var lpfOut = 0f
        val hpfCoeff = 0.982f

        try {
            audioRecord.startRecording()
            if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("Mikrofon kayda geçemedi.")
            }

            val linearFrame = FloatArray(PitchTracker.FRAME_SIZE)
            var consecutiveZeroReads = 0
            while (currentCoroutineContext().isActive) {
                val readCount = audioRecord.read(readShorts, 0, readShorts.size)
                if (readCount < 0) {
                    val reason = when (readCount) {
                        AudioRecord.ERROR_DEAD_OBJECT -> "Mikrofon bağlantısı kesildi (başka bir uygulama kullanıyor olabilir)."
                        AudioRecord.ERROR_INVALID_OPERATION -> "Mikrofon kaydı geçersiz duruma geçti."
                        AudioRecord.ERROR_BAD_VALUE -> "Mikrofon okuma parametreleri geçersiz."
                        else -> "Mikrofon okuma hatası (kod: $readCount)."
                    }
                    throw IllegalStateException(reason)
                }
                if (readCount == 0) {
                    consecutiveZeroReads++
                    if (consecutiveZeroReads >= 40) {
                        throw IllegalStateException("Mikrofondan ses verisi alınamıyor.")
                    }
                    delay(10L)
                    continue
                }
                consecutiveZeroReads = 0

                if (wavOut != null) {
                    val bb = ByteBuffer.allocate(readCount * 2).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until readCount) {
                        bb.putShort(readShorts[i])
                    }
                    wavOut.write(bb.array())
                    totalPcmBytesWritten += readCount * 2L
                }

                val activeMode = engineModeProvider()
                // Smooth low-pass corner: ~1.6 kHz for vocal/ezan, ~2.4 kHz for instruments
                val lpfAlpha = if (activeMode == com.example.data.PitchEngineMode.HARMONIC_INSTRUMENT) {
                    0.50f
                } else {
                    0.36f
                }

                for (i in 0 until readCount) {
                    val rawSample = readShorts[i] / 32768.0f
                    // 1-pole DC blocker / high-pass removes breath pops and handling rumble
                    hpfOut = rawSample - prevIn + hpfCoeff * hpfOut
                    prevIn = rawSample
                    // 1-pole gentle low-pass tames harsh hiss/sibilance without shifting pitch
                    lpfOut += lpfAlpha * (hpfOut - lpfOut)

                    ringBuffer[ringWrite] = lpfOut
                    ringWrite = (ringWrite + 1) % ringBuffer.size
                    samplesSinceHop++
                    totalSamples++

                    if (samplesSinceHop >= PitchTracker.HOP_SIZE && totalSamples >= PitchTracker.FRAME_SIZE) {
                        samplesSinceHop = 0
                        // Copy latest FRAME_SIZE samples chronologically
                        val startIdx = (ringWrite - PitchTracker.FRAME_SIZE + ringBuffer.size) % ringBuffer.size
                        for (k in 0 until PitchTracker.FRAME_SIZE) {
                            linearFrame[k] = ringBuffer[(startIdx + k) % ringBuffer.size]
                        }
                        val tsMs = (totalSamples * 1000L) / sampleRate
                        val frame = tracker.processFrame(
                            pcm = linearFrame,
                            offset = 0,
                            timestampMs = tsMs,
                            confidenceThreshold = confidenceThresholdProvider(),
                            voiceRange = voiceRangeProvider(),
                            engineMode = engineModeProvider(),
                            vibratoSmoothing = vibratoSmoothingProvider(),
                            profile = analysisProfileProvider()
                        )
                        emit(frame)
                    }
                }
            }
        } finally {
            try {
                if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop()
                }
                audioRecord.release()
            } catch (_: Exception) {
            }
            try {
                aec?.release()
                ns?.release()
                agc?.release()
            } catch (_: Exception) {
            }
            try {
                wavOut?.flush()
                wavOut?.close()
                if (wavFile != null && totalPcmBytesWritten > 0L) {
                    writeWavHeader(wavFile, totalPcmBytesWritten, sampleRate, 1, 16)
                }
            } catch (_: Exception) {
            }
        }
    }.flowOn(Dispatchers.IO)

    @SuppressLint("MissingPermission")
    private fun createRawAudioRecord(
        sampleRate: Int,
        channelConfig: Int,
        encoding: Int,
        minBufBytes: Int
    ): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.UNPROCESSED
        )
        for (source in sources) {
            try {
                val rec = AudioRecord(source, sampleRate, channelConfig, encoding, minBufBytes * 3)
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    return rec
                } else {
                    rec.release()
                }
            } catch (_: Exception) {
                // try next source
            }
        }
        return null
    }

    private fun writeWavHeader(
        file: File,
        totalAudioLen: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        val totalDataLen = totalAudioLen + 36
        val byteRate = sampleRate * channels * bitsPerSample / 8L
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen.toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate.toInt())
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(totalAudioLen.toInt())
        }
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header.array())
        }
    }
}
