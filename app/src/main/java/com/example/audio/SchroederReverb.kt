package com.example.audio

/**
 * Classic damped Schroeder concert-hall reverb (4 parallel comb filters + 2 series all-pass filters).
 * Designed for 44.1 kHz mono Float processing with zero heap allocation in the audio loop
 * and soft denormal/stability guards.
 */
class SchroederReverb(sampleRate: Int = 44100) {
    private val scale = sampleRate / 44100.0

    private val comb1 = DampedComb((1557 * scale).toInt().coerceAtLeast(32), feedback = 0.84f, damp = 0.28f)
    private val comb2 = DampedComb((1617 * scale).toInt().coerceAtLeast(32), feedback = 0.82f, damp = 0.30f)
    private val comb3 = DampedComb((1491 * scale).toInt().coerceAtLeast(32), feedback = 0.85f, damp = 0.25f)
    private val comb4 = DampedComb((1422 * scale).toInt().coerceAtLeast(32), feedback = 0.81f, damp = 0.32f)

    private val allpass1 = AllPass((225 * scale).toInt().coerceAtLeast(16), gain = 0.5f)
    private val allpass2 = AllPass((556 * scale).toInt().coerceAtLeast(16), gain = 0.5f)

    fun reset() {
        comb1.reset()
        comb2.reset()
        comb3.reset()
        comb4.reset()
        allpass1.reset()
        allpass2.reset()
    }

    fun process(input: Float, wetAmount: Float): Float {
        val wet = wetAmount.coerceIn(0f, 1f)
        if (wet <= 0.001f) return input
        val dry = 1f - (wet * 0.38f)
        val combSum = (
            comb1.process(input) +
                comb2.process(input) +
                comb3.process(input) +
                comb4.process(input)
            ) * 0.25f
        val diffused = allpass2.process(allpass1.process(combSum))
        val out = input * dry + diffused * (wet * 0.82f)
        return out.coerceIn(-1.5f, 1.5f)
    }

    private class DampedComb(size: Int, private val feedback: Float, private val damp: Float) {
        private val buf = FloatArray(size)
        private var idx = 0
        private var filterStore = 0f

        fun reset() {
            buf.fill(0f)
            idx = 0
            filterStore = 0f
        }

        fun process(input: Float): Float {
            val output = buf[idx]
            filterStore = (output * (1f - damp)) + (filterStore * damp)
            var next = input + filterStore * feedback
            if (next > -1e-20f && next < 1e-20f) next = 0f // avoid denormals
            buf[idx] = next
            idx++
            if (idx >= buf.size) idx = 0
            return output
        }
    }

    private class AllPass(size: Int, private val gain: Float) {
        private val buf = FloatArray(size)
        private var idx = 0

        fun reset() {
            buf.fill(0f)
            idx = 0
        }

        fun process(input: Float): Float {
            val bufOut = buf[idx]
            var next = input + bufOut * gain
            if (next > -1e-20f && next < 1e-20f) next = 0f
            buf[idx] = next
            idx++
            if (idx >= buf.size) idx = 0
            return bufOut - input * gain
        }
    }
}
