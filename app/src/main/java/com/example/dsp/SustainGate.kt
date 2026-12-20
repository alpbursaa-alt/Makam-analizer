package com.example.dsp

import com.example.data.SustainFilterMode
import kotlin.math.abs

/**
 * Streaming sustain-focused gate ("Asma Kalış Kapısı") used by Live Listen and the
 * isolated dynamic engine inside Batch Analysis.
 *
 * Filters humming/ezan artifacts in three stages:
 * 1. Rejects low-confidence/noisy frames below (userThreshold + mode.confidenceFloorBoost).
 * 2. Merges vibrato & micro-intonation drift within ±mode.mergeKomaTolerance into one
 *    stable running centroid (tolerating 1-2 frame overshoot blips).
 * 3. Holds back short nağme/passing pitches (< mode.minHoldMs) so classification focuses
 *    on sustained resting anchor tones ("asma kalış").
 */
class SustainGate {

    data class GateOutput(
        val acceptedForHistogram: Boolean,
        val stabilizedKoma: Double,
        val weightScale: Double,
        val isLocked: Boolean,
        val holdProgress: Float,
        val dwellMs: Long
    )

    private var anchorKoma: Double = Double.NaN
    private var weightedKomaSum: Double = 0.0
    private var weightSum: Double = 0.0
    private var dwellMs: Long = 0L
    private var lastTsMs: Long = -1L
    private var overshootFrames: Int = 0
    private var flushedLockBoost: Boolean = false

    fun reset() {
        anchorKoma = Double.NaN
        weightedKomaSum = 0.0
        weightSum = 0.0
        dwellMs = 0L
        lastTsMs = -1L
        overshootFrames = 0
        flushedLockBoost = false
    }

    /**
     * Evaluates a single voiced pitch frame and returns whether/how it should feed the classifier.
     */
    fun process(
        timestampMs: Long,
        continuousKoma: Double,
        confidence: Double,
        baseConfidenceThreshold: Double,
        mode: SustainFilterMode
    ): GateOutput {
        val effectiveConfThreshold = (baseConfidenceThreshold + mode.confidenceFloorBoost).coerceAtMost(0.92)
        if (confidence < effectiveConfThreshold) {
            return GateOutput(
                acceptedForHistogram = false,
                stabilizedKoma = if (anchorKoma.isNaN()) continuousKoma else anchorKoma,
                weightScale = 0.0,
                isLocked = false,
                holdProgress = currentHoldProgress(mode),
                dwellMs = dwellMs
            )
        }

        val gapMs = if (lastTsMs >= 0L) (timestampMs - lastTsMs).coerceAtLeast(0L) else 10L
        val stepMs = if (lastTsMs >= 0L && gapMs in 1L..240L) gapMs else 10L
        val resetAfterGap = lastTsMs >= 0L && gapMs >= 280L
        lastTsMs = timestampMs

        if (anchorKoma.isNaN() || resetAfterGap) {
            startNewAnchor(continuousKoma, confidence, stepMs)
        } else {
            val diff = abs(continuousKoma - anchorKoma)
            if (diff <= mode.mergeKomaTolerance) {
                // Inside vibrato/intonation envelope: pull into running weighted centroid
                overshootFrames = 0
                val w = confidence.coerceIn(0.5, 1.0)
                weightedKomaSum += continuousKoma * w
                weightSum += w
                anchorKoma = weightedKomaSum / weightSum
                dwellMs = (dwellMs + stepMs).coerceAtMost(10_000L)
            } else {
                // Outside envelope: tolerate up to 2 overshoot frames (brief vibrato crest / crack)
                overshootFrames++
                if (overshootFrames <= 2 && dwellMs >= 60L) {
                    return GateOutput(
                        acceptedForHistogram = false,
                        stabilizedKoma = anchorKoma,
                        weightScale = 0.0,
                        isLocked = dwellMs >= mode.minHoldMs,
                        holdProgress = currentHoldProgress(mode),
                        dwellMs = dwellMs
                    )
                }
                startNewAnchor(continuousKoma, confidence, stepMs)
            }
        }

        val minHold = mode.minHoldMs.coerceAtLeast(1L)
        val isLocked = dwellMs >= minHold
        val progress = (dwellMs.toFloat() / minHold.toFloat()).coerceIn(0f, 1f)

        val weightScale = if (isLocked) {
            if (!flushedLockBoost) {
                flushedLockBoost = true
                // Give a fair catch-up weight once the note genuinely qualifies as a held anchor
                val heldFramesApprox = (dwellMs / 16.0).coerceIn(1.5, 6.0)
                if (mode.shortNoteWeightScale == 0.0) heldFramesApprox else 2.2
            } else {
                1.0
            }
        } else {
            mode.shortNoteWeightScale
        }

        return GateOutput(
            acceptedForHistogram = weightScale > 0.0,
            stabilizedKoma = anchorKoma,
            weightScale = weightScale,
            isLocked = isLocked,
            holdProgress = progress,
            dwellMs = dwellMs
        )
    }

    private fun startNewAnchor(koma: Double, confidence: Double, stepMs: Long) {
        val w = confidence.coerceIn(0.5, 1.0)
        anchorKoma = koma
        weightedKomaSum = koma * w
        weightSum = w
        dwellMs = stepMs
        overshootFrames = 0
        flushedLockBoost = false
    }

    private fun currentHoldProgress(mode: SustainFilterMode): Float {
        val minHold = mode.minHoldMs.coerceAtLeast(1L)
        return (dwellMs.toFloat() / minHold.toFloat()).coerceIn(0f, 1f)
    }
}
