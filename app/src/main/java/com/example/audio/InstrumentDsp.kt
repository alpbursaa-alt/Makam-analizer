package com.example.audio

import com.example.data.InstrumentType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Pure Kotlin 44.1 kHz physical & spectral DSP voice engines for all 6 Turkish music instruments:
 * - Arabesk Keman (bowed harmonics + body formants + portamento/glissando + delayed vibrato)
 * - Akustik Piyano (3-string unison chorus + inharmonicity + hammer transient + pitch-scaled decay)
 * - Ud (Karplus-Strong plucked string + warm wooden body filter)
 * - Ney (bandpass breath turbulence + warm reed tube harmonics + smooth legato/vibrato)
 * - Kanun (dual detuned Karplus-Strong strings with bright mandal shimmer)
 * - Tanbur (deep long-neck Karplus-Strong string + noble sustain + gourd resonance)
 */
interface InstrumentVoice {
    val isFinished: Boolean
    fun nextSample(): Float
    fun releaseNote()
    fun retune(newFreqHz: Double, glissandoMs: Int)
}

object InstrumentVoiceFactory {
    const val SAMPLE_RATE = 44100

    fun create(
        type: InstrumentType,
        freqHz: Double,
        velocity: Float,
        vibratoDepth: Float,
        glissandoMs: Int,
        initialFromFreqHz: Double = freqHz
    ): InstrumentVoice {
        return when (type) {
            InstrumentType.ARABESK_KEMAN -> ArabeskKemanVoice(
                sampleRate = SAMPLE_RATE,
                targetFreq = freqHz,
                startFreq = initialFromFreqHz,
                velocity = velocity,
                vibratoDepth = vibratoDepth,
                glissandoMs = glissandoMs
            )
            InstrumentType.PIYANO -> AcousticPianoVoice(
                sampleRate = SAMPLE_RATE,
                freqHz = freqHz,
                velocity = velocity
            )
            InstrumentType.UD -> KarplusStrongVoice(
                sampleRate = SAMPLE_RATE,
                freqHz = freqHz,
                velocity = velocity,
                feedback = 0.9918f,
                dampAlpha = 0.36f,
                dualStringDetuneCents = 0.0,
                bodyFreqHz = 215.0,
                bodyQ = 1.6,
                bodyMix = 0.42f,
                pickBright = 0.48f
            )
            InstrumentType.NEY -> NeyVoice(
                sampleRate = SAMPLE_RATE,
                targetFreq = freqHz,
                startFreq = initialFromFreqHz,
                velocity = velocity,
                vibratoDepth = vibratoDepth,
                glissandoMs = glissandoMs
            )
            InstrumentType.KANUN -> KarplusStrongVoice(
                sampleRate = SAMPLE_RATE,
                freqHz = freqHz,
                velocity = velocity,
                feedback = 0.9942f,
                dampAlpha = 0.14f,
                dualStringDetuneCents = 2.1,
                bodyFreqHz = 560.0,
                bodyQ = 1.4,
                bodyMix = 0.25f,
                pickBright = 0.92f
            )
            InstrumentType.TANBUR -> KarplusStrongVoice(
                sampleRate = SAMPLE_RATE,
                freqHz = freqHz,
                velocity = velocity,
                feedback = 0.9964f,
                dampAlpha = 0.42f,
                dualStringDetuneCents = 0.45,
                bodyFreqHz = 175.0,
                bodyQ = 2.1,
                bodyMix = 0.50f,
                pickBright = 0.62f
            )
        }
    }

    /** Soft-knee limiter preventing harsh digital clipping on chords/reverb peaks. */
    fun softLimit(sample: Float): Float = tanh(sample.toDouble() * 1.15).toFloat() * 0.92f
}

/**
 * Simple resonant biquad bandpass/peaking filter for instrument body formants & breath noise.
 */
private class BiquadFilter(sampleRate: Int) {
    private val sr = sampleRate.toDouble()
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    fun setBandPass(freqHz: Double, q: Double) {
        val w0 = 2.0 * PI * freqHz.coerceIn(40.0, sr * 0.42) / sr
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.4))
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        b0 = alpha / a0
        b1 = 0.0
        b2 = -alpha / a0
        a1 = (-2.0 * cosW0) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun setLowPass(freqHz: Double, q: Double = 0.707) {
        val w0 = 2.0 * PI * freqHz.coerceIn(60.0, sr * 0.44) / sr
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.4))
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        b0 = ((1.0 - cosW0) / 2.0) / a0
        b1 = (1.0 - cosW0) / a0
        b2 = ((1.0 - cosW0) / 2.0) / a0
        a1 = (-2.0 * cosW0) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun process(x: Float): Float {
        val xd = x.toDouble()
        val y = b0 * xd + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1
        x1 = xd
        y2 = y1
        y1 = y
        return y.toFloat()
    }
}

/**
 * Arabesk Keman: Bowed harmonic richness + chest & bridge formant resonances
 * + rosin bow noise + true komalı glissando (portamento) + delayed expressive vibrato.
 */
private class ArabeskKemanVoice(
    private val sampleRate: Int,
    targetFreq: Double,
    startFreq: Double,
    private val velocity: Float,
    private val vibratoDepth: Float,
    glissandoMs: Int
) : InstrumentVoice {
    private var currentFreq = startFreq
    private var destFreq = targetFreq
    private var glissAlpha = computeGlissAlpha(glissandoMs)
    private var phase = 0.0
    private var vibPhase = 0.0
    private var ageSamples = 0L
    private var releasing = false
    private var env = 0f
    private val rng = Random(42)

    private val bodyChest = BiquadFilter(sampleRate).apply { setBandPass(310.0, 1.8) }
    private val bodyBridge = BiquadFilter(sampleRate).apply { setBandPass(2380.0, 2.8) }
    private val bowAir = BiquadFilter(sampleRate).apply { setBandPass(3100.0, 1.6) }

    override val isFinished: Boolean get() = releasing && env < 0.0005f

    private fun computeGlissAlpha(ms: Int): Double {
        if (ms <= 2) return 1.0
        val tauSamples = (ms / 1000.0) * sampleRate * 0.42
        return (1.0 - exp(-1.0 / tauSamples)).coerceIn(0.0001, 1.0)
    }

    override fun retune(newFreqHz: Double, glissandoMs: Int) {
        destFreq = newFreqHz
        glissAlpha = computeGlissAlpha(glissandoMs)
        releasing = false
    }

    override fun releaseNote() {
        releasing = true
    }

    override fun nextSample(): Float {
        ageSamples++
        val tSec = ageSamples.toDouble() / sampleRate

        // Smooth portamento glide toward destination frequency
        currentFreq += glissAlpha * (destFreq - currentFreq)

        // Delayed arabesk vibrato (ramps up expressively after ~160ms)
        val vibRamp = ((tSec - 0.09) / 0.24).coerceIn(0.0, 1.0)
        val vibRate = 5.55 + 0.35 * sin(2.0 * PI * 0.7 * tSec)
        val vibFactor = 1.0 + (vibratoDepth.toDouble() * 0.0115 * vibRamp * sin(vibPhase))
        vibPhase += 2.0 * PI * vibRate / sampleRate

        val instFreq = currentFreq * vibFactor
        phase += instFreq / sampleRate
        if (phase >= 1.0) phase -= 1.0

        // Warm bowed harmonic spectrum (1..7 harmonics, anti-aliased against Nyquist)
        val maxHarm = (sampleRate * 0.42 / instFreq).toInt().coerceIn(1, 9)
        var raw = 0.0
        for (h in 1..maxHarm) {
            val w = when (h) {
                1 -> 1.0
                2 -> 0.56
                3 -> 0.38
                4 -> 0.24
                5 -> 0.16
                6 -> 0.10
                else -> 0.06
            }
            raw += w * sin(2.0 * PI * h * phase)
        }
        val bowed = (raw * 0.38).toFloat()

        // Rosin bow friction texture
        val rosin = bowAir.process((rng.nextFloat() * 2f - 1f) * 0.045f)

        // Violin body formant shaping
        val chest = bodyChest.process(bowed)
        val bridge = bodyBridge.process(bowed)
        val shaped = bowed * 0.52f + chest * 0.95f + bridge * 0.48f + rosin

        // Smooth bowing envelope
        if (!releasing) {
            val attack = 0.0014f + velocity * 0.0008f
            env += attack * (velocity - env)
        } else {
            env *= 0.9992f
        }

        return shaped * env * 0.85f
    }
}

/**
 * Akustik Piyano (53-koma tuned):
 * - Felt hammer strike transient
 * - 3 unison strings with subtle detuning chorus
 * - Real piano string inharmonicity (f_n = n*f0*sqrt(1 + B*n^2))
 * - Pitch-dependent exponential decay
 */
private class AcousticPianoVoice(
    private val sampleRate: Int,
    private val freqHz: Double,
    private val velocity: Float
) : InstrumentVoice {
    private val detuneRatios = doubleArrayOf(
        2.0.pow(-0.85 / 1200.0),
        1.0,
        2.0.pow(0.85 / 1200.0)
    )
    private val inharmonicityB = 0.00018 * (freqHz / 261.63).coerceIn(0.4, 3.0)
    private val phases = DoubleArray(8 * 3)
    private var ageSamples = 0L
    private var releasing = false
    private var releaseGain = 1f
    private val hammerFilter = BiquadFilter(sampleRate).apply { setBandPass(1600.0 + freqHz * 1.4, 1.3) }
    private val bodyLP = BiquadFilter(sampleRate).apply { setLowPass(1400.0 + velocity * 2600.0, 0.8) }
    private val rng = Random((freqHz * 100).toInt())

    // Higher notes decay faster just like a real acoustic grand piano
    private val baseDecayPerSec = (1.65 + (freqHz / 440.0) * 1.45).coerceIn(1.2, 5.5)

    override val isFinished: Boolean
        get() = (ageSamples.toDouble() / sampleRate) > (4.8 / baseDecayPerSec) + 0.5 || releaseGain < 0.001f

    override fun retune(newFreqHz: Double, glissandoMs: Int) {
        // Acoustic piano keeps fixed tuned key pitch
    }

    override fun releaseNote() {
        releasing = true
    }

    override fun nextSample(): Float {
        ageSamples++
        val t = ageSamples.toDouble() / sampleRate
        val attack = (t / 0.0045).coerceAtMost(1.0)

        var sum = 0.0
        val maxHarm = (sampleRate * 0.40 / freqHz).toInt().coerceIn(2, 8)
        for (h in 1..maxHarm) {
            val hDecay = exp(-t * baseDecayPerSec * (0.72 + 0.34 * h))
            val amp = (1.0 / h.toDouble().pow(1.12)) * hDecay
            val stretch = sqrt(1.0 + inharmonicityB * h * h)
            for (s in 0..2) {
                val pIdx = (h - 1) * 3 + s
                val f = freqHz * detuneRatios[s] * h * stretch
                phases[pIdx] += 2.0 * PI * f / sampleRate
                if (phases[pIdx] > 2.0 * PI) phases[pIdx] -= 2.0 * PI
                sum += amp * sin(phases[pIdx]) * 0.33
            }
        }

        // Short felt-hammer thump during first ~18 ms
        val hammer = if (t < 0.022) {
            val hEnv = exp(-t / 0.0045).toFloat()
            hammerFilter.process((rng.nextFloat() * 2f - 1f) * hEnv * 0.38f * velocity)
        } else 0f

        if (releasing) {
            releaseGain *= 0.9985f
        }
        val filtered = bodyLP.process((sum * 0.56).toFloat() + hammer)
        return filtered * attack.toFloat() * velocity * releaseGain
    }
}

/**
 * Ney: Breath turbulence bandpass noise + warm reed-tube harmonics + smooth portamento/vibrato.
 */
private class NeyVoice(
    private val sampleRate: Int,
    targetFreq: Double,
    startFreq: Double,
    private val velocity: Float,
    private val vibratoDepth: Float,
    glissandoMs: Int
) : InstrumentVoice {
    private var currentFreq = startFreq
    private var destFreq = targetFreq
    private var glissAlpha = computeGlissAlpha(glissandoMs)
    private var phase = 0.0
    private var vibPhase = 0.0
    private var ageSamples = 0L
    private var releasing = false
    private var env = 0f
    private val rng = Random(99)

    private val breathFilter = BiquadFilter(sampleRate).apply { setBandPass(targetFreq * 1.9, 2.2) }
    private val warmthFilter = BiquadFilter(sampleRate).apply { setLowPass(targetFreq * 4.2, 0.9) }

    override val isFinished: Boolean get() = releasing && env < 0.0005f

    private fun computeGlissAlpha(ms: Int): Double {
        if (ms <= 2) return 1.0
        val tauSamples = (ms / 1000.0) * sampleRate * 0.45
        return (1.0 - exp(-1.0 / tauSamples)).coerceIn(0.0001, 1.0)
    }

    override fun retune(newFreqHz: Double, glissandoMs: Int) {
        destFreq = newFreqHz
        glissAlpha = computeGlissAlpha(glissandoMs)
        breathFilter.setBandPass(newFreqHz * 1.9, 2.2)
        releasing = false
    }

    override fun releaseNote() {
        releasing = true
    }

    override fun nextSample(): Float {
        ageSamples++
        val tSec = ageSamples.toDouble() / sampleRate
        currentFreq += glissAlpha * (destFreq - currentFreq)

        val vibRamp = ((tSec - 0.14) / 0.30).coerceIn(0.0, 1.0)
        val vib = 1.0 + (vibratoDepth.toDouble() * 0.0072 * vibRamp * sin(vibPhase))
        vibPhase += 2.0 * PI * 4.8 / sampleRate

        val f = currentFreq * vib
        phase += 2.0 * PI * f / sampleRate
        if (phase > 2.0 * PI) phase -= 2.0 * PI

        // Reed-tube harmonic profile: dominant warm fundamental, soft 2nd & 3rd
        val tone = (
            0.78 * sin(phase) +
                0.24 * sin(2.0 * phase) +
                0.09 * sin(3.0 * phase) +
                0.03 * sin(4.0 * phase)
            ).toFloat()

        // Signature ney breathy air & soft chiff attack
        val attackChiff = exp(-tSec / 0.075).toFloat() * 0.42f
        val breathNoise = breathFilter.process((rng.nextFloat() * 2f - 1f) * (0.14f + attackChiff))

        if (!releasing) {
            env += 0.00095f * (velocity - env)
        } else {
            env *= 0.9991f
        }
        return warmthFilter.process(tone * 0.64f + breathNoise) * env
    }
}

/**
 * Parameterized Karplus-Strong physical string synthesis shared by:
 * - Ud (warm single string + wooden oud body)
 * - Kanun (bright dual detuned mandal strings)
 * - Tanbur (deep long-neck string + long noble sustain + optional glissando)
 */
private class KarplusStrongVoice(
    private val sampleRate: Int,
    freqHz: Double,
    private val velocity: Float,
    private val feedback: Float,
    private val dampAlpha: Float,
    dualStringDetuneCents: Double,
    bodyFreqHz: Double,
    bodyQ: Double,
    private val bodyMix: Float,
    pickBright: Float
) : InstrumentVoice {
    private val stringA = KsDelayLine(sampleRate, freqHz, feedback, dampAlpha, pickBright, seed = 11)
    private val stringB = if (dualStringDetuneCents > 0.0) {
        val ratio = 2.0.pow(dualStringDetuneCents / 1200.0)
        KsDelayLine(sampleRate, freqHz * ratio, feedback * 0.9996f, dampAlpha, pickBright, seed = 29)
    } else null

    private val bodyResonance = BiquadFilter(sampleRate).apply { setBandPass(bodyFreqHz, bodyQ) }
    private var ageSamples = 0L
    private var releasing = false
    private var releaseGain = 1f

    override val isFinished: Boolean
        get() = (ageSamples.toDouble() / sampleRate) > 4.6 || releaseGain < 0.001f

    override fun retune(newFreqHz: Double, glissandoMs: Int) {
        stringA.setFreq(newFreqHz)
        stringB?.setFreq(newFreqHz * 1.0003)
        releasing = false
        releaseGain = 1f
    }

    override fun releaseNote() {
        releasing = true
    }

    override fun nextSample(): Float {
        ageSamples++
        val s = if (stringB != null) {
            (stringA.nextSample() + stringB.nextSample()) * 0.56f
        } else {
            stringA.nextSample() * 0.92f
        }
        val body = bodyResonance.process(s)
        val out = s * (1f - bodyMix * 0.45f) + body * bodyMix
        if (releasing) {
            releaseGain *= 0.9990f
        }
        return out * velocity * releaseGain
    }

    private class KsDelayLine(
        private val sampleRate: Int,
        freqHz: Double,
        private val feedback: Float,
        private val dampAlpha: Float,
        pickBright: Float,
        seed: Int
    ) {
        private val maxLen = (sampleRate / 55.0).toInt() + 4
        private val buf = FloatArray(maxLen)
        private var writeIdx = 0
        private var delayLen = (sampleRate / freqHz.coerceIn(60.0, 2000.0)).toFloat().coerceIn(4f, (maxLen - 2).toFloat())
        private var lpPrev = 0f

        init {
            val rng = Random(seed + (freqHz * 10).toInt())
            val initLen = delayLen.toInt().coerceIn(4, maxLen - 2)
            var smooth = 0f
            for (i in 0 until initLen) {
                val n = rng.nextFloat() * 2f - 1f
                smooth = smooth * (1f - pickBright) + n * pickBright
                buf[i] = smooth
            }
            writeIdx = initLen
        }

        fun setFreq(newFreqHz: Double) {
            delayLen = (sampleRate / newFreqHz.coerceIn(60.0, 2000.0)).toFloat().coerceIn(4f, (maxLen - 2).toFloat())
        }

        fun nextSample(): Float {
            // Fractional delay read via linear interpolation for exact 53-koma pitch accuracy!
            var readPos = writeIdx - delayLen
            if (readPos < 0f) readPos += buf.size
            val idx0 = readPos.toInt() % buf.size
            val idx1 = (idx0 + 1) % buf.size
            val frac = readPos - readPos.toInt()
            val delayed = buf[idx0] + (buf[idx1] - buf[idx0]) * frac

            // One-pole string damping low-pass
            lpPrev = delayed * (1f - dampAlpha) + lpPrev * dampAlpha
            var next = lpPrev * feedback
            if (next > -1e-20f && next < 1e-20f) next = 0f
            buf[writeIdx] = next
            writeIdx++
            if (writeIdx >= buf.size) writeIdx = 0
            return delayed
        }
    }
}
