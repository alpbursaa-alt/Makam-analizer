package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.data.Makam
import com.example.data.SynthSettings
import com.example.dsp.KomaSystem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.sin

/**
 * Studio-grade 44.1 kHz offline Turkish classical & arabesk audio synthesizer.
 * Zero external samples — pure Kotlin physical/spectral DSP:
 * - Sample Seyir Player: Streams authentic phrases via 6 selectable instruments + concert-hall reverb.
 * - Live Polyphonic Keyboard Engine: Up to 6 concurrent voices with drag-glissando support.
 * - Dem (Drone): Warm tanbur/ney karar + 5th + octave harmonic drone with Schroeder reverb.
 */
class MakamSynthesizer {
    private val sampleRate = InstrumentVoiceFactory.SAMPLE_RATE // 44100 Hz

    private var droneJob: Job? = null
    private var seyirJob: Job? = null
    private var keyboardJob: Job? = null

    private sealed class KeyboardEvent {
        data class NoteOn(
            val keyId: Int,
            val freqHz: Double,
            val velocity: Float,
            val isSlide: Boolean
        ) : KeyboardEvent()

        data class NoteOff(val keyId: Int) : KeyboardEvent()
        data object ReleaseAll : KeyboardEvent()
    }

    private data class TaggedVoice(
        var keyId: Int,
        val voice: InstrumentVoice,
        val supportsGlissando: Boolean,
        var isHeld: Boolean = true
    )

    private val keyboardQueue = ConcurrentLinkedQueue<KeyboardEvent>()

    private fun buildStreamTrack(minSamples: Int): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(minSamples * 2)

        return AudioTrack.Builder()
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
    }

    fun startDrone(
        scope: CoroutineScope,
        kararKoma: Int,
        referenceA4Hz: Double,
        ahenkOffsetKoma: Int,
        reverbAmount: Float = 0.42f,
        onStopped: () -> Unit = {}
    ) {
        stopDrone()
        val fundamentalHz = KomaSystem.komaToFreq((kararKoma + ahenkOffsetKoma).toDouble(), referenceA4Hz)
        var baseHz = fundamentalHz
        while (baseHz > 225.0) baseHz *= 0.5
        while (baseHz < 110.0) baseHz *= 2.0
        val fifthHz = baseHz * 1.498307 // 31/53 komas (Turkish tam 5'li)
        val octHz = baseHz * 2.0

        droneJob = scope.launch(Dispatchers.Default) {
            val bufSamples = 1024
            val track = buildStreamTrack(bufSamples)
            val reverb = SchroederReverb(sampleRate)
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
                        val breathe = 0.86 + 0.14 * sin(lfo)
                        val wave = (
                            0.52 * sin(p1) +
                                0.19 * sin(p1 * 2.0) +
                                0.08 * sin(p1 * 3.0) +
                                0.03 * sin(p1 * 4.0) +
                                0.23 * sin(p2) +
                                0.06 * sin(p2 * 2.0) +
                                0.10 * sin(p3)
                            ) * breathe * fadeIn * 0.24
                        val wet = reverb.process(wave.toFloat(), reverbAmount.coerceIn(0.15f, 0.75f))
                        val limited = InstrumentVoiceFactory.softLimit(wet)
                        pcm[i] = (limited * 32767f).toInt().coerceIn(-32767, 32767).toShort()

                        p1 += 2.0 * PI * baseHz / sampleRate
                        p2 += 2.0 * PI * fifthHz / sampleRate
                        p3 += 2.0 * PI * octHz / sampleRate
                        lfo += 2.0 * PI * 0.17 / sampleRate
                        if (p1 > 2.0 * PI) p1 -= 2.0 * PI
                        if (p2 > 2.0 * PI) p2 -= 2.0 * PI
                        if (p3 > 2.0 * PI) p3 -= 2.0 * PI
                        if (lfo > 2.0 * PI) lfo -= 2.0 * PI
                        if (fadeIn < 1.0) fadeIn = (fadeIn + 0.00012).coerceAtMost(1.0)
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
     * Streams a studio-rendered 53-koma seyir phrase in real time using the selected instrument,
     * tempo, vibrato depth, glissando time, and concert-hall reverb.
     */
    fun playSampleSeyir(
        scope: CoroutineScope,
        makam: Makam,
        synthSettings: SynthSettings,
        referenceA4Hz: Double,
        ahenkOffsetKoma: Int,
        onProgress: (perdeName: String?, relKoma: Int?, progress: Float) -> Unit = { _, _, _ -> },
        onComplete: () -> Unit = {}
    ) {
        stopSeyir()
        val notes = SeyirComposer.compose(makam)
        if (notes.isEmpty()) {
            onComplete()
            return
        }

        val beatSec = 60.0 / synthSettings.tempoBpm.coerceIn(60, 150)
        val noteSampleCounts = notes.map { (it.beats * beatSec * sampleRate).toInt().coerceAtLeast(1000) }
        val phraseSamples = noteSampleCounts.sum()
        val tailSamples = (sampleRate * 0.85).toInt()
        val totalSamples = phraseSamples + tailSamples

        seyirJob = scope.launch(Dispatchers.Default) {
            val chunkSize = 1024
            val track = buildStreamTrack(chunkSize)
            val reverb = SchroederReverb(sampleRate)
            val pcm = ShortArray(chunkSize)
            val ringVoices = mutableListOf<InstrumentVoice>()
            var activeVoice: InstrumentVoice? = null
            var lastFreqHz: Double? = null
            var prevWasNote = false

            var noteIdx = 0
            var sampleInNote = 0
            var globalSample = 0
            var tailReleaseDone = false
            val baseKarar = makam.varsayilanKararPerde + ahenkOffsetKoma

            val supportsGliss = synthSettings.instrument.supportsGlissando

            fun triggerNoteAt(idx: Int) {
                val n = notes[idx]
                if (n.isRest) {
                    activeVoice?.releaseNote()
                    prevWasNote = false
                    onProgress(null, null, (globalSample.toFloat() / totalSamples).coerceIn(0f, 1f))
                    return
                }
                val hz = SeyirComposer.noteToHz(makam, n.relKoma, referenceA4Hz, ahenkOffsetKoma)
                val absPerdeKoma = ((baseKarar + n.relKoma) % KomaSystem.KOMAS_PER_OCTAVE + KomaSystem.KOMAS_PER_OCTAVE) %
                    KomaSystem.KOMAS_PER_OCTAVE
                val perdeName = KomaSystem.getPerdeName(absPerdeKoma)

                if (supportsGliss && prevWasNote && activeVoice != null) {
                    activeVoice?.retune(hz, synthSettings.glissandoMs)
                } else {
                    // Let previous plucked/piano notes ring softly behind the new note
                    activeVoice?.releaseNote()
                    val v = InstrumentVoiceFactory.create(
                        type = synthSettings.instrument,
                        freqHz = hz,
                        velocity = n.velocity,
                        vibratoDepth = synthSettings.vibratoDepth,
                        glissandoMs = synthSettings.glissandoMs,
                        initialFromFreqHz = if (supportsGliss && lastFreqHz != null) lastFreqHz!! else hz
                    )
                    ringVoices.add(v)
                    activeVoice = v
                    if (ringVoices.size > 4) {
                        ringVoices.removeAt(0)
                    }
                }
                lastFreqHz = hz
                prevWasNote = true
                onProgress(perdeName, n.relKoma, (globalSample.toFloat() / totalSamples).coerceIn(0f, 1f))
            }

            try {
                track.play()
                triggerNoteAt(0)

                while (currentCoroutineContext().isActive && globalSample < totalSamples) {
                    var written = 0
                    while (written < chunkSize && globalSample < totalSamples) {
                        if (noteIdx < notes.size) {
                            if (sampleInNote >= noteSampleCounts[noteIdx]) {
                                noteIdx++
                                sampleInNote = 0
                                if (noteIdx < notes.size) {
                                    triggerNoteAt(noteIdx)
                                } else if (!tailReleaseDone) {
                                    ringVoices.forEach { it.releaseNote() }
                                    tailReleaseDone = true
                                    onProgress(null, null, 0.96f)
                                }
                            }
                        }

                        var mix = 0f
                        var i = ringVoices.size - 1
                        while (i >= 0) {
                            val v = ringVoices[i]
                            mix += v.nextSample()
                            if (v.isFinished) {
                                ringVoices.removeAt(i)
                            }
                            i--
                        }

                        val wet = reverb.process(mix * 0.88f, synthSettings.reverbAmount)
                        val limited = InstrumentVoiceFactory.softLimit(wet)
                        pcm[written] = (limited * 32767f).toInt().coerceIn(-32767, 32767).toShort()

                        written++
                        sampleInNote++
                        globalSample++
                    }

                    if (written > 0) {
                        track.write(pcm, 0, written)
                    }
                    if (noteIdx < notes.size) {
                        val curNote = notes[noteIdx]
                        if (!curNote.isRest && globalSample % (chunkSize * 4) < chunkSize) {
                            val absPerdeKoma = ((baseKarar + curNote.relKoma) % KomaSystem.KOMAS_PER_OCTAVE + KomaSystem.KOMAS_PER_OCTAVE) %
                                KomaSystem.KOMAS_PER_OCTAVE
                            onProgress(
                                KomaSystem.getPerdeName(absPerdeKoma),
                                curNote.relKoma,
                                (globalSample.toFloat() / totalSamples).coerceIn(0f, 1f)
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
            } finally {
                try {
                    track.stop()
                    track.release()
                } catch (_: Exception) {
                }
                onProgress(null, null, 0f)
                onComplete()
            }
        }
    }

    fun stopSeyir() {
        seyirJob?.cancel()
        seyirJob = null
    }

    /**
     * Starts the low-latency 6-voice live streaming synthesizer for the interactive 53-koma keyboard.
     */
    fun startKeyboardEngine(
        scope: CoroutineScope,
        synthSettingsProvider: () -> SynthSettings
    ) {
        if (keyboardJob?.isActive == true) return
        keyboardQueue.clear()

        keyboardJob = scope.launch(Dispatchers.Default) {
            val chunkSize = 512
            val track = buildStreamTrack(chunkSize)
            val reverb = SchroederReverb(sampleRate)
            val pcm = ShortArray(chunkSize)
            val activeVoices = mutableListOf<TaggedVoice>()
            var lastFreqHz: Double? = null

            fun drainEvents() {
                val cfg = synthSettingsProvider()
                while (true) {
                    val ev = keyboardQueue.poll() ?: break
                    when (ev) {
                        is KeyboardEvent.NoteOn -> {
                            val supportsGliss = cfg.instrument.supportsGlissando
                            if (ev.isSlide && supportsGliss) {
                                val lead = activeVoices.lastOrNull { it.isHeld && it.supportsGlissando }
                                if (lead != null) {
                                    lead.keyId = ev.keyId
                                    lead.voice.retune(ev.freqHz, cfg.glissandoMs)
                                    lastFreqHz = ev.freqHz
                                    continue
                                }
                            }
                            // Replace voice on same keyId to avoid stacking clicks
                            activeVoices.filter { it.keyId == ev.keyId }.forEach {
                                it.isHeld = false
                                it.voice.releaseNote()
                            }
                            val newVoice = InstrumentVoiceFactory.create(
                                type = cfg.instrument,
                                freqHz = ev.freqHz,
                                velocity = ev.velocity,
                                vibratoDepth = cfg.vibratoDepth,
                                glissandoMs = cfg.glissandoMs,
                                initialFromFreqHz = if (supportsGliss && lastFreqHz != null && ev.isSlide) {
                                    lastFreqHz!!
                                } else {
                                    ev.freqHz
                                }
                            )
                            activeVoices.add(TaggedVoice(ev.keyId, newVoice, supportsGliss, isHeld = true))
                            lastFreqHz = ev.freqHz
                            while (activeVoices.size > 6) {
                                activeVoices.removeAt(0)
                            }
                        }

                        is KeyboardEvent.NoteOff -> {
                            activeVoices.filter { it.keyId == ev.keyId }.forEach {
                                it.isHeld = false
                                it.voice.releaseNote()
                            }
                        }

                        KeyboardEvent.ReleaseAll -> {
                            activeVoices.forEach {
                                it.isHeld = false
                                it.voice.releaseNote()
                            }
                        }
                    }
                }
            }

            try {
                track.play()
                while (currentCoroutineContext().isActive) {
                    drainEvents()
                    val reverbAmt = synthSettingsProvider().reverbAmount
                    for (s in 0 until chunkSize) {
                        var mix = 0f
                        var i = activeVoices.size - 1
                        while (i >= 0) {
                            val tv = activeVoices[i]
                            mix += tv.voice.nextSample()
                            if (tv.voice.isFinished) {
                                activeVoices.removeAt(i)
                            }
                            i--
                        }
                        val wet = reverb.process(mix * 0.72f, reverbAmt)
                        val limited = InstrumentVoiceFactory.softLimit(wet)
                        pcm[s] = (limited * 32767f).toInt().coerceIn(-32767, 32767).toShort()
                    }
                    track.write(pcm, 0, chunkSize)
                }
            } catch (_: CancellationException) {
            } finally {
                try {
                    track.stop()
                    track.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun triggerKeyNote(keyId: Int, freqHz: Double, velocity: Float = 0.88f, isSlide: Boolean = false) {
        keyboardQueue.offer(KeyboardEvent.NoteOn(keyId, freqHz, velocity.coerceIn(0.1f, 1f), isSlide))
    }

    fun releaseKeyNote(keyId: Int) {
        keyboardQueue.offer(KeyboardEvent.NoteOff(keyId))
    }

    fun releaseAllKeyboard() {
        keyboardQueue.offer(KeyboardEvent.ReleaseAll)
    }

    fun stopKeyboardEngine() {
        keyboardJob?.cancel()
        keyboardJob = null
        keyboardQueue.clear()
    }

    fun releaseAll() {
        stopDrone()
        stopSeyir()
        stopKeyboardEngine()
    }
}
