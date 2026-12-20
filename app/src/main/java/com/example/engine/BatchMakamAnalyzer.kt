package com.example.engine

import com.example.data.BatchAnalysisReport
import com.example.data.BatchNoteStat
import com.example.data.Makam
import com.example.data.MakamCandidate
import com.example.data.PersonalTemplate
import com.example.data.SustainFilterMode
import com.example.dsp.KomaSystem
import com.example.dsp.PitchFrame
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-pass retrospective makam analyzer built specifically for Ezan, humming,
 * and free-form vocal/instrumental phrases with configurable SustainFilterMode
 * ("Asma Kalış Modu": Hafif / Orta / Sıkı).
 *
 * Pipeline:
 * 1. Low-confidence & noisy wobble rejection using (baseConfidence + mode.confidenceFloorBoost).
 * 2. Breath & silence segmentation (gaps >= 280 ms separate phrases and count breaths).
 * 3. Vibrato-tolerant note-run quantization (±mode.mergeKomaTolerance with 2-frame overshoot bridge).
 * 4. Ornament/nağme duration filtering (< mode.minHoldMs removed and tracked as filteredOrnamentMs).
 * 5. Dominant anchor note pruning (top N notes meeting share cutoff; minimum 3 preserved safely).
 * 6. Duration-weighted full-pass histogram built strictly from dominant anchor notes + cadence bonus.
 * 7. Unwrapped opening-register & melodic contour (seyir) detection across the entire capture.
 * 8. Side-by-side comparison against the streaming dynamic prediction from the same capture.
 */
object BatchMakamAnalyzer {

    const val BREATH_GAP_MS = 280L
    const val MIN_NOTE_DURATION_MS = 120L
    const val MIN_VOICED_FOR_REPORT_MS = 2000L
    const val RECOMMENDED_VOICED_MS = 10_000L
    private const val BINS = KomaSystem.BINS_PER_OCTAVE

    private data class NoteRun(
        val startMs: Long,
        val endMs: Long,
        val weightedKomaSum: Double,
        val weightSum: Double,
        val weightedDevSum: Double,
        val weightedAbsDevSum: Double,
        val confSum: Double,
        val frameCount: Int,
        val isPhraseEnd: Boolean
    ) {
        val durationMs: Long get() = (endMs - startMs).coerceAtLeast(10L)
        val meanContinuousKoma: Double get() = if (weightSum > 0.0) weightedKomaSum / weightSum else 0.0
        val meanSignedDev: Double get() = if (frameCount > 0) weightedDevSum / frameCount else 0.0
        val meanConfidence: Double get() = if (frameCount > 0) confSum / frameCount else 0.7
    }

    private class MutableRun(
        var startMs: Long,
        var endMs: Long,
        var seedAnchorKoma: Double,
        var anchorKoma: Double,
        var weightedKomaSum: Double,
        var weightSum: Double,
        var weightedDevSum: Double,
        var weightedAbsDevSum: Double,
        var confSum: Double,
        var frameCount: Int,
        var overshootStartMs: Long = -1L,
        var pendingTargetKoma: Double = Double.NaN,
        var lastInEnvelopeEndMs: Long = endMs
    ) {
        val durationMs: Long get() = (endMs - startMs).coerceAtLeast(10L)

        fun add(tsMs: Long, koma: Double, dev: Double, conf: Double, stepMs: Long) {
            val w = (stepMs.coerceIn(5L, 250L) / 10.0) * conf.coerceIn(0.4, 1.0)
            val newEnd = tsMs + stepMs.coerceIn(5L, 40L)
            endMs = newEnd
            lastInEnvelopeEndMs = newEnd
            weightedKomaSum += koma * w
            weightSum += w
            weightedDevSum += dev
            weightedAbsDevSum += abs(dev)
            confSum += conf
            frameCount++
            overshootStartMs = -1L
            pendingTargetKoma = Double.NaN
            // Pull vibrato oscillations smoothly into a drift-guarded centroid (±0.8 koma)
            anchorKoma = (weightedKomaSum / weightSum).coerceIn(
                seedAnchorKoma - MAX_ANCHOR_DRIFT_KOMA,
                seedAnchorKoma + MAX_ANCHOR_DRIFT_KOMA
            )
        }

        fun toNoteRun(isPhraseEnd: Boolean) = NoteRun(
            startMs = startMs,
            endMs = endMs,
            weightedKomaSum = weightedKomaSum,
            weightSum = weightSum,
            weightedDevSum = weightedDevSum,
            weightedAbsDevSum = weightedAbsDevSum,
            confSum = confSum,
            frameCount = frameCount,
            isPhraseEnd = isPhraseEnd
        )
    }

    private class NoteCluster(
        val centerKomaClass: Int,
        var totalDurationMs: Long = 0L,
        var occurrenceCount: Int = 0,
        var signedDevSum: Double = 0.0,
        var devFrames: Int = 0
    )

    private const val MAX_ANCHOR_DRIFT_KOMA = 0.8

    fun analyze(
        frames: List<PitchFrame>,
        makams: List<Makam>,
        personalTemplates: Map<String, PersonalTemplate>,
        dynamicTop: List<MakamCandidate>,
        referenceA4Hz: Double = 440.0,
        ahenkOffsetKoma: Int = 0,
        calibrationBiasKoma: Double = 0.0,
        perKomaBias: DoubleArray? = null,
        baseConfidenceThreshold: Double = 0.70,
        sustainMode: SustainFilterMode = SustainFilterMode.ORTA
    ): BatchAnalysisReport? {
        if (frames.isEmpty() || makams.isEmpty()) return null

        val firstTs = frames.first().timestampMs
        val lastTs = frames.last().timestampMs
        val totalDurationMs = (lastTs - firstTs).coerceAtLeast(0L)
        val effectiveConf = (baseConfidenceThreshold + sustainMode.confidenceFloorBoost).coerceAtMost(0.92)
        val mergeTol = sustainMode.mergeKomaTolerance
        val minHoldMs = sustainMode.minHoldMs

        // 1. Pre-filter low-confidence/noisy frames, segment breaths, and merge vibrato into note runs
        val allRuns = mutableListOf<NoteRun>()
        var currentRun: MutableRun? = null
        var lastVoicedTs = -1L
        var voicedDurationMs = 0L
        var breathCount = 0
        var phraseCount = 0
        var totalSignedDevSum = 0.0
        var totalAbsDevSum = 0.0
        var devCount = 0L
        var filteredTransientMs = 0L

        for (frame in frames) {
            if (!frame.isVoiced || frame.isNoisy || frame.freqHz <= 0.0 || frame.confidence < effectiveConf) {
                continue
            }

            val reading = KomaSystem.analyzeFrequency(
                freqHz = frame.freqHz,
                referenceA4Hz = referenceA4Hz,
                ahenkOffsetKoma = ahenkOffsetKoma
            )
            val rawKomaClass = KomaSystem.wrapKomaInt(reading.continuousKoma.roundToInt())
            val specificBias = perKomaBias?.getOrNull(rawKomaClass) ?: 0.0
            val effectiveBias = if (abs(specificBias) > 0.02) specificBias else calibrationBiasKoma
            val compKoma = reading.continuousKoma - effectiveBias

            totalSignedDevSum += reading.deviationKoma
            totalAbsDevSum += abs(reading.deviationKoma)
            devCount++

            val gapMs = if (lastVoicedTs >= 0L) (frame.timestampMs - lastVoicedTs).coerceAtLeast(0L) else 0L
            val isNewPhrase = lastVoicedTs < 0L || gapMs >= BREATH_GAP_MS
            val stepMs = if (lastVoicedTs >= 0L && gapMs in 1L..240L) gapMs else 10L
            voicedDurationMs += stepMs
            lastVoicedTs = frame.timestampMs

            if (isNewPhrase) {
                currentRun?.let { allRuns.add(it.toNoteRun(isPhraseEnd = true)) }
                currentRun = null
                phraseCount++
                if (phraseCount > 1) breathCount++
            }

            val run = currentRun
            val effectiveStayTol = if (run != null && run.overshootStartMs >= 0L) mergeTol * 0.55 else mergeTol
            if (run != null && abs(compKoma - run.anchorKoma) <= effectiveStayTol) {
                run.add(frame.timestampMs, compKoma, reading.deviationKoma, frame.confidence, stepMs)
            } else if (run != null && run.durationMs >= 60L) {
                // Time-based overshoot hysteresis so wide vocal vibrato crests (40-180 ms) stay one note,
                // while unrelated transient blips between notes are accounted as filtered ornaments.
                if (run.overshootStartMs < 0L || run.pendingTargetKoma.isNaN() || abs(compKoma - run.pendingTargetKoma) > (mergeTol * 1.4)) {
                    if (run.overshootStartMs >= 0L) {
                        filteredTransientMs += (frame.timestampMs - run.overshootStartMs).coerceAtLeast(0L)
                    }
                    run.overshootStartMs = frame.timestampMs
                    run.pendingTargetKoma = compKoma
                }
                val overshootElapsedMs = (frame.timestampMs - run.overshootStartMs).coerceAtLeast(0L)
                if (overshootElapsedMs >= sustainMode.overshootGraceMs) {
                    run.endMs = run.lastInEnvelopeEndMs
                    allRuns.add(run.toNoteRun(isPhraseEnd = false))
                    val initW = (stepMs.coerceIn(5L, 250L) / 10.0) * frame.confidence.coerceIn(0.4, 1.0)
                    currentRun = MutableRun(
                        startMs = run.overshootStartMs,
                        endMs = frame.timestampMs + stepMs.coerceIn(5L, 40L),
                        seedAnchorKoma = compKoma,
                        anchorKoma = compKoma,
                        weightedKomaSum = compKoma * initW,
                        weightSum = initW,
                        weightedDevSum = reading.deviationKoma,
                        weightedAbsDevSum = abs(reading.deviationKoma),
                        confSum = frame.confidence,
                        frameCount = 1
                    )
                }
            } else {
                if (run != null) {
                    allRuns.add(run.toNoteRun(isPhraseEnd = false))
                }
                val initW = (stepMs.coerceIn(5L, 250L) / 10.0) * frame.confidence.coerceIn(0.4, 1.0)
                currentRun = MutableRun(
                    startMs = frame.timestampMs,
                    endMs = frame.timestampMs + stepMs.coerceIn(5L, 40L),
                    seedAnchorKoma = compKoma,
                    anchorKoma = compKoma,
                    weightedKomaSum = compKoma * initW,
                    weightSum = initW,
                    weightedDevSum = reading.deviationKoma,
                    weightedAbsDevSum = abs(reading.deviationKoma),
                    confSum = frame.confidence,
                    frameCount = 1
                )
            }
        }
        currentRun?.let { allRuns.add(it.toNoteRun(isPhraseEnd = true)) }

        if (voicedDurationMs < MIN_VOICED_FOR_REPORT_MS || allRuns.isEmpty()) {
            return null
        }

        // 2. Reject short nağme / ornament runs (< mode.minHoldMs); track filtered time
        val longRuns = allRuns.filter { it.durationMs >= minHoldMs }
        val filteredShortMs = allRuns.filter { it.durationMs < minHoldMs }.sumOf { it.durationMs }
        val stableRuns = if (longRuns.isNotEmpty()) longRuns else allRuns.sortedByDescending { it.durationMs }.take(3)
        val stableDurationMs = stableRuns.sumOf { it.durationMs }.coerceAtLeast(1L)

        // 3. Aggregate per-koma totals, then greedily cluster nearby drifting komas into
        // single anchored note centers (prevents 4 sung notes from splitting into 10+ bins).
        val komaDurMap = LongArray(KomaSystem.KOMAS_PER_OCTAVE)
        val komaCountMap = IntArray(KomaSystem.KOMAS_PER_OCTAVE)
        val komaSignedDevSum = DoubleArray(KomaSystem.KOMAS_PER_OCTAVE)
        val komaDevFrames = IntArray(KomaSystem.KOMAS_PER_OCTAVE)

        for (run in stableRuns) {
            val komaClass = KomaSystem.wrapKomaInt(run.meanContinuousKoma.roundToInt())
            komaDurMap[komaClass] += run.durationMs
            komaCountMap[komaClass]++
            komaSignedDevSum[komaClass] += run.meanSignedDev * run.frameCount
            komaDevFrames[komaClass] += run.frameCount
        }

        val rawRankedKomas = komaDurMap.indices
            .filter { komaDurMap[it] > 0L }
            .sortedByDescending { komaDurMap[it] }

        val clusters = mutableListOf<NoteCluster>()
        val komaToClusterCenter = IntArray(KomaSystem.KOMAS_PER_OCTAVE) { it }
        val mergeRadius = sustainMode.clusterMergeKomas

        for (k in rawRankedKomas) {
            var bestCluster: NoteCluster? = null
            var bestDist = Double.MAX_VALUE
            for (c in clusters) {
                val d = circularKomaDist(k, c.centerKomaClass)
                if (d <= mergeRadius && d < bestDist) {
                    bestDist = d
                    bestCluster = c
                }
            }
            val target = bestCluster ?: NoteCluster(centerKomaClass = k).also { clusters.add(it) }
            target.totalDurationMs += komaDurMap[k]
            target.occurrenceCount += komaCountMap[k]
            target.signedDevSum += komaSignedDevSum[k]
            target.devFrames += komaDevFrames[k]
            komaToClusterCenter[k] = target.centerKomaClass
        }

        val rankedClusters = clusters.sortedByDescending { it.totalDurationMs }
        val minKeepCount = minOf(3, rankedClusters.size)
        val anchorClasses = buildSet {
            for ((idx, c) in rankedClusters.withIndex()) {
                val share = c.totalDurationMs.toDouble() / stableDurationMs.toDouble()
                val passesThreshold = idx < sustainMode.dominantTopNotesLimit && share >= sustainMode.dominantShareCutoff
                if (passesThreshold || idx < minKeepCount) {
                    add(c.centerKomaClass)
                }
            }
        }

        // Runs contributing to the final makam classification strictly belong to dominant anchors
        val anchorRuns = stableRuns.filter { run ->
            val rawK = KomaSystem.wrapKomaInt(run.meanContinuousKoma.roundToInt())
            anchorClasses.contains(komaToClusterCenter[rawK])
        }.ifEmpty { stableRuns }

        val prunedWeakStableMs = stableRuns.filter { run ->
            val rawK = KomaSystem.wrapKomaInt(run.meanContinuousKoma.roundToInt())
            !anchorClasses.contains(komaToClusterCenter[rawK])
        }.sumOf { it.durationMs }

        val filteredOrnamentMs = filteredShortMs + prunedWeakStableMs + filteredTransientMs

        // 4. Build duration-weighted full-pass histogram strictly from clustered dominant anchor runs
        val batchHist = DoubleArray(BINS)
        val cadenceHist = DoubleArray(BINS)
        val asmaKararHist = DoubleArray(BINS)
        var ascWeighted = 0.0
        var descWeighted = 0.0
        var prevStableKoma = Double.NaN
        var minUnwrapped = Double.POSITIVE_INFINITY
        var maxUnwrapped = Double.NEGATIVE_INFINITY

        for (run in anchorRuns) {
            val rawK = KomaSystem.wrapKomaInt(run.meanContinuousKoma.roundToInt())
            val clusteredClass = komaToClusterCenter[rawK]
            val meanKoma = snapToNearestOctave(run.meanContinuousKoma, clusteredClass)
            val bin = KomaSystem.komaToBinIndex(meanKoma)
            val durSec = run.durationMs / 1000.0
            val sustainFactor = when {
                run.durationMs >= 700L -> 1.38
                run.durationMs >= 400L -> 1.18
                else -> 1.0
            }
            val w = (durSec * 12.0) * run.meanConfidence.coerceIn(0.5, 1.0) * sustainFactor

            batchHist[bin] += w
            batchHist[(bin + 1) % BINS] += w * 0.35
            batchHist[(bin - 1 + BINS) % BINS] += w * 0.35

            if (run.isPhraseEnd && run.durationMs >= 200L) {
                val cadW = (durSec * 6.5).coerceIn(1.5, 8.5)
                cadenceHist[bin] += cadW
                cadenceHist[(bin + 1) % BINS] += cadW * 0.55
                cadenceHist[(bin - 1 + BINS) % BINS] += cadW * 0.55
            }

            if (run.durationMs >= 360L) {
                val asmaW = (durSec * 3.5).coerceIn(0.9, 5.5)
                asmaKararHist[bin] += asmaW
            }

            if (!prevStableKoma.isNaN()) {
                val delta = meanKoma - prevStableKoma
                if (abs(delta) in 1.5..24.0) {
                    val stepWeight = (run.durationMs / 250.0).coerceIn(0.4, 3.0)
                    if (delta > 0.0) ascWeighted += stepWeight else descWeighted += stepWeight
                }
            }
            prevStableKoma = meanKoma

            if (meanKoma < minUnwrapped) minUnwrapped = meanKoma
            if (meanKoma > maxUnwrapped) maxUnwrapped = meanKoma
        }

        // Strongly reinforce the final sustained phrase-ending anchor cluster as durak/karar
        val finalRun = anchorRuns.last()
        val finalClusterClass = komaToClusterCenter[KomaSystem.wrapKomaInt(finalRun.meanContinuousKoma.roundToInt())]
        val finalBin = (finalClusterClass * 2) % BINS
        cadenceHist[finalBin] += 4.8
        cadenceHist[(finalBin + 1) % BINS] += 1.8
        cadenceHist[(finalBin - 1 + BINS) % BINS] += 1.8

        val cadenceKomaClass = KomaSystem.wrapKomaInt(
            (cadenceHist.indices.maxByOrNull { cadenceHist[it] } ?: finalBin) / 2
        )
        val cadencePerdeName = KomaSystem.getPerdeName(cadenceKomaClass)

        // 5. Full-recording unwrapped entry register & seyir direction
        val openingWindowCount = (anchorRuns.size * 0.28).roundToInt().coerceIn(1, minOf(5, anchorRuns.size))
        val closingStart = (anchorRuns.size - openingWindowCount).coerceAtLeast(0)
        val openingMean = weightedMeanKoma(anchorRuns.subList(0, openingWindowCount))
        val closingMean = weightedMeanKoma(anchorRuns.subList(closingStart, anchorRuns.size))
        val span = if (minUnwrapped.isFinite() && maxUnwrapped.isFinite()) (maxUnwrapped - minUnwrapped) else 0.0

        val entryRegister = if (span >= 14.0) {
            val relPos = ((openingMean - minUnwrapped) / span).coerceIn(0.0, 1.0)
            when {
                relPos >= 0.58 -> "tiz"
                relPos <= 0.35 -> "karar"
                else -> "orta"
            }
        } else {
            "orta"
        }

        val totalDir = ascWeighted + descWeighted
        val descBias = if (totalDir > 0.5) (descWeighted - ascWeighted) / totalDir else 0.0
        val netMove = closingMean - openingMean
        val seyirDetected = when {
            netMove <= -3.5 || descBias > 0.25 -> "inici"
            netMove >= 3.5 || descBias < -0.25 -> "cikici"
            else -> "cikici-inici"
        }

        // 6. Full-pass classification reusing MakamClassifier's exact templates & scoring
        val classifier = MakamClassifier()
        val batchTop = classifier.classifyFromBatch(
            makams = makams,
            personalTemplates = personalTemplates,
            batchHistogram = batchHist,
            batchCadenceHistogram = cadenceHist,
            batchAsmaKararHistogram = asmaKararHist,
            finalBin = finalBin,
            seyirDetected = seyirDetected,
            entryRegister = entryRegister
        )

        // 7. Note statistics reported per merged cluster sorted by total hold duration
        val noteStats = rankedClusters
            .take(8)
            .map { c ->
                val share = ((c.totalDurationMs.toDouble() / stableDurationMs.toDouble()) * 100.0)
                    .roundToInt().coerceIn(1, 100)
                val avgDev = if (c.devFrames > 0) c.signedDevSum / c.devFrames else 0.0
                BatchNoteStat(
                    komaClass = c.centerKomaClass,
                    perdeName = KomaSystem.getPerdeName(c.centerKomaClass),
                    totalDurationMs = c.totalDurationMs,
                    sharePercent = share,
                    occurrenceCount = c.occurrenceCount,
                    avgSignedDeviation = avgDev,
                    isAnchor = anchorClasses.contains(c.centerKomaClass)
                )
            }

        val avgAbsDev = if (devCount > 0L) totalAbsDevSum / devCount else 0.0
        val avgSignedDev = if (devCount > 0L) totalSignedDevSum / devCount else 0.0
        val anchorDurationMs = anchorRuns.sumOf { it.durationMs }.coerceAtLeast(1L)
        val stableRatio = (anchorDurationMs.toDouble() / voicedDurationMs.coerceAtLeast(1L).toDouble()).coerceIn(0.0, 1.0)
        val devQuality = (1.0 - (avgAbsDev / 0.50)).coerceIn(0.0, 1.0)
        val stabilityPercent = ((stableRatio * 0.55 + devQuality * 0.45) * 100.0).roundToInt().coerceIn(10, 99)

        val batchWinner = batchTop.firstOrNull()
        val dynamicWinner = dynamicTop.firstOrNull()
        val isAgreement = batchWinner != null && dynamicWinner != null &&
            batchWinner.makam.id == dynamicWinner.makam.id

        val agreementSummary = when {
            batchWinner == null -> "Yeterli makam verisi oluşturulamadı."
            dynamicWinner == null -> "Toplu analiz ${batchWinner.makam.ad} (${batchWinner.tonicName}) makamını öne çıkardı."
            isAgreement -> "Her iki yöntem de ${batchWinner.makam.ad} (${batchWinner.tonicName}) üzerinde birleşti."
            else -> {
                val seyirText = when (seyirDetected) {
                    "inici" -> "inici seyir"
                    "cikici" -> "çıkıcı seyir"
                    else -> "çıkıcı-inici seyir"
                }
                "Toplu analiz ${anchorClasses.size} ana perde, $seyirText ve $cadencePerdeName durağına göre ${batchWinner.makam.ad} dedi; dinamik motor ${dynamicWinner.makam.ad} seçti."
            }
        }

        return BatchAnalysisReport(
            totalDurationMs = totalDurationMs,
            voicedDurationMs = voicedDurationMs,
            breathCount = breathCount,
            phraseCount = phraseCount,
            isShortRecording = voicedDurationMs < RECOMMENDED_VOICED_MS,
            entryRegister = entryRegister,
            seyirDetected = seyirDetected,
            cadencePerdeName = cadencePerdeName,
            cadenceKomaClass = cadenceKomaClass,
            stabilityPercent = stabilityPercent,
            avgAbsDeviation = avgAbsDev,
            avgSignedDeviation = avgSignedDev,
            noteStats = noteStats,
            batchTop = batchTop,
            dynamicTop = dynamicTop,
            isAgreement = isAgreement,
            agreementSummary = agreementSummary,
            rawHistogram = batchHist,
            sustainModeLabel = sustainMode.label,
            sustainModeSummary = sustainMode.shortDesc,
            filteredOrnamentMs = filteredOrnamentMs
        )
    }

    private fun circularKomaDist(a: Int, b: Int): Double {
        val d = abs(a - b) % KomaSystem.KOMAS_PER_OCTAVE
        return minOf(d, KomaSystem.KOMAS_PER_OCTAVE - d).toDouble()
    }

    private fun snapToNearestOctave(continuousKoma: Double, targetClass: Int): Double {
        val base = kotlin.math.floor(continuousKoma / KomaSystem.KOMAS_PER_OCTAVE) * KomaSystem.KOMAS_PER_OCTAVE
        val candidates = doubleArrayOf(
            base + targetClass - KomaSystem.KOMAS_PER_OCTAVE,
            base + targetClass,
            base + targetClass + KomaSystem.KOMAS_PER_OCTAVE
        )
        return candidates.minByOrNull { abs(it - continuousKoma) } ?: (base + targetClass)
    }

    private fun weightedMeanKoma(runs: List<NoteRun>): Double {
        var sum = 0.0
        var wSum = 0.0
        for (r in runs) {
            val w = r.durationMs.toDouble()
            sum += r.meanContinuousKoma * w
            wSum += w
        }
        return if (wSum > 0.0) sum / wSum else 0.0
    }
}
