package com.example.engine

import com.example.data.AnalysisProfile
import com.example.data.FeedEntry
import com.example.data.MakamCandidate
import com.example.data.ModulationPhase
import com.example.data.ModulationRecord
import com.example.data.ModulationSnapshot
import com.example.data.SessionSegment
import com.example.data.formatDurationMmSs
import com.example.dsp.KomaSystem
import java.util.UUID

/**
 * Hysteresis state machine that prevents UI makam jitter and detects authentic modulations (geçki)
 * as well as returns to the main makam.
 *
 * Rules:
 * - A new makam must outperform the current active makam by >= +15% continuously for >= 6.5 seconds.
 * - While pending, state is GECKI_ADAYI ("Geçki adayı").
 * - On confirmation, state transitions to GECKI_ONAYLANDI (or DONUS if returning to the initial makam)
 *   and logs a descriptive Turkish event like "Hüseynî → Hicaz geçkisi yapılıyor".
 */
class ModulationTracker(
    private val minHoldMs: Long = 6500L,
    private val minLeadMarginPercent: Double = 15.0,
    private val initialWarmupMs: Long = 0L,
    private val graceDropMs: Long = 1400L
) {
    private var initialMakamId: String? = null
    private var activeCandidate: MakamCandidate? = null
    private var activeSegmentStartMs: Long = 0L
    private var activeSegmentHist = DoubleArray(KomaSystem.BINS_PER_OCTAVE)
    private var activeSegmentDevSum = 0.0
    private var activeSegmentSignedDevSum = 0.0
    private var activeSegmentConfSum = 0L
    private var activeSegmentFrames = 0L

    private var warmupStartMs: Long = -1L
    private var lastUpdateTsMs: Long = -1L
    private var pendingCandidate: MakamCandidate? = null
    private var pendingAccumMs: Long = 0L
    private var pendingMissStartMs: Long = -1L
    private var confirmedBannerUntilMs: Long = -1L
    private var lastBannerMessage: String? = null
    private var lastPhase: ModulationPhase = ModulationPhase.ANA_MAKAM
    private var lastSeyirLogMs: Long = -10_000L
    private var feedIdSeq = 0L

    val completedSegments = mutableListOf<SessionSegment>()
    val modulationRecords = mutableListOf<ModulationRecord>()
    val feedEntries = mutableListOf<FeedEntry>()

    fun reset() {
        initialMakamId = null
        activeCandidate = null
        activeSegmentStartMs = 0L
        activeSegmentHist.fill(0.0)
        activeSegmentDevSum = 0.0
        activeSegmentSignedDevSum = 0.0
        activeSegmentConfSum = 0L
        activeSegmentFrames = 0L
        warmupStartMs = -1L
        lastUpdateTsMs = -1L
        pendingCandidate = null
        pendingAccumMs = 0L
        pendingMissStartMs = -1L
        confirmedBannerUntilMs = -1L
        lastBannerMessage = null
        lastPhase = ModulationPhase.ANA_MAKAM
        lastSeyirLogMs = -10_000L
        completedSegments.clear()
        modulationRecords.clear()
        feedEntries.clear()
    }

    fun recordPitchSample(
        continuousKoma: Double,
        absDevKoma: Double,
        currentConf: Int,
        signedDevKoma: Double = 0.0
    ) {
        val bin = KomaSystem.komaToBinIndex(continuousKoma)
        activeSegmentHist[bin] += 1.0
        activeSegmentDevSum += absDevKoma
        activeSegmentSignedDevSum += signedDevKoma
        activeSegmentConfSum += currentConf
        activeSegmentFrames++
    }

    fun update(
        timestampMs: Long,
        longTop: List<MakamCandidate>,
        shortTop: List<MakamCandidate>,
        shortHistogram: DoubleArray,
        profile: AnalysisProfile? = null,
        longEnergy: Double = Double.MAX_VALUE
    ): ModulationSnapshot {
        val holdMs = profile?.modulationHoldMs ?: minHoldMs
        val leadMargin = profile?.modulationLeadPercent ?: minLeadMarginPercent
        val warmupTargetMs = profile?.initialWarmupMs ?: initialWarmupMs
        val warmupEnergyTarget = profile?.warmupMinEnergy ?: 0.0
        val graceMs = profile?.modulationGraceMs ?: graceDropMs

        val dtMs = if (lastUpdateTsMs >= 0L) (timestampMs - lastUpdateTsMs).coerceIn(0L, 5000L) else 0L
        lastUpdateTsMs = timestampMs

        val bestLong = longTop.firstOrNull()
        val bestShort = shortTop.firstOrNull()

        if (bestLong == null && bestShort == null) {
            return buildSnapshot(timestampMs, 0f, isWarmingUp = activeCandidate == null && warmupTargetMs > 0L, warmupProgress = 0f)
        }

        // First stable makam locks in only after warm-up duration & acoustic energy accumulate
        if (activeCandidate == null) {
            if (warmupStartMs < 0L) warmupStartMs = timestampMs
            val elapsedWarmup = (timestampMs - warmupStartMs).coerceAtLeast(0L)
            val timeFrac = if (warmupTargetMs > 0L) (elapsedWarmup.toFloat() / warmupTargetMs.toFloat()).coerceIn(0f, 1f) else 1f
            val energyFrac = if (warmupEnergyTarget > 0.0) (longEnergy / warmupEnergyTarget).toFloat().coerceIn(0f, 1f) else 1f
            val warmupProg = minOf(timeFrac, energyFrac)

            if (elapsedWarmup < warmupTargetMs || longEnergy < warmupEnergyTarget) {
                return buildSnapshot(
                    timestampMs = timestampMs,
                    candidateProgress = 0f,
                    isWarmingUp = true,
                    warmupProgress = warmupProg
                )
            }

            val first = bestLong ?: bestShort!!
            activeCandidate = first
            initialMakamId = first.makam.id
            activeSegmentStartMs = timestampMs
            lastPhase = ModulationPhase.ANA_MAKAM
            addFeed(
                timestampMs,
                "Şu an: ${first.makam.ad} seyri (${first.tonicName})",
                FeedEntry.Kind.SEYIR
            )
            lastSeyirLogMs = timestampMs
            return buildSnapshot(timestampMs, 0f, isWarmingUp = false, warmupProgress = 1f)
        }

        val current = activeCandidate!!
        // Refresh current confidence from latest long ranking if present
        longTop.find { it.makam.id == current.makam.id }?.let {
            activeCandidate = it
        }

        // Evaluate potential modulation using the short window for responsiveness
        val challenger = bestShort ?: bestLong!!
        val currentShortScore = shortTop.find { it.makam.id == current.makam.id }?.score
            ?: longTop.find { it.makam.id == current.makam.id }?.score
            ?: 0.0

        val leadPercent = if (currentShortScore > 0.001) {
            ((challenger.score - currentShortScore) / currentShortScore) * 100.0
        } else {
            (challenger.score - currentShortScore) * 100.0
        }

        val isDifferentMakam = challenger.makam.id != current.makam.id
        val exceedsMargin = isDifferentMakam && leadPercent >= leadMargin
        val distinctiveHeard = hasDistinctivePitch(challenger, shortHistogram)

        var candidateProgress = 0f

        if (exceedsMargin) {
            pendingMissStartMs = -1L
            if (pendingCandidate?.makam?.id == challenger.makam.id) {
                pendingAccumMs = (pendingAccumMs + dtMs).coerceAtMost(holdMs)
                pendingCandidate = challenger
                candidateProgress = (pendingAccumMs.toFloat() / holdMs.toFloat()).coerceIn(0f, 1f)

                if (pendingAccumMs >= holdMs && distinctiveHeard) {
                    confirmModulation(timestampMs, current, challenger)
                } else {
                    lastPhase = ModulationPhase.GECKI_ADAYI
                    lastBannerMessage = "Geçki adayı: ${challenger.makam.ad} (%${challenger.confidencePercent})"
                }
            } else {
                pendingCandidate = challenger
                pendingAccumMs = dtMs.coerceAtLeast(180L).coerceAtMost(holdMs)
                lastPhase = ModulationPhase.GECKI_ADAYI
                lastBannerMessage = "Geçki adayı: ${challenger.makam.ad}"
                candidateProgress = (pendingAccumMs.toFloat() / holdMs.toFloat()).coerceIn(0.04f, 1f)
            }
        } else {
            // Leaky-bucket grace period: tolerate short dips/breaths instead of instant reset
            val existing = pendingCandidate
            if (existing != null) {
                if (pendingMissStartMs < 0L) pendingMissStartMs = timestampMs
                val missElapsed = (timestampMs - pendingMissStartMs).coerceAtLeast(0L)
                pendingAccumMs = (pendingAccumMs - (dtMs / 2L)).coerceAtLeast(0L)

                if (missElapsed < graceMs && pendingAccumMs > 0L) {
                    candidateProgress = (pendingAccumMs.toFloat() / holdMs.toFloat()).coerceIn(0f, 1f)
                    lastPhase = ModulationPhase.GECKI_ADAYI
                    lastBannerMessage = "Geçki adayı: ${existing.makam.ad} (%${existing.confidencePercent})"
                } else {
                    pendingCandidate = null
                    pendingAccumMs = 0L
                    pendingMissStartMs = -1L
                    if (timestampMs >= confirmedBannerUntilMs) {
                        lastPhase = ModulationPhase.ANA_MAKAM
                        lastBannerMessage = null
                    }
                }
            } else if (timestampMs >= confirmedBannerUntilMs) {
                lastPhase = ModulationPhase.ANA_MAKAM
                lastBannerMessage = null
                if (timestampMs - lastSeyirLogMs >= 16_000L) {
                    addFeed(
                        timestampMs,
                        "Şu an: ${current.makam.ad} seyri",
                        FeedEntry.Kind.SEYIR
                    )
                    lastSeyirLogMs = timestampMs
                }
            }
        }

        return buildSnapshot(timestampMs, candidateProgress, isWarmingUp = false, warmupProgress = 1f)
    }

    private fun confirmModulation(
        timestampMs: Long,
        from: MakamCandidate,
        to: MakamCandidate
    ) {
        // Close previous segment
        if (activeSegmentFrames > 0) {
            completedSegments.add(
                SessionSegment(
                    id = UUID.randomUUID().toString(),
                    startMs = activeSegmentStartMs,
                    endMs = timestampMs,
                    detectedMakamId = from.makam.id,
                    detectedMakamName = from.makam.ad,
                    detectedTonicKoma = from.tonicKoma,
                    histogram = activeSegmentHist.copyOf(),
                    avgAbsDeviation = activeSegmentDevSum / activeSegmentFrames,
                    avgSignedDeviation = activeSegmentSignedDevSum / activeSegmentFrames,
                    avgConfidence = (activeSegmentConfSum / activeSegmentFrames).toInt()
                )
            )
        }
        // Reset accumulator for new segment
        activeSegmentStartMs = timestampMs
        activeSegmentHist.fill(0.0)
        activeSegmentDevSum = 0.0
        activeSegmentSignedDevSum = 0.0
        activeSegmentConfSum = 0L
        activeSegmentFrames = 0L

        val isReturn = to.makam.id == initialMakamId
        modulationRecords.add(
            ModulationRecord(
                timeMs = timestampMs,
                fromMakamName = from.makam.ad,
                toMakamName = to.makam.ad,
                isReturn = isReturn
            )
        )

        activeCandidate = to
        pendingCandidate = null
        pendingAccumMs = 0L
        pendingMissStartMs = -1L
        confirmedBannerUntilMs = timestampMs + 5000L
        lastPhase = if (isReturn) ModulationPhase.DONUS else ModulationPhase.GECKI_ONAYLANDI
        lastBannerMessage = if (isReturn) {
            "${to.makam.ad}'a dönüş"
        } else {
            "${from.makam.ad} → ${to.makam.ad} geçkisi yapılıyor"
        }

        addFeed(
            timestampMs,
            if (isReturn) "Dönüş: ${to.makam.ad}'a dönüş"
            else "Geçki: ${from.makam.ad} → ${to.makam.ad} (${formatDurationMmSs(timestampMs)})",
            if (isReturn) FeedEntry.Kind.RETURN else FeedEntry.Kind.MODULATION
        )
        lastSeyirLogMs = timestampMs
    }

    /**
     * Closes the ongoing segment when recording stops so the feedback modal can review every section.
     */
    fun finalizeSegments(endTimestampMs: Long): List<SessionSegment> {
        val current = activeCandidate
        if (current != null && (endTimestampMs - activeSegmentStartMs) >= 1500L) {
            val existingHist = if (activeSegmentFrames > 0) activeSegmentHist.copyOf() else DoubleArray(KomaSystem.BINS_PER_OCTAVE)
            completedSegments.add(
                SessionSegment(
                    id = UUID.randomUUID().toString(),
                    startMs = activeSegmentStartMs,
                    endMs = endTimestampMs,
                    detectedMakamId = current.makam.id,
                    detectedMakamName = current.makam.ad,
                    detectedTonicKoma = current.tonicKoma,
                    histogram = existingHist,
                    avgAbsDeviation = if (activeSegmentFrames > 0) activeSegmentDevSum / activeSegmentFrames else 0.0,
                    avgSignedDeviation = if (activeSegmentFrames > 0) activeSegmentSignedDevSum / activeSegmentFrames else 0.0,
                    avgConfidence = if (activeSegmentFrames > 0) (activeSegmentConfSum / activeSegmentFrames).toInt() else current.confidencePercent
                )
            )
        }
        return completedSegments.toList()
    }

    private fun hasDistinctivePitch(candidate: MakamCandidate, shortHistogram: DoubleArray): Boolean {
        val distinct = candidate.makam.ayirtedici
        if (distinct.isEmpty()) return true
        val sum = shortHistogram.sum()
        if (sum < 1e-6) return true
        val shift = candidate.tonicKoma * 2
        var maxRatio = 0.0
        for (dKoma in distinct) {
            val bin = (KomaSystem.wrapKomaInt(dKoma) * 2 + shift) % KomaSystem.BINS_PER_OCTAVE
            val localEnergy = shortHistogram[bin] +
                shortHistogram[(bin + 1) % KomaSystem.BINS_PER_OCTAVE] +
                shortHistogram[(bin - 1 + KomaSystem.BINS_PER_OCTAVE) % KomaSystem.BINS_PER_OCTAVE]
            val ratio = localEnergy / sum
            if (ratio > maxRatio) maxRatio = ratio
        }
        return maxRatio >= 0.04
    }

    private fun addFeed(tsMs: Long, text: String, kind: FeedEntry.Kind) {
        feedEntries.add(
            0,
            FeedEntry(
                id = ++feedIdSeq,
                timestampMs = tsMs,
                formattedTime = formatDurationMmSs(tsMs),
                text = text,
                kind = kind
            )
        )
        if (feedEntries.size > 40) feedEntries.removeAt(feedEntries.lastIndex)
    }

    private fun buildSnapshot(
        timestampMs: Long,
        candidateProgress: Float,
        isWarmingUp: Boolean = false,
        warmupProgress: Float = 1f
    ): ModulationSnapshot {
        val act = activeCandidate
        val pend = pendingCandidate
        return ModulationSnapshot(
            phase = lastPhase,
            activeMakam = act?.makam,
            activeTonicKoma = act?.tonicKoma ?: 0,
            activeTonicName = act?.tonicName ?: "—",
            activeConfidence = act?.confidencePercent ?: 0,
            candidateMakam = pend?.makam,
            candidateTonicName = pend?.tonicName,
            candidateProgress = candidateProgress,
            bannerMessage = if (lastPhase != ModulationPhase.ANA_MAKAM || timestampMs < confirmedBannerUntilMs) lastBannerMessage else null,
            initialMakamId = initialMakamId,
            isWarmingUp = isWarmingUp,
            warmupProgress = warmupProgress
        )
    }
}
