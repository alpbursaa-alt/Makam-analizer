package com.example.engine

import com.example.data.BatchAnalysisReport
import com.example.data.BatchNoteStat
import com.example.data.Makam
import com.example.data.MakamCandidate
import com.example.data.PersonalTemplate
import com.example.dsp.KomaSystem
import com.example.dsp.PitchFrame
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-pass retrospective makam analyzer built specifically for Ezan, humming,
 * and free-form vocal/instrumental phrases.
 *
 * Pipeline:
 * 1. Breath & silence segmentation (gaps >= 280 ms separate phrases and count breaths).
 * 2. Note-run quantization (±1.0 koma tolerance) with ornament/passing-tone filtering (< 120 ms).
 * 3. Duration-weighted full-pass histogram (no exponential decay, so early phrases count equally).
 * 4. Phrase-end cadence (durak/karar) & sustained asma karar emphasis.
 * 5. Unwrapped opening-register & melodic contour (seyir) detection across the entire capture.
 * 6. Side-by-side comparison against the streaming dynamic prediction from the same capture.
 */
object BatchMakamAnalyzer {

    const val BREATH_GAP_MS = 280L
    const val MIN_NOTE_DURATION_MS = 120L
    const val MIN_VOICED_FOR_REPORT_MS = 2000L
    const val RECOMMENDED_VOICED_MS = 10_000L
    private const val MERGE_KOMA_TOLERANCE = 1.15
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
        val meanAbsDev: Double get() = if (frameCount > 0) weightedAbsDevSum / frameCount else 0.0
        val meanConfidence: Double get() = if (frameCount > 0) confSum / frameCount else 0.7
    }

    private class MutableRun(
        var startMs: Long,
        var endMs: Long,
        var anchorKoma: Double,
        var weightedKomaSum: Double,
        var weightSum: Double,
        var weightedDevSum: Double,
        var weightedAbsDevSum: Double,
        var confSum: Double,
        var frameCount: Int
    ) {
        fun add(tsMs: Long, koma: Double, dev: Double, conf: Double, stepMs: Long) {
            val w = (stepMs.coerceIn(5L, 250L) / 10.0) * conf.coerceIn(0.4, 1.0)
            endMs = tsMs + 10L
            weightedKomaSum += koma * w
            weightSum += w
            weightedDevSum += dev
            weightedAbsDevSum += abs(dev)
            confSum += conf
            frameCount++
            // Slowly track anchor within the note run to tolerate gentle drift without snapping
            anchorKoma = weightedKomaSum / weightSum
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

    fun analyze(
        frames: List<PitchFrame>,
        makams: List<Makam>,
        personalTemplates: Map<String, PersonalTemplate>,
        dynamicTop: List<MakamCandidate>,
        referenceA4Hz: Double = 440.0,
        ahenkOffsetKoma: Int = 0,
        calibrationBiasKoma: Double = 0.0,
        perKomaBias: DoubleArray? = null
    ): BatchAnalysisReport? {
        if (frames.isEmpty() || makams.isEmpty()) return null

        val firstTs = frames.first().timestampMs
        val lastTs = frames.last().timestampMs
        val totalDurationMs = (lastTs - firstTs).coerceAtLeast(0L)

        // 1. Breath/silence segmentation + note-run quantization
        val allRuns = mutableListOf<NoteRun>()
        var currentRun: MutableRun? = null
        var lastVoicedTs = -1L
        var voicedDurationMs = 0L
        var breathCount = 0
        var phraseCount = 0
        var ascWeighted = 0.0
        var descWeighted = 0.0
        var prevStableKoma = Double.NaN
        var minUnwrapped = Double.POSITIVE_INFINITY
        var maxUnwrapped = Double.NEGATIVE_INFINITY
        var totalSignedDevSum = 0.0
        var totalAbsDevSum = 0.0
        var devCount = 0L

        for (frame in frames) {
            if (!frame.isVoiced || frame.isNoisy || frame.freqHz <= 0.0) {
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
            if (run != null && abs(compKoma - run.anchorKoma) <= MERGE_KOMA_TOLERANCE) {
                run.add(frame.timestampMs, compKoma, reading.deviationKoma, frame.confidence, stepMs)
            } else {
                if (run != null) {
                    allRuns.add(run.toNoteRun(isPhraseEnd = false))
                }
                val initW = (stepMs.coerceIn(5L, 250L) / 10.0) * frame.confidence.coerceIn(0.4, 1.0)
                currentRun = MutableRun(
                    startMs = frame.timestampMs,
                    endMs = frame.timestampMs + stepMs,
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

        // 2. Filter brief ornament / passing blips (< 120 ms) while preserving fallback if all are short
        val stableRuns = allRuns.filter { it.durationMs >= MIN_NOTE_DURATION_MS }
            .ifEmpty { allRuns }
        val stableDurationMs = stableRuns.sumOf { it.durationMs }.coerceAtLeast(1L)

        // 3. Build duration-weighted full-pass histogram, cadence histogram & asma karar histogram
        val batchHist = DoubleArray(BINS)
        val cadenceHist = DoubleArray(BINS)
        val asmaKararHist = DoubleArray(BINS)
        val komaDurMap = LongArray(KomaSystem.KOMAS_PER_OCTAVE)
        val komaCountMap = IntArray(KomaSystem.KOMAS_PER_OCTAVE)
        val komaSignedDevSum = DoubleArray(KomaSystem.KOMAS_PER_OCTAVE)
        val komaDevFrames = IntArray(KomaSystem.KOMAS_PER_OCTAVE)

        for (run in stableRuns) {
            val meanKoma = run.meanContinuousKoma
            val bin = KomaSystem.komaToBinIndex(meanKoma)
            val komaClass = KomaSystem.wrapKomaInt(meanKoma.roundToInt())

            // Duration-proportional weight (no decay!), gently boosting sustained tones
            val durSec = run.durationMs / 1000.0
            val sustainFactor = when {
                run.durationMs >= 650L -> 1.30
                run.durationMs >= 320L -> 1.12
                else -> 1.0
            }
            val w = (durSec * 12.0) * run.meanConfidence.coerceIn(0.5, 1.0) * sustainFactor

            batchHist[bin] += w
            batchHist[(bin + 1) % BINS] += w * 0.35
            batchHist[(bin - 1 + BINS) % BINS] += w * 0.35

            // Phrase endings strongly indicate karar / durak
            if (run.isPhraseEnd && run.durationMs >= 180L) {
                val cadW = (durSec * 6.0).coerceIn(1.5, 8.0)
                cadenceHist[bin] += cadW
                cadenceHist[(bin + 1) % BINS] += cadW * 0.55
                cadenceHist[(bin - 1 + BINS) % BINS] += cadW * 0.55
            }

            // Long internal rests highlight asma karar & güçlü
            if (run.durationMs >= 360L) {
                val asmaW = (durSec * 3.2).coerceIn(0.8, 5.0)
                asmaKararHist[bin] += asmaW
            }

            // Track unwrapped melodic direction & span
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

            // Per-perde duration & visit stats
            komaDurMap[komaClass] += run.durationMs
            komaCountMap[komaClass]++
            komaSignedDevSum[komaClass] += run.meanSignedDev * run.frameCount
            komaDevFrames[komaClass] += run.frameCount
        }

        // Also heavily reinforce the final stable phrase-ending note as main durak
        val finalRun = stableRuns.last()
        val finalBin = KomaSystem.komaToBinIndex(finalRun.meanContinuousKoma)
        cadenceHist[finalBin] += 4.5
        cadenceHist[(finalBin + 1) % BINS] += 1.8
        cadenceHist[(finalBin - 1 + BINS) % BINS] += 1.8

        val cadenceKomaClass = KomaSystem.wrapKomaInt(
            (cadenceHist.indices.maxByOrNull { cadenceHist[it] } ?: finalBin) / 2
        )
        val cadencePerdeName = KomaSystem.getPerdeName(cadenceKomaClass)

        // 4. Full-recording unwrapped entry register & seyir direction
        val openingWindowCount = (stableRuns.size * 0.28).roundToInt().coerceIn(1, minOf(5, stableRuns.size))
        val closingStart = (stableRuns.size - openingWindowCount).coerceAtLeast(0)
        val openingMean = weightedMeanKoma(stableRuns.subList(0, openingWindowCount))
        val closingMean = weightedMeanKoma(stableRuns.subList(closingStart, stableRuns.size))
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

        // 5. Full-pass classification reusing MakamClassifier's exact templates & scoring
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

        // 6. Note statistics sorted by total duration held
        val noteStats = komaDurMap.indices
            .filter { komaDurMap[it] > 0L }
            .sortedByDescending { komaDurMap[it] }
            .take(8)
            .map { k ->
                val share = ((komaDurMap[k].toDouble() / stableDurationMs.toDouble()) * 100.0)
                    .roundToInt().coerceIn(1, 100)
                val avgDev = if (komaDevFrames[k] > 0) komaSignedDevSum[k] / komaDevFrames[k] else 0.0
                BatchNoteStat(
                    komaClass = k,
                    perdeName = KomaSystem.getPerdeName(k),
                    totalDurationMs = komaDurMap[k],
                    sharePercent = share,
                    occurrenceCount = komaCountMap[k],
                    avgSignedDeviation = avgDev
                )
            }

        val avgAbsDev = if (devCount > 0L) totalAbsDevSum / devCount else 0.0
        val avgSignedDev = if (devCount > 0L) totalSignedDevSum / devCount else 0.0
        val stableRatio = (stableDurationMs.toDouble() / voicedDurationMs.coerceAtLeast(1L).toDouble()).coerceIn(0.0, 1.0)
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
                "Toplu analiz $phraseCount cümle, $seyirText ve $cadencePerdeName durağına göre ${batchWinner.makam.ad} dedi; dinamik motor ${dynamicWinner.makam.ad} seçti."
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
            rawHistogram = batchHist
        )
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
