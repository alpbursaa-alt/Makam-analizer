package com.example.dsp

import com.example.data.AnalysisProfile
import com.example.data.PitchEngineMode
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.ln
import kotlin.math.sqrt

data class PitchFrame(
    val timestampMs: Long,
    val freqHz: Double,
    val confidence: Double,
    val rmsDb: Double,
    val isVoiced: Boolean,
    val isNoisy: Boolean = false
)

/**
 * Local pYIN / Harmonic-pYIN pitch tracker running completely off the UI thread.
 * Supports:
 * - Fast pYIN mode for vocals
 * - Harmonic-verified mode for plucked/bowed Turkish instruments (oud, kanun, tanbur, ney)
 * - Optional vibrato / ornamentation EMA low-pass smoother in log-frequency space
 * - Noise floor / clipping detection
 * - 5-frame median filter for octave-error suppression
 */
class PitchTracker(
    private val sampleRate: Int = TARGET_SAMPLE_RATE
) {
    companion object {
        const val TARGET_SAMPLE_RATE = 22050
        const val FRAME_SIZE = 1024 // ~46.4 ms analysis window
        const val HOP_SIZE = 220    // ~10.0 ms hop interval
        private const val MEDIAN_WINDOW = 5
        private const val OPEN_RMS_DB = -42.0
        private const val CLOSE_RMS_DB = -47.0
        private const val ONSET_DEBOUNCE_FRAMES = 3
        private const val RELEASE_HANGOVER_FRAMES = 2
        private const val NOISY_ZCR_THRESHOLD = 0.28
        private val PYIN_THRESHOLDS = doubleArrayOf(0.08, 0.12, 0.16, 0.20, 0.25)
    }

    private val diffBuffer = DoubleArray(FRAME_SIZE / 2)
    private val cmndBuffer = DoubleArray(FRAME_SIZE / 2)
    private val recentFreqs = ArrayDeque<Double>(12)
    private var lastValidFreq: Double = 0.0
    private var smoothedLogFreq: Double = Double.NaN
    private var stage2LogFreq: Double = Double.NaN
    private var smoothedRmsDb: Double = -96.0
    private var smoothedConfidence: Double = 0.0
    private var gateOpen: Boolean = false
    private var onsetRawFrames: Int = 0
    private var hangoverFrames: Int = 0
    private var lastVoicedTimestampMs: Long = -1L

    fun reset() {
        recentFreqs.clear()
        lastValidFreq = 0.0
        smoothedLogFreq = Double.NaN
        stage2LogFreq = Double.NaN
        smoothedRmsDb = -96.0
        smoothedConfidence = 0.0
        gateOpen = false
        onsetRawFrames = 0
        hangoverFrames = 0
        lastVoicedTimestampMs = -1L
    }

    fun processFrame(
        pcm: FloatArray,
        offset: Int,
        timestampMs: Long,
        confidenceThreshold: Double = 0.70,
        voiceRange: KomaSystem.VoiceRange = KomaSystem.VoiceRange.ALL,
        engineMode: PitchEngineMode = PitchEngineMode.PYIN_FAST,
        vibratoSmoothing: Boolean = true,
        profile: AnalysisProfile = AnalysisProfile.DENGELI
    ): PitchFrame {
        // 1. RMS energy, clipping & breath/noise gate
        var sumSq = 0.0
        var zeroCrossings = 0
        var peakAbs = 0f
        var prevSample = pcm[offset]
        for (i in 0 until FRAME_SIZE) {
            val s = pcm[offset + i]
            val a = abs(s)
            if (a > peakAbs) peakAbs = a
            sumSq += s.toDouble() * s.toDouble()
            if ((s >= 0f && prevSample < 0f) || (s < 0f && prevSample >= 0f)) {
                zeroCrossings++
            }
            prevSample = s
        }
        val rms = sqrt(sumSq / FRAME_SIZE)
        val rawRmsDb = if (rms > 1e-9) 20.0 * log10(rms) else -96.0
        // Smooth RMS envelope (fast attack, gentle release) so ezan swells don't chatter
        smoothedRmsDb = if (smoothedRmsDb <= -95.0 || !vibratoSmoothing) {
            rawRmsDb
        } else {
            val envAlpha = if (rawRmsDb > smoothedRmsDb) 0.42 else 0.14
            smoothedRmsDb + envAlpha * (rawRmsDb - smoothedRmsDb)
        }
        val rmsDb = smoothedRmsDb
        val zcr = zeroCrossings.toDouble() / FRAME_SIZE
        val isNoisy = (zcr > NOISY_ZCR_THRESHOLD && rmsDb > -38.0) || peakAbs > 0.985f

        val effectiveGateDb = if (gateOpen) CLOSE_RMS_DB else OPEN_RMS_DB
        if (rmsDb < effectiveGateDb || zcr > 0.36) {
            return handleUnvoiced(timestampMs, rmsDb, isNoisy, vibratoSmoothing)
        }

        val minTau = (sampleRate / voiceRange.maxHz).toInt().coerceAtLeast(16)
        val maxTau = (sampleRate / voiceRange.minHz).toInt().coerceAtMost(FRAME_SIZE / 2 - 2)
        if (minTau >= maxTau) {
            return PitchFrame(timestampMs, 0.0, 0.0, rmsDb, isVoiced = false, isNoisy = isNoisy)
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

        // 4. Multi-threshold pYIN dip selection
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

        // Harmonic/Subharmonic verification for plucked/bowed Turkish instruments:
        // Only jump to 2*tau or 3*tau when the subharmonic dip is *substantially* deeper
        // than bestTau (indicating bestTau locked onto a weaker 2nd/3rd harmonic rather than
        // the true fundamental). Clean periodic waves have cmnd[2*T] ≈ cmnd[T], which must
        // NOT be shifted down an octave.
        if (engineMode == PitchEngineMode.HARMONIC_INSTRUMENT && bestTau in (minTau + 1) until maxTau) {
            val doubleTau = bestTau * 2
            val tripleTau = bestTau * 3
            if (doubleTau < maxTau - 1 &&
                cmndBuffer[doubleTau] < 0.14 &&
                cmndBuffer[doubleTau] < bestCmnd * 0.72
            ) {
                bestTau = doubleTau
                bestCmnd = cmndBuffer[doubleTau]
            } else if (tripleTau < maxTau - 1 &&
                cmndBuffer[tripleTau] < 0.12 &&
                cmndBuffer[tripleTau] < bestCmnd * 0.65
            ) {
                bestTau = tripleTau
                bestCmnd = cmndBuffer[tripleTau]
            }
        }

        if (bestTau <= minTau || bestTau >= maxTau) {
            return PitchFrame(timestampMs, 0.0, 0.0, rmsDb, isVoiced = false, isNoisy = isNoisy)
        }

        // 5. Parabolic interpolation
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
        val rawConfidence = (baseConfidence * 0.90 + pYinBoost).coerceIn(0.0, 1.0)
        smoothedConfidence = if (smoothedConfidence <= 0.01 || !vibratoSmoothing) {
            rawConfidence
        } else {
            smoothedConfidence + 0.28 * (rawConfidence - smoothedConfidence)
        }

        val effectiveConf = if (gateOpen && vibratoSmoothing) {
            (confidenceThreshold - 0.06).coerceAtLeast(0.45)
        } else {
            confidenceThreshold
        }
        if (rawConfidence < effectiveConf || rawFreq < voiceRange.minHz || rawFreq > voiceRange.maxHz) {
            return handleUnvoiced(timestampMs, rmsDb, isNoisy, vibratoSmoothing)
        }

        // Vocal onset debounce: ignore 1-2 frame clicks/consonants in smooth live mode
        if (vibratoSmoothing && !gateOpen) {
            onsetRawFrames++
            if (onsetRawFrames < ONSET_DEBOUNCE_FRAMES) {
                return PitchFrame(timestampMs, rawFreq, smoothedConfidence * 0.5, rmsDb, isVoiced = false, isNoisy = isNoisy)
            }
        }
        gateOpen = true
        hangoverFrames = 0
        onsetRawFrames = ONSET_DEBOUNCE_FRAMES

        // 6. Reset stale continuity memory only after a real breath/silence pause
        val silenceResetMs = maxOf(profile.silenceResetMs, 850L)
        if (lastVoicedTimestampMs >= 0L && (timestampMs - lastVoicedTimestampMs) > silenceResetMs) {
            recentFreqs.clear()
            lastValidFreq = 0.0
            smoothedLogFreq = Double.NaN
            stage2LogFreq = Double.NaN
        }
        val dtSec = if (lastVoicedTimestampMs >= 0L) {
            ((timestampMs - lastVoicedTimestampMs).coerceIn(5L, 250L)) / 1000.0
        } else {
            0.01
        }

        // Continuity octave / 12th-harmonic jump suppression against last stable pitch
        var correctedFreq = rawFreq
        if (lastValidFreq > 0.0) {
            val ratio = rawFreq / lastValidFreq
            if (ratio in 1.85..2.15 && (bestTau * 2) < maxTau && cmndBuffer[bestTau * 2] < 0.45) {
                correctedFreq = rawFreq * 0.5
            } else if (ratio in 0.46..0.54 && (bestTau / 2) >= minTau && cmndBuffer[bestTau / 2] < 0.45) {
                correctedFreq = rawFreq * 2.0
            } else if (ratio in 2.85..3.15 && (bestTau * 3) < maxTau && cmndBuffer[bestTau * 3] < 0.42) {
                correctedFreq = rawFreq / 3.0
            } else if (ratio in 0.31..0.36 && (bestTau / 3) >= minTau && cmndBuffer[bestTau / 3] < 0.42) {
                correctedFreq = rawFreq * 3.0
            }
        }

        // Rolling median filter strictly rejects 1-3 frame vocal cracks and pitch glitches
        recentFreqs.addLast(correctedFreq)
        val targetMedianWin = profile.medianWindow.coerceIn(MEDIAN_WINDOW, 11)
        while (recentFreqs.size > targetMedianWin) {
            recentFreqs.removeFirst()
        }
        val medianFreq = if (recentFreqs.size >= 3) {
            val sorted = recentFreqs.sorted()
            sorted[sorted.size / 2]
        } else {
            correctedFreq
        }

        // 7. Two-stage cascaded log-frequency smoother + human vocal slew-rate limiter
        val finalFreq = if (vibratoSmoothing) {
            val logF = ln(medianFreq)
            if (smoothedLogFreq.isNaN() || stage2LogFreq.isNaN()) {
                smoothedLogFreq = logF
                stage2LogFreq = logF
            } else {
                val maxKomasPerSec = when (profile) {
                    AnalysisProfile.HIZLI -> 68.0
                    AnalysisProfile.DENGELI -> 44.0
                    AnalysisProfile.OTURAKLI -> 30.0
                }
                val maxLogStep = (maxKomasPerSec * dtSec) * (ln(2.0) / KomaSystem.KOMAS_PER_OCTAVE.toDouble())
                val clampedTarget = smoothedLogFreq + (logF - smoothedLogFreq).coerceIn(-maxLogStep * 1.4, maxLogStep * 1.4)

                val baseAlpha = (if (engineMode == PitchEngineMode.HARMONIC_INSTRUMENT) {
                    profile.pitchAlphaSteady * 0.85
                } else {
                    profile.pitchAlphaSteady
                }).coerceIn(0.08, 0.38)

                // Stage 1 suppresses fast jitter; Stage 2 delivers silky critically-damped motion
                smoothedLogFreq += baseAlpha * (clampedTarget - smoothedLogFreq)
                val delta2 = (smoothedLogFreq - stage2LogFreq).coerceIn(-maxLogStep, maxLogStep)
                val stage2Alpha = (baseAlpha * 0.88).coerceIn(0.08, 0.34)
                stage2LogFreq += stage2Alpha * delta2
            }
            exp(stage2LogFreq)
        } else {
            val logF = ln(medianFreq)
            smoothedLogFreq = logF
            stage2LogFreq = logF
            medianFreq
        }

        lastValidFreq = finalFreq
        lastVoicedTimestampMs = timestampMs

        return PitchFrame(
            timestampMs = timestampMs,
            freqHz = finalFreq,
            confidence = smoothedConfidence,
            rmsDb = rmsDb,
            isVoiced = true,
            isNoisy = isNoisy
        )
    }

    private fun handleUnvoiced(
        timestampMs: Long,
        rmsDb: Double,
        isNoisy: Boolean,
        smoothHangover: Boolean
    ): PitchFrame {
        onsetRawFrames = 0
        smoothedConfidence *= 0.80
        // Keep a tiny legato hangover so breathy micro-dips don't slice held ezan phrases
        if (smoothHangover && gateOpen && lastValidFreq > 0.0 && hangoverFrames < RELEASE_HANGOVER_FRAMES) {
            hangoverFrames++
            return PitchFrame(
                timestampMs = timestampMs,
                freqHz = lastValidFreq,
                confidence = smoothedConfidence,
                rmsDb = rmsDb,
                isVoiced = true,
                isNoisy = isNoisy
            )
        }
        gateOpen = false
        hangoverFrames = 0
        return PitchFrame(timestampMs, 0.0, 0.0, rmsDb, isVoiced = false, isNoisy = isNoisy)
    }
}
