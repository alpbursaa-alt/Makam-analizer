package com.example.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.ln
import kotlin.math.sqrt

data class PitchFrame(
    val timestampMs: Long,
    val freqHz: Double,
    val confidence: Double,
    val rmsDb: Double,
    val isVoiced: Boolean
)

/**
 * Local pYIN-inspired YIN pitch tracker running off the UI thread.
 * Uses cumulative mean normalized difference (CMND), multi-threshold dip scoring,
 * parabolic interpolation for sub-sample frequency precision, RMS silence gate,
 * and a 5-frame median filter for octave-error suppression.
 */
class PitchTracker(
    private val sampleRate: Int = TARGET_SAMPLE_RATE
) {
    companion object {
        const val TARGET_SAMPLE_RATE = 22050
        const val FRAME_SIZE = 1024 // ~46.4 ms analysis window
        const val HOP_SIZE = 220    // ~10.0 ms hop interval
        private const val MEDIAN_WINDOW = 5
        private const val SILENCE_RMS_DB = -46.0
        private val PYIN_THRESHOLDS = doubleArrayOf(0.08, 0.12, 0.16, 0.20, 0.25)
    }

    private val diffBuffer = DoubleArray(FRAME_SIZE / 2)
    private val cmndBuffer = DoubleArray(FRAME_SIZE / 2)
    private val recentFreqs = ArrayDeque<Double>(MEDIAN_WINDOW + 1)
    private var lastValidFreq: Double = 0.0

    fun reset() {
        recentFreqs.clear()
        lastValidFreq = 0.0
    }

    /**
     * Analyzes a single mono PCM frame (length >= FRAME_SIZE, normalized -1f..1f).
     */
    fun processFrame(
        pcm: FloatArray,
        offset: Int,
        timestampMs: Long,
        confidenceThreshold: Double = 0.70,
        voiceRange: KomaSystem.VoiceRange = KomaSystem.VoiceRange.ALL
    ): PitchFrame {
        // 1. RMS energy & breath/silence gate
        var sumSq = 0.0
        var zeroCrossings = 0
        var prevSample = pcm[offset]
        for (i in 0 until FRAME_SIZE) {
            val s = pcm[offset + i].toDouble()
            sumSq += s * s
            if ((pcm[offset + i] >= 0f && prevSample < 0f) || (pcm[offset + i] < 0f && prevSample >= 0f)) {
                zeroCrossings++
            }
            prevSample = pcm[offset + i]
        }
        val rms = sqrt(sumSq / FRAME_SIZE)
        val rmsDb = if (rms > 1e-9) 20.0 * log10(rms) else -96.0
        val zcr = zeroCrossings.toDouble() / FRAME_SIZE

        // Reject silent or unvoiced breathy/fricative frames (high ZCR + low energy)
        if (rmsDb < SILENCE_RMS_DB || zcr > 0.38) {
            return PitchFrame(timestampMs, 0.0, 0.0, rmsDb, isVoiced = false)
        }

        val minTau = (sampleRate / voiceRange.maxHz).toInt().coerceAtLeast(16)
        val maxTau = (sampleRate / voiceRange.minHz).toInt().coerceAtMost(FRAME_SIZE / 2 - 2)
        if (minTau >= maxTau) {
            return PitchFrame(timestampMs, 0.0, 0.0, rmsDb, isVoiced = false)
        }

        // 2. Difference function d(tau)
        val windowLen = FRAME_SIZE / 2
        diffBuffer[0] = 0.0
        for (tau in 1..maxTau + 1) {
            var sum = 0.0
            for (j in 0 until windowLen) {
                val delta = pcm[offset + j].toDouble() - pcm[offset + j + tau].toDouble()
                sum += delta * delta
            }
            diffBuffer[tau] = sum
        }

        // 3. Cumulative mean normalized difference d'(tau)
        cmndBuffer[0] = 1.0
        var runningSum = 0.0
        for (tau in 1..maxTau + 1) {
            runningSum += diffBuffer[tau]
            cmndBuffer[tau] = if (runningSum > 1e-12) diffBuffer[tau] * tau / runningSum else 1.0
        }

        // 4. Multi-threshold pYIN candidate collection
        var bestTau = -1
        var bestCmnd = 1.0
        var voteCount = 0

        for (thresh in PYIN_THRESHOLDS) {
            var tau = minTau
            var found = -1
            while (tau < maxTau) {
                if (cmndBuffer[tau] < thresh) {
                    while (tau + 1 < maxTau && cmndBuffer[tau + 1] < cmndBuffer[tau]) {
                        tau++
                    }
                    found = tau
                    break
                }
                tau++
            }
            if (found != -1) {
                voteCount++
                if (cmndBuffer[found] < bestCmnd) {
                    bestCmnd = cmndBuffer[found]
                    bestTau = found
                }
            }
        }

        // Fallback to global minimum if no threshold crossed
        if (bestTau == -1) {
            var minVal = Double.MAX_VALUE
            var minIdx = -1
            for (tau in minTau until maxTau) {
                if (cmndBuffer[tau] < minVal) {
                    minVal = cmndBuffer[tau]
                    minIdx = tau
                }
            }
            bestTau = minIdx
            bestCmnd = minVal
        }

        if (bestTau <= minTau || bestTau >= maxTau) {
            return PitchFrame(timestampMs, 0.0, 0.0, rmsDb, isVoiced = false)
        }

        // 5. Parabolic interpolation for sub-sample precision
        val s0 = cmndBuffer[bestTau - 1]
        val s1 = cmndBuffer[bestTau]
        val s2 = cmndBuffer[bestTau + 1]
        val denom = 2.0 * (2.0 * s1 - s2 - s0)
        val betterTau = if (abs(denom) > 1e-12) {
            bestTau + ((s2 - s0) / denom).coerceIn(-0.5, 0.5)
        } else {
            bestTau.toDouble()
        }

        val rawFreq = sampleRate / betterTau
        val baseConfidence = (1.0 - bestCmnd).coerceIn(0.0, 1.0)
        val pYinBoost = (voteCount.toDouble() / PYIN_THRESHOLDS.size) * 0.14
        val confidence = (baseConfidence * 0.90 + pYinBoost).coerceIn(0.0, 1.0)

        if (confidence < confidenceThreshold || rawFreq < voiceRange.minHz || rawFreq > voiceRange.maxHz) {
            return PitchFrame(timestampMs, rawFreq, confidence, rmsDb, isVoiced = false)
        }

        // 6. Octave jump suppression via median filter + continuity preference
        var correctedFreq = rawFreq
        if (lastValidFreq > 0.0) {
            val ratio = rawFreq / lastValidFreq
            if (ratio in 1.92..2.08 && cmndBuffer[(bestTau * 2).coerceAtMost(maxTau)] < 0.35) {
                correctedFreq = rawFreq * 0.5
            } else if (ratio in 0.48..0.52 && bestTau / 2 >= minTau && cmndBuffer[bestTau / 2] < 0.35) {
                correctedFreq = rawFreq * 2.0
            }
        }

        recentFreqs.addLast(correctedFreq)
        if (recentFreqs.size > MEDIAN_WINDOW) {
            recentFreqs.removeFirst()
        }
        val smoothedFreq = if (recentFreqs.size >= 3) {
            val sorted = recentFreqs.sorted()
            val med = sorted[sorted.size / 2]
            // Snap back if candidate is within ~1 octave jump outlier
            if (abs(ln(correctedFreq / med) / ln(2.0)) > 0.85) med else correctedFreq
        } else {
            correctedFreq
        }
        lastValidFreq = smoothedFreq

        return PitchFrame(
            timestampMs = timestampMs,
            freqHz = smoothedFreq,
            confidence = confidence,
            rmsDb = rmsDb,
            isVoiced = true
        )
    }
}
