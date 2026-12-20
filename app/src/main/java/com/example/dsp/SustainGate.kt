package com.example.dsp

import com.example.data.SustainFilterMode
import kotlin.math.abs

/**
 * Streaming sustain-focused gate ("Asma Kalış Kapısı") used by Live Listen and the
 * isolated dynamic engine inside Batch Analysis.
 *
 * Filters humming/ezan artifacts in three stages without altering microphone RMS/ZCR gates:
 * 1. Rejects low-confidence frames below (userThreshold + mode.confidenceFloorBoost).
 * 2. Merges wide vibrato & intonation drift within ±mode.mergeKomaTolerance into a
 *    drift-guarded anchor centroid (±0.8 koma clamp around seed) with time-based
 *    overshoot hysteresis (mode.overshootGraceMs) so vibrato crests never split one note.
 * 3. Holds back short nağme/passing pitches (< mode.minHoldMs) so classification focuses
 *    strictly on sustained resting anchor tones ("asma kalış").
 */
class SustainGate {

    companion object {
        private const val MAX_ANCHOR_DRIFT_KOMA = 0.8
    }

    data class GateOutput(
        val acceptedForHistogram: Boolean,
        val stabilizedKoma: Double,
        val weightScale: Double,
        val isLocked: Boolean,
        val holdProgress: Float,
        val dwellMs: Long
    )

    private var seedAnchorKoma: Double = Double.NaN
    private var anchorKoma: Double = Double.NaN
    private var weightedKomaSum: Double = 0.0
    private var weightSum: Double = 0.0
    private var dwellMs: Long = 0L
    private var lastTsMs: Long = -1L
    private var overshootStartMs: Long = -1L
    private var flushedLockBoost: Boolean = false

    fun reset() {
        seedAnchorKoma = Double.NaN
        anchorKoma = Double.NaN
        weightedKomaSum = 0.0
        weightSum = 0.0
        dwellMs = 0L
        lastTsMs = -1L
        overshootStartMs = -1L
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
            val effectiveStayTol = if (overshootStartMs >= 0L) {
                mode.mergeKomaTolerance * 0.55
            } else {
                mode.mergeKomaTolerance
            }
            if (diff <= effectiveStayTol) {
                // Inside vibrato/intonation envelope: pull into drift-guarded weighted centroid
                overshootStartMs = -1L
                val w = confidence.coerceIn(0.5, 1.0)
                weightedKomaSum += continuousKoma * w
                weightSum += w
                val rawMean = weightedKomaSum / weightSum
                anchorKoma = rawMean.coerceIn(
                    seedAnchorKoma - MAX_ANCHOR_DRIFT_KOMA,
                    seedAnchorKoma + MAX_ANCHOR_DRIFT_KOMA
                )
                dwellMs = (dwellMs + stepMs).coerceAtMost(10_000L)
            } else if (dwellMs >= 60L) {
                // Outside envelope: require sustained displacement for overshootGraceMs
                // so human vibrato crests (40-120 ms) never split a held note.
                if (overshootStartMs < 0L) {
                    overshootStartMs = timestampMs
                }
                val overshootElapsedMs = (timestampMs - overshootStartMs).coerceAtLeast(0L)
                if (overshootElapsedMs < mode.overshootGraceMs) {
                    return GateOutput(
                        acceptedForHistogram = false,
                        stabilizedKoma = anchorKoma,
                        weightScale = 0.0,
                        isLocked = dwellMs >= mode.minHoldMs,
                        holdProgress = currentHoldProgress(mode),
                        dwellMs = dwellMs
                    )
                }
                // Genuine note change confirmed -> start new anchor credited with elapsed dwell
                startNewAnchor(continuousKoma, confidence, overshootElapsedMs.coerceAtLeast(stepMs))
            } else {
                // Still in initial attack (< 60 ms): snap cleanly to the settling pitch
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

    private fun startNewAnchor(koma: Double, confidence: Double, initialDwellMs: Long) {
        val w = confidence.coerceIn(0.5, 1.0)
        seedAnchorKoma = koma
        anchorKoma = koma
        weightedKomaSum = koma * w
        weightSum = w
        dwellMs = initialDwellMs
        overshootStartMs = -1L
        flushedLockBoost = false
    }

    private fun currentHoldProgress(mode: SustainFilterMode): Float {
        val minHold = mode.minHoldMs.coerceAtLeast(1L)
        return (dwellMs.toFloat() / minHold.toFloat()).coerceIn(0f, 1f)
    }
}
