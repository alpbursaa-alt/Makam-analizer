package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.data.Makam
import com.example.dsp.KomaSystem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Local real-time Turkish classical audio synthesizer (zero external samples).
 * - Dem (Drone): Warm tanbur/ney harmonic drone on karar + fifth (güçlü) + soft octave.
 * - Sample Seyir Player: Plays a gentle authentic 53-koma melodic phrase for any makam.
 */
class MakamSynthesizer {
    private val sampleRate = 22050
    private var droneJob: Job? = null
    private var seyirJob: Job? = null

    fun startDrone(
        scope: CoroutineScope,
        kararKoma: Int,
        referenceA4Hz: Double,
        ahenkOffsetKoma: Int,
        onStopped: () -> Unit = {}
    ) {
        stopDrone()
        val fundamentalHz = KomaSystem.komaToFreq((kararKoma + ahenkOffsetKoma).toDouble(), referenceA4Hz)
        // Put drone comfortably in warm low-mid range (≈ 110–220 Hz)
        var baseHz = fundamentalHz
        while (baseHz > 235.0) baseHz *= 0.5
        while (baseHz < 110.0) baseHz *= 2.0
        val fifthHz = baseHz * 1.4983 // ~31 komas (tam 5'li in 53-TET ≈ 2^(31/53))
        val octHz = baseHz * 2.0

        droneJob = scope.launch(Dispatchers.Default) {
            val bufSamples = 1024
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(bufSamples * 2)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            val pcm = ShortArray(bufSamples)
            var p1 = 0.0
            var p2 = 0.0
            var p3 = 0.0
            var lfo = 0.0
            var fadeIn = 0.0

            try {
                track.play()
                while (currentCoroutineContext().isActive) {
                    for (i in 0 until bufSamples) {
                        val breathe = 0.85 + 0.15 * sin(lfo)
                        val wave = (
                            0.55 * sin(p1) +
                                0.18 * sin(p1 * 2.0) +
                                0.07 * sin(p1 * 3.0) +
                                0.22 * sin(p2) +
                                0.10 * sin(p3)
                            ) * breathe * fadeIn * 0.26
                        pcm[i] = (wave.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()

                        p1 += 2.0 * PI * baseHz / sampleRate
                        p2 += 2.0 * PI * fifthHz / sampleRate
                        p3 += 2.0 * PI * octHz / sampleRate
                        lfo += 2.0 * PI * 0.18 / sampleRate
                        if (fadeIn < 1.0) fadeIn = (fadeIn + 0.00025).coerceAtMost(1.0)
                    }
                    track.write(pcm, 0, bufSamples)
                }
            } catch (_: CancellationException) {
            } finally {
                try {
                    track.stop()
                    track.release()
                } catch (_: Exception) {
                }
                onStopped()
            }
        }
    }

    fun stopDrone() {
        droneJob?.cancel()
        droneJob = null
    }

    /**
     * Plays a gentle 53-koma melodic phrase demonstrating the makam's characteristic intervals.
     */
    fun playSampleSeyir(
        scope: CoroutineScope,
        makam: Makam,
        referenceA4Hz: Double,
        ahenkOffsetKoma: Int,
        onComplete: () -> Unit = {}
    ) {
        stopSeyir()
        val scale = if (makam.dizi.isNotEmpty()) makam.dizi else listOf(0, 9, 17, 22, 31, 40, 48, 53)
        // Build authentic contour depending on seyir direction
        val phrase = when (makam.seyir) {
            "inici" -> scale.reversed() + listOf(makam.guclu, scale.getOrElse(2) { 13 }, scale.getOrElse(1) { 8 }, 0)
            "cikici" -> scale.take(4) + listOf(makam.guclu) + scale.drop(4) + scale.reversed().drop(1)
            else -> listOf(0, scale.getOrElse(1) { 8 }, scale.getOrElse(2) { 13 }, makam.guclu) +
                scale.drop(4) + scale.reversed().drop(1)
        }

        seyirJob = scope.launch(Dispatchers.Default) {
            val noteDurationSec = 0.42
            val samplesPerNote = (sampleRate * noteDurationSec).toInt()
            val totalSamples = samplesPerNote * phrase.size
            val pcm = ShortArray(totalSamples)
            val baseKoma = makam.varsayilanKararPerde + ahenkOffsetKoma

            for (nIdx in phrase.indices) {
                val relKoma = phrase[nIdx]
                var hz = KomaSystem.komaToFreq((baseKoma + relKoma).toDouble(), referenceA4Hz)
                if (hz < 175.0) hz *= 2.0
                if (hz > 680.0) hz *= 0.5
                val isFinal = nIdx == phrase.lastIndex
                val envDecay = if (isFinal) 3.0 else 5.2

                for (s in 0 until samplesPerNote) {
                    val t = s.toDouble() / sampleRate
                    val attack = (t / 0.025).coerceAtMost(1.0)
                    val decay = exp(-envDecay * t / noteDurationSec)
                    val vib = 1.0 + 0.0025 * sin(2.0 * PI * 5.2 * t)
                    val phase = 2.0 * PI * hz * vib * t
                    val tone = (0.65 * sin(phase) + 0.22 * sin(2.0 * phase) + 0.08 * sin(3.0 * phase)) *
                        attack * decay * 0.42
                    pcm[nIdx * samplesPerNote + s] = (tone.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
                }
            }

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            try {
                track.write(pcm, 0, pcm.size)
                track.play()
                val playMs = (phrase.size * noteDurationSec * 1000L).toLong() + 120L
                kotlinx.coroutines.delay(playMs)
            } catch (_: CancellationException) {
            } finally {
                try {
                    track.stop()
                    track.release()
                } catch (_: Exception) {
                }
                onComplete()
            }
        }
    }

    fun stopSeyir() {
        seyirJob?.cancel()
        seyirJob = null
    }

    fun releaseAll() {
        stopDrone()
        stopSeyir()
    }
}
