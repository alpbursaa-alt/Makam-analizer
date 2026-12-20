package com.example.engine

import com.example.data.AnalysisProfile
import com.example.data.Makam
import com.example.data.MakamCandidate
import com.example.data.PersonalTemplate
import com.example.data.SustainFilterMode
import com.example.dsp.KomaSystem
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Enhanced Turkish makam classifier over a 106-bin (half-koma resolution) pitch-class histogram.
 * Features:
 * - Dual exponentially decaying histograms (short ~4s for modulations, long ~24s for main makam)
 * - Dwell-time weighting + Asma Karar (temporary resting pitch) histogram
 * - Bigram transition direction matrix (ascending/descending stepwise contour) & tîz/karar entry register
 * - Per-perde (53-koma) personal intonation bias compensation
 * - Theoretical Gaussian peaks (σ ≈ 1.5 koma) + forbidden-pitch penalty + distinctive-pitch bonus
 * - Personal template blending (0.50 → 0.70 as training duration increases)
 * - Automatic weight refinement helper for "dogrulanmali" makams
 */
class MakamClassifier {

    companion object {
        const val BINS = KomaSystem.BINS_PER_OCTAVE // 106
        // Soft Gaussian kernel widths in half-koma bins (1 koma = 2 bins)
        private const val PILLAR_SIGMA_BINS = 3.3    // 1.65 komas for karar / 4th / 5th
        private const val BASE_SIGMA_BINS = 3.7      // 1.85 komas for standard 24-perde degrees
        private const val FLEX_DOWN_SIGMA_BINS = 4.5 // 2.25 komas downward drift on mücenneb/Segâh
        private const val PAUSE_THRESHOLD_MS = 280L
        private const val MIN_ENERGY_FOR_CLASSIFY = 2.5

        // Degrees relative to karar known to flex downward in Turkish vocal/ezan practice
        private val FLEXIBLE_MUCENNEB_DEGREES = setOf(4, 5, 8, 13, 14, 17, 35, 36, 39, 44, 48)
        private val PILLAR_DEGREES = setOf(0, 22, 31, 53)

        /**
         * Suggests refined theoretical weights (agirlik) for a "dogrulanmali" makam
         * by blending existing theoretical weights with normalized peaks from personal data.
         */
        fun suggestRefinedWeights(makam: Makam, personal: PersonalTemplate): List<Double> {
            if (makam.dizi.isEmpty()) return emptyList()
            val peak = personal.histogram.maxOrNull()?.coerceAtLeast(1e-6) ?: 1.0
            return makam.dizi.mapIndexed { idx, koma ->
                val theoW = makam.agirlik.getOrElse(idx) { 0.5 }
                val bin = KomaSystem.wrapKomaInt(koma) * 2
                val localMax = maxOf(
                    personal.histogram[bin],
                    personal.histogram[(bin + 1) % BINS],
                    personal.histogram[(bin - 1 + BINS) % BINS]
                ) / peak
                val blended = if (koma == 0) 1.0 else (theoW * 0.45 + localMax * 0.55).coerceIn(0.25, 0.98)
                kotlin.math.round(blended * 100.0) / 100.0
            }
        }
    }

    private val shortHist = DoubleArray(BINS)
    private val longHist = DoubleArray(BINS)
    private val sessionHist = DoubleArray(BINS)
    private val cadenceHist = DoubleArray(BINS)
    // Asma karar (sustained temporary resting tones, dwell >= ~400ms)
    private val asmaKararHist = DoubleArray(BINS)

    // Per-koma bias measurement accumulators (53 komas)
    private val perKomaDevSum = DoubleArray(KomaSystem.KOMAS_PER_OCTAVE)
    private val perKomaDevCount = IntArray(KomaSystem.KOMAS_PER_OCTAVE)

    // Bigram melodic direction tracker: net ascending/descending step balance near scale degrees
    private var ascStepWeight = 0.0
    private var descStepWeight = 0.0
    private var prevStepKoma = Double.NaN

    // Dwell tracking
    private var lastBin: Int = -1
    private var dwellCount: Int = 0
    private var dwellDurationMs: Double = 0.0
    private var lastVoicedTsMs: Long = -1L
    private var lastContinuousKoma: Double = Double.NaN
    private var lastSeenBin: Int = -1

    // EMA smoothed candidate scores for steady top-3 ranking & percentages
    private val smoothedLongScores = HashMap<String, Double>()
    private val smoothedShortScores = HashMap<String, Double>()

    private var earlyWeightedKomaSum: Double = 0.0
    private var earlyWeightTotal: Double = 0.0
    private var earlySamplesCount: Int = 0
    private var runningMeanUnwrapped: Double = Double.NaN
    private var sessionMinUnwrapped: Double = Double.POSITIVE_INFINITY
    private var sessionMaxUnwrapped: Double = Double.NEGATIVE_INFINITY
    private var totalVoicedMs: Long = 0L
    private var totalDeviationAbsSum: Double = 0.0
    private var totalDeviationSignedSum: Double = 0.0
    private var deviationSampleCount: Long = 0L
    private var observedMinHz: Double = Double.MAX_VALUE
    private var observedMaxHz: Double = 0.0

    private data class CachedTemplate(
        val key: Int,
        val template: DoubleArray,
        val tplProb: DoubleArray,
        val outOfScalePenalty: DoubleArray,
        val distinctiveBins: List<Int>,
        val norm: Double
    )

    private val templateCache = HashMap<String, CachedTemplate>()

    fun reset() {
        shortHist.fill(0.0)
        longHist.fill(0.0)
        sessionHist.fill(0.0)
        cadenceHist.fill(0.0)
        asmaKararHist.fill(0.0)
        perKomaDevSum.fill(0.0)
        perKomaDevCount.fill(0)
        ascStepWeight = 0.0
        descStepWeight = 0.0
        prevStepKoma = Double.NaN
        lastBin = -1
        dwellCount = 0
        dwellDurationMs = 0.0
        lastVoicedTsMs = -1L
        lastContinuousKoma = Double.NaN
        lastSeenBin = -1
        smoothedLongScores.clear()
        smoothedShortScores.clear()
        earlyWeightedKomaSum = 0.0
        earlyWeightTotal = 0.0
        earlySamplesCount = 0
        runningMeanUnwrapped = Double.NaN
        sessionMinUnwrapped = Double.POSITIVE_INFINITY
        sessionMaxUnwrapped = Double.NEGATIVE_INFINITY
        totalVoicedMs = 0L
        totalDeviationAbsSum = 0.0
        totalDeviationSignedSum = 0.0
        deviationSampleCount = 0L
        observedMinHz = Double.MAX_VALUE
        observedMaxHz = 0.0
    }

    fun getShortHistogramCopy(): DoubleArray = shortHist.copyOf()
    fun getLongHistogramCopy(): DoubleArray = longHist.copyOf()
    fun getSessionHistogramCopy(): DoubleArray = sessionHist.copyOf()
    fun getAverageAbsDeviation(): Double =
        if (deviationSampleCount > 0) totalDeviationAbsSum / deviationSampleCount else 0.0
    fun getAverageSignedDeviation(): Double =
        if (deviationSampleCount > 0) totalDeviationSignedSum / deviationSampleCount else 0.0

    /**
     * Returns the measured per-koma intonation bias map (53 entries).
     * Only komas with >= 8 samples get a non-zero personal bias.
     */
    fun getMeasuredPerKomaBias(): DoubleArray {
        val out = DoubleArray(KomaSystem.KOMAS_PER_OCTAVE)
        for (k in out.indices) {
            if (perKomaDevCount[k] >= 8) {
                out[k] = (perKomaDevSum[k] / perKomaDevCount[k]).coerceIn(-1.2, 1.2)
            }
        }
        return out
    }

    fun getObservedRangeHz(): Pair<Double, Double> =
        if (observedMaxHz > 0.0 && observedMinHz < Double.MAX_VALUE) observedMinHz to observedMaxHz else 0.0 to 0.0

    fun getTotalVoicedSeconds(): Double = totalVoicedMs / 1000.0
    fun getLongEnergy(): Double = longHist.sum()

    fun addObservation(
        timestampMs: Long,
        freqHz: Double,
        confidence: Double,
        continuousKoma: Double,
        deviationKoma: Double,
        shortHalfLifeSec: Double = 4.0,
        longHalfLifeSec: Double = 12.0,
        calibrationBiasKoma: Double = 0.0,
        perKomaBias: DoubleArray? = null,
        profile: AnalysisProfile = AnalysisProfile.DENGELI,
        sustainWeight: Double = 1.0
    ) {
        val dtSec = if (lastVoicedTsMs >= 0) {
            ((timestampMs - lastVoicedTsMs).coerceIn(1L, 5000L)) / 1000.0
        } else {
            0.01
        }

        // Phrase boundary detection -> reinforce cadence tonic
        if (lastVoicedTsMs >= 0 && (timestampMs - lastVoicedTsMs) >= PAUSE_THRESHOLD_MS && lastSeenBin >= 0) {
            cadenceHist[lastSeenBin] += 2.8
            cadenceHist[(lastSeenBin + 1) % BINS] += 1.0
            cadenceHist[(lastSeenBin - 1 + BINS) % BINS] += 1.0
            asmaKararHist[lastSeenBin] += 1.8
        }

        val shortDecay = exp(-ln(2.0) * dtSec / shortHalfLifeSec.coerceAtLeast(1.5))
        val longDecay = exp(-ln(2.0) * dtSec / longHalfLifeSec.coerceAtLeast(4.0))
        val cadDecay = exp(-ln(2.0) * dtSec / 30.0)
        for (i in 0 until BINS) {
            shortHist[i] *= shortDecay
            longHist[i] *= longDecay
            cadenceHist[i] *= cadDecay
            asmaKararHist[i] *= cadDecay
        }

        // Apply per-perde bias map if available, otherwise fall back to global calibration bias
        val rawKomaClass = KomaSystem.wrapKomaInt(kotlin.math.round(continuousKoma).toInt())
        val specificBias = perKomaBias?.getOrNull(rawKomaClass) ?: 0.0
        val effectiveBias = if (abs(specificBias) > 0.02) specificBias else calibrationBiasKoma
        val compensatedKoma = continuousKoma - effectiveBias
        val bin = KomaSystem.komaToBinIndex(compensatedKoma)

        // Track raw per-koma deviation for future calibration
        perKomaDevSum[rawKomaClass] += deviationKoma
        perKomaDevCount[rawKomaClass]++

        // Dwell-time weight, ornament/grace-note damping & Asma Karar (sustained resting tone)
        val stepMs = if (lastVoicedTsMs >= 0 && (timestampMs - lastVoicedTsMs) in 1L..240L) {
            (timestampMs - lastVoicedTsMs).toDouble()
        } else 10.0

        if (lastBin >= 0 && circularBinDist(bin, lastBin) <= 2) {
            dwellCount = (dwellCount + 1).coerceAtMost(50)
            dwellDurationMs = (dwellDurationMs + stepMs).coerceAtMost(2000.0)
        } else {
            dwellCount = 1
            dwellDurationMs = stepMs
            lastBin = bin
        }
        if (dwellDurationMs >= 260.0) {
            asmaKararHist[bin] += 0.35
        }

        // Fast grace notes / transient passing pitches get reduced histogram weight
        val ornamentFactor = if (profile.ornamentMinDwellMs > 0L && dwellDurationMs < profile.ornamentMinDwellMs) {
            val ratio = (dwellDurationMs / profile.ornamentMinDwellMs.toDouble()).coerceIn(0.0, 1.0)
            profile.ornamentBaseWeight + (1.0 - profile.ornamentBaseWeight) * ratio
        } else {
            1.0
        }

        val dwellWeight = (0.6 + (dwellCount.toDouble() / 16.0).coerceAtMost(2.2)) * ornamentFactor
        val weight = confidence.coerceIn(0.5, 1.0) * dwellWeight * sustainWeight.coerceAtLeast(0.0)

        shortHist[bin] += weight
        shortHist[(bin + 1) % BINS] += weight * 0.35
        shortHist[(bin - 1 + BINS) % BINS] += weight * 0.35

        longHist[bin] += weight
        longHist[(bin + 1) % BINS] += weight * 0.35
        longHist[(bin - 1 + BINS) % BINS] += weight * 0.35

        sessionHist[bin] += weight
        sessionHist[(bin + 1) % BINS] += weight * 0.25
        sessionHist[(bin - 1 + BINS) % BINS] += weight * 0.25

        // Bigram step contour tracking
        if (!prevStepKoma.isNaN()) {
            val delta = compensatedKoma - prevStepKoma
            if (abs(delta) in 1.5..18.0) {
                if (delta > 0) ascStepWeight += 1.0 else descStepWeight += 1.0
            }
        }
        prevStepKoma = compensatedKoma

        // Opening register & global contour tracking in UNWRAPPED continuous koma space
        // so octave position and arbitrary transpositions/ahenk shifts never wrap 53 -> 0.
        if (totalVoicedMs <= 3000L && earlySamplesCount < 220) {
            val openingDecay = exp(-(totalVoicedMs / 1000.0) / 1.4)
            earlyWeightedKomaSum += compensatedKoma * openingDecay
            earlyWeightTotal += openingDecay
            earlySamplesCount++
        }
        if (runningMeanUnwrapped.isNaN()) {
            runningMeanUnwrapped = compensatedKoma
        } else {
            val meanAlpha = (dtSec / 8.0).coerceIn(0.01, 0.25)
            runningMeanUnwrapped += meanAlpha * (compensatedKoma - runningMeanUnwrapped)
        }
        // Track session span while guarding against isolated single-frame octave glitches
        val jumpFromPrev = if (lastContinuousKoma.isNaN()) 0.0 else abs(compensatedKoma - lastContinuousKoma)
        if (jumpFromPrev <= 42.0 || dwellCount >= 3) {
            if (compensatedKoma < sessionMinUnwrapped) sessionMinUnwrapped = compensatedKoma
            if (compensatedKoma > sessionMaxUnwrapped) sessionMaxUnwrapped = compensatedKoma
        }

        totalVoicedMs += if (lastVoicedTsMs >= 0 && (timestampMs - lastVoicedTsMs) < 200L) {
            (timestampMs - lastVoicedTsMs)
        } else 10L
        lastVoicedTsMs = timestampMs
        lastContinuousKoma = compensatedKoma
        lastSeenBin = bin

        totalDeviationAbsSum += abs(deviationKoma)
        totalDeviationSignedSum += deviationKoma
        deviationSampleCount++

        if (freqHz > 0.0) {
            if (freqHz < observedMinHz) observedMinHz = freqHz
            if (freqHz > observedMaxHz) observedMaxHz = freqHz
        }
    }

    fun classify(
        makams: List<Makam>,
        personalTemplates: Map<String, PersonalTemplate>,
        useShortWindow: Boolean = false,
        profile: AnalysisProfile = AnalysisProfile.DENGELI,
        sustainMode: SustainFilterMode = SustainFilterMode.ORTA
    ): List<MakamCandidate> {
        val rawObserved = if (useShortWindow) shortHist else longHist
        val rawEnergy = rawObserved.sum()
        if (rawEnergy < MIN_ENERGY_FOR_CLASSIFY || makams.isEmpty()) return emptyList()

        // Prune low-energy vibrato/drift leakage and collapse neighboring wobble bins
        // into their dominant local peak on a working copy (keeps 4-koma bakiyye separate).
        val observed = collapseHistogramClusters(
            rawObserved = rawObserved,
            mergeKomas = sustainMode.clusterMergeKomas,
            noiseFloorRatio = sustainMode.liveNoiseBinFloorRatio
        )
        val energy = observed.sum()
        if (energy < MIN_ENERGY_FOR_CLASSIFY) return emptyList()

        val obsProb = DoubleArray(BINS) { observed[it] / energy }
        val obsNorm = vectorNorm(observed)
        if (obsNorm < 1e-9) return emptyList()

        val cadenceSum = cadenceHist.sum()
        val asmaSum = asmaKararHist.sum()
        val finalBin = lastSeenBin
        val seyirDetected = inferObservedSeyir()
        val entryRegister = inferEntryRegister()

        val bestPerMakam = ArrayList<MakamCandidate>(makams.size)

        for (makam in makams) {
            val cached = if (makam.dizi.isNotEmpty()) getOrBuildTemplate(makam) else null
            val personal = personalTemplates[makam.id]
            val hasPersonal = personal != null && personal.totalDurationSec >= 5.0
            if (cached == null && !hasPersonal) continue

            val personalWeight = if (hasPersonal) {
                val pDurMin = personal.totalDurationSec / 60.0
                if (cached == null) 1.0
                else (0.50 + (pDurMin / 20.0) * 0.20).coerceIn(0.50, 0.70)
            } else 0.0
            val theoWeight = 1.0 - personalWeight
            val personalNorm = if (hasPersonal) vectorNorm(personal.histogram) else 0.0
            val personalProb = if (hasPersonal) normalizeProb(personal.histogram) else null

            var bestScore = Double.NEGATIVE_INFINITY
            var bestTonic = makam.varsayilanKararPerde

            for (tonic in 0 until KomaSystem.KOMAS_PER_OCTAVE) {
                val shiftBins = tonic * 2
                var combinedScore = 0.0

                if (cached != null && theoWeight > 0.0) {
                    val theoScore = scoreAgainstTemplate(
                        observed = observed,
                        obsNorm = obsNorm,
                        obsProb = obsProb,
                        shiftBins = shiftBins,
                        cached = cached,
                        cadenceSum = cadenceSum,
                        asmaSum = asmaSum,
                        finalBin = finalBin,
                        makam = makam,
                        seyirDetected = seyirDetected,
                        entryRegister = entryRegister
                    )
                    combinedScore += theoWeight * theoScore
                }

                if (hasPersonal && personalProb != null && personalNorm > 1e-9) {
                    var dot = 0.0
                    for (b in 0 until BINS) {
                        dot += observed[(b + shiftBins) % BINS] * personal.histogram[b]
                    }
                    val cos = (dot / (obsNorm * personalNorm)).coerceIn(0.0, 1.0)
                    val jsSim = 1.0 - jensenShannonDivergenceShifted(obsProb, personalProb, shiftBins)
                    combinedScore += personalWeight * (cos * 0.55 + jsSim * 0.45)
                }

                if (tonic == makam.varsayilanKararPerde) {
                    combinedScore += 0.018
                }

                if (combinedScore > bestScore) {
                    bestScore = combinedScore
                    bestTonic = tonic
                }
            }

            if (bestScore > Double.NEGATIVE_INFINITY) {
                val rawClamped = bestScore.coerceIn(0.0, 1.0)
                val emaMap = if (useShortWindow) smoothedShortScores else smoothedLongScores
                val alpha = profile.scoreEmaAlpha.coerceIn(0.08, 1.0)
                val prev = emaMap[makam.id]
                val smoothed = if (prev == null) rawClamped else (prev + alpha * (rawClamped - prev))
                emaMap[makam.id] = smoothed

                bestPerMakam.add(
                    MakamCandidate(
                        makam = makam,
                        tonicKoma = bestTonic,
                        tonicName = KomaSystem.getTonicName(bestTonic),
                        score = smoothed,
                        confidencePercent = (smoothed * 100.0).toInt().coerceIn(0, 99),
                        personalWeightUsed = personalWeight
                    )
                )
            }
        }

        val sorted = bestPerMakam.sortedByDescending { it.score }
        if (sorted.isEmpty()) return emptyList()

        // Gentle confidence warm-up while acoustic evidence is still accumulating
        val energyRamp = (energy / (profile.warmupMinEnergy * 1.6).coerceAtLeast(1.0)).coerceIn(0.38, 1.0)
        val topScore = sorted.first().score.coerceAtLeast(0.01)
        return sorted.take(3).map { cand ->
            val relativeBoost = (cand.score / topScore)
            val calibratedPct = ((cand.score * 0.65 + relativeBoost * cand.score * 0.35) * 116.0 * energyRamp)
                .toInt().coerceIn(1, 98)
            cand.copy(confidencePercent = calibratedPct)
        }
    }

    /**
     * Full-pass retrospective classification over externally aggregated batch histograms
     * (no exponential decay, no EMA lag). Reuses the exact same theoretical templates,
     * forbidden-pitch penalty, cadence/asma-karar bonuses, seyir/entry register bonuses,
     * and personal template blending as the dynamic streaming engine.
     */
    fun classifyFromBatch(
        makams: List<Makam>,
        personalTemplates: Map<String, PersonalTemplate>,
        batchHistogram: DoubleArray,
        batchCadenceHistogram: DoubleArray,
        batchAsmaKararHistogram: DoubleArray,
        finalBin: Int,
        seyirDetected: String?,
        entryRegister: String?
    ): List<MakamCandidate> {
        val energy = batchHistogram.sum()
        if (energy < MIN_ENERGY_FOR_CLASSIFY || makams.isEmpty()) return emptyList()

        val obsProb = DoubleArray(BINS) { batchHistogram[it] / energy }
        val obsNorm = vectorNorm(batchHistogram)
        if (obsNorm < 1e-9) return emptyList()

        val savedCadence = cadenceHist.copyOf()
        val savedAsma = asmaKararHist.copyOf()
        try {
            System.arraycopy(batchCadenceHistogram, 0, cadenceHist, 0, BINS)
            System.arraycopy(batchAsmaKararHistogram, 0, asmaKararHist, 0, BINS)

            val cadenceSum = cadenceHist.sum()
            val asmaSum = asmaKararHist.sum()
            val bestPerMakam = ArrayList<MakamCandidate>(makams.size)

            for (makam in makams) {
                val cached = if (makam.dizi.isNotEmpty()) getOrBuildTemplate(makam) else null
                val personal = personalTemplates[makam.id]
                val hasPersonal = personal != null && personal.totalDurationSec >= 5.0
                if (cached == null && !hasPersonal) continue

                val personalWeight = if (hasPersonal) {
                    val pDurMin = personal.totalDurationSec / 60.0
                    if (cached == null) 1.0
                    else (0.50 + (pDurMin / 20.0) * 0.20).coerceIn(0.50, 0.70)
                } else 0.0
                val theoWeight = 1.0 - personalWeight
                val personalNorm = if (hasPersonal) vectorNorm(personal.histogram) else 0.0
                val personalProb = if (hasPersonal) normalizeProb(personal.histogram) else null

                var bestScore = Double.NEGATIVE_INFINITY
                var bestTonic = makam.varsayilanKararPerde

                for (tonic in 0 until KomaSystem.KOMAS_PER_OCTAVE) {
                    val shiftBins = tonic * 2
                    var combinedScore = 0.0

                    if (cached != null && theoWeight > 0.0) {
                        val theoScore = scoreAgainstTemplate(
                            observed = batchHistogram,
                            obsNorm = obsNorm,
                            obsProb = obsProb,
                            shiftBins = shiftBins,
                            cached = cached,
                            cadenceSum = cadenceSum,
                            asmaSum = asmaSum,
                            finalBin = finalBin,
                            makam = makam,
                            seyirDetected = seyirDetected,
                            entryRegister = entryRegister
                        )
                        combinedScore += theoWeight * theoScore
                    }

                    if (hasPersonal && personalProb != null && personalNorm > 1e-9) {
                        var dot = 0.0
                        for (b in 0 until BINS) {
                            dot += batchHistogram[(b + shiftBins) % BINS] * personal.histogram[b]
                        }
                        val cos = (dot / (obsNorm * personalNorm)).coerceIn(0.0, 1.0)
                        val jsSim = 1.0 - jensenShannonDivergenceShifted(obsProb, personalProb, shiftBins)
                        combinedScore += personalWeight * (cos * 0.55 + jsSim * 0.45)
                    }

                    if (tonic == makam.varsayilanKararPerde) {
                        combinedScore += 0.018
                    }

                    if (combinedScore > bestScore) {
                        bestScore = combinedScore
                        bestTonic = tonic
                    }
                }

                if (bestScore > Double.NEGATIVE_INFINITY) {
                    val clamped = bestScore.coerceIn(0.0, 1.0)
                    bestPerMakam.add(
                        MakamCandidate(
                            makam = makam,
                            tonicKoma = bestTonic,
                            tonicName = KomaSystem.getTonicName(bestTonic),
                            score = clamped,
                            confidencePercent = (clamped * 100.0).toInt().coerceIn(0, 99),
                            personalWeightUsed = personalWeight
                        )
                    )
                }
            }

            val sorted = bestPerMakam.sortedByDescending { it.score }
            if (sorted.isEmpty()) return emptyList()
            val topScore = sorted.first().score.coerceAtLeast(0.01)
            return sorted.take(3).map { cand ->
                val relativeBoost = (cand.score / topScore)
                val calibratedPct = ((cand.score * 0.65 + relativeBoost * cand.score * 0.35) * 116.0)
                    .toInt().coerceIn(1, 98)
                cand.copy(confidencePercent = calibratedPct)
            }
        } finally {
            System.arraycopy(savedCadence, 0, cadenceHist, 0, BINS)
            System.arraycopy(savedAsma, 0, asmaKararHist, 0, BINS)
        }
    }

    private fun scoreAgainstTemplate(
        observed: DoubleArray,
        obsNorm: Double,
        obsProb: DoubleArray,
        shiftBins: Int,
        cached: CachedTemplate,
        cadenceSum: Double,
        asmaSum: Double,
        finalBin: Int,
        makam: Makam,
        seyirDetected: String?,
        entryRegister: String?
    ): Double {
        var dot = 0.0
        var forbiddenMass = 0.0
        var totalShiftedMass = 0.0
        var jsSum = 0.0

        val tpl = cached.template
        val tplProb = cached.tplProb

        for (b in 0 until BINS) {
            val obsIdx = (b + shiftBins) % BINS
            val ov = observed[obsIdx]
            val tv = tpl[b]
            dot += ov * tv
            totalShiftedMass += ov
            forbiddenMass += ov * cached.outOfScalePenalty[b]

            val p = obsProb[obsIdx]
            val q = tplProb[b]
            if (p > 1e-12 || q > 1e-12) {
                val m = 0.5 * (p + q)
                if (p > 1e-12) jsSum += 0.5 * p * ln(p / m)
                if (q > 1e-12) jsSum += 0.5 * q * ln(q / m)
            }
        }

        val cosine = if (obsNorm > 1e-9 && cached.norm > 1e-9) (dot / (obsNorm * cached.norm)).coerceIn(0.0, 1.0) else 0.0
        val jsSim = (1.0 - (jsSum / ln(2.0)).coerceIn(0.0, 1.0)).coerceIn(0.0, 1.0)

        val forbiddenRatio = if (totalShiftedMass > 1e-9) (forbiddenMass / totalShiftedMass) else 0.0
        val forbiddenPenalty = (forbiddenRatio * 0.36).coerceAtMost(0.28)

        var distinctiveBonus = 0.0
        if (cached.distinctiveBins.isNotEmpty() && totalShiftedMass > 1e-9) {
            var distEnergy = 0.0
            for (db in cached.distinctiveBins) {
                val idx = (db + shiftBins) % BINS
                distEnergy += observed[idx] +
                    observed[(idx + 1) % BINS] * 0.6 +
                    observed[(idx - 1 + BINS) % BINS] * 0.6
            }
            distinctiveBonus = ((distEnergy / totalShiftedMass) * 0.16).coerceAtMost(0.09)
        }

        // Phrase-end cadence tonic bonus
        var cadenceBonus = 0.0
        if (cadenceSum > 0.5) {
            val cMass = cadenceHist[shiftBins] +
                cadenceHist[(shiftBins + 1) % BINS] * 0.7 +
                cadenceHist[(shiftBins - 1 + BINS) % BINS] * 0.7
            cadenceBonus = ((cMass / cadenceSum) * 0.13).coerceAtMost(0.09)
        } else if (finalBin >= 0 && circularBinDist(finalBin, shiftBins) <= 2) {
            cadenceBonus = 0.03
        }

        // Asma karar (sustained resting tone matching makam's güçlü or karar)
        var asmaKararBonus = 0.0
        if (asmaSum > 0.5) {
            val gucluShiftedBin = (KomaSystem.wrapKomaInt(makam.guclu) * 2 + shiftBins) % BINS
            val gMass = asmaKararHist[gucluShiftedBin] +
                asmaKararHist[(gucluShiftedBin + 1) % BINS] * 0.6 +
                asmaKararHist[(gucluShiftedBin - 1 + BINS) % BINS] * 0.6
            val kMass = asmaKararHist[shiftBins] +
                asmaKararHist[(shiftBins + 1) % BINS] * 0.5 +
                asmaKararHist[(shiftBins - 1 + BINS) % BINS] * 0.5
            asmaKararBonus = (((gMass * 0.7 + kMass * 0.5) / asmaSum) * 0.10).coerceAtMost(0.065)
        }

        // Seyir & entry register bonus (separates Mahur vs Çargâh, Muhayyer vs Hüseynî, Hicazkâr vs Hicaz!)
        val seyirBonus = if (seyirDetected != null && seyirDetected == makam.seyir) 0.045 else 0.0
        val entryBonus = when {
            entryRegister == "tiz" && makam.seyir == "inici" -> 0.055
            entryRegister == "karar" && makam.seyir == "cikici" -> 0.04
            entryRegister == "tiz" && makam.seyir == "cikici" -> -0.025
            else -> 0.0
        }

        return (cosine * 0.56 + jsSim * 0.44) +
            distinctiveBonus + cadenceBonus + asmaKararBonus +
            seyirBonus + entryBonus - forbiddenPenalty
    }

    private fun inferEntryRegister(): String? {
        if (earlySamplesCount < 16 || earlyWeightTotal <= 1e-6) return null
        if (!sessionMinUnwrapped.isFinite() || !sessionMaxUnwrapped.isFinite()) return null
        val span = sessionMaxUnwrapped - sessionMinUnwrapped
        if (span < 18.0) return null
        val openingMean = earlyWeightedKomaSum / earlyWeightTotal
        val relPos = ((openingMean - sessionMinUnwrapped) / span).coerceIn(0.0, 1.0)
        return when {
            relPos >= 0.58 -> "tiz"
            relPos <= 0.35 -> "karar"
            else -> "orta"
        }
    }

    private fun inferObservedSeyir(): String? {
        val totalDir = ascStepWeight + descStepWeight
        if (earlySamplesCount < 16 || earlyWeightTotal <= 1e-6 || totalVoicedMs < 2200L || runningMeanUnwrapped.isNaN()) {
            return null
        }
        val openingMean = earlyWeightedKomaSum / earlyWeightTotal
        val netMove = runningMeanUnwrapped - openingMean
        val descBias = if (totalDir > 4.0) (descStepWeight - ascStepWeight) / totalDir else 0.0

        return when {
            netMove <= -3.5 || descBias > 0.25 -> "inici"
            netMove >= 3.5 || descBias < -0.25 -> "cikici"
            else -> "cikici-inici"
        }
    }

    private fun getOrBuildTemplate(makam: Makam): CachedTemplate {
        val hash = makam.dizi.hashCode() * 31 + makam.agirlik.hashCode() + makam.ayirtedici.hashCode() * 7 + makam.guclu
        val existing = templateCache[makam.id]
        if (existing != null && existing.key == hash) return existing

        val template = DoubleArray(BINS)
        val maxCoverage = DoubleArray(BINS)

        for (i in makam.dizi.indices) {
            val rawKoma = makam.dizi[i]
            val koma = KomaSystem.wrapKomaInt(rawKoma)
            val centerBin = koma * 2
            val w = makam.agirlik.getOrElse(i) { 0.45 }.coerceIn(0.1, 1.0)
            val isPillar = rawKoma in PILLAR_DEGREES || koma in PILLAR_DEGREES
            val isFlexible = !isPillar && koma in FLEXIBLE_MUCENNEB_DEGREES
            val sigmaUp = if (isPillar) PILLAR_SIGMA_BINS else BASE_SIGMA_BINS
            val sigmaDown = if (isFlexible) FLEX_DOWN_SIGMA_BINS else sigmaUp

            for (b in 0 until BINS) {
                val signedDist = signedCircularBinDiff(b, centerBin).toDouble()
                val sigma = if (signedDist < 0.0) sigmaDown else sigmaUp
                val g = exp(-(signedDist * signedDist) / (2.0 * sigma * sigma))
                val weighted = w * g
                if (weighted > template[b]) template[b] = weighted
                if (g > maxCoverage[b]) maxCoverage[b] = g
            }
        }

        val gucluBin = KomaSystem.wrapKomaInt(makam.guclu) * 2
        template[gucluBin] = maxOf(template[gucluBin], 0.90)

        // Smooth continuous out-of-scale penalty (zero hard cliff at ±1.75 komas)
        val outOfScalePenalty = DoubleArray(BINS) { b ->
            (1.0 - maxCoverage[b]).coerceIn(0.0, 1.0).pow(1.65)
        }
        val distBins = makam.ayirtedici.map { KomaSystem.wrapKomaInt(it) * 2 }
        val norm = vectorNorm(template)
        val tplProb = normalizeProb(template)
        val created = CachedTemplate(hash, template, tplProb, outOfScalePenalty, distBins, norm)
        templateCache[makam.id] = created
        return created
    }

    private fun normalizeProb(arr: DoubleArray): DoubleArray {
        val sum = arr.sum()
        if (sum < 1e-12) return DoubleArray(arr.size)
        return DoubleArray(arr.size) { arr[it] / sum }
    }

    private fun jensenShannonDivergenceShifted(obsProb: DoubleArray, targetProb: DoubleArray, shiftBins: Int): Double {
        var js = 0.0
        for (b in 0 until BINS) {
            val p = obsProb[(b + shiftBins) % BINS]
            val q = targetProb[b]
            if (p > 1e-12 || q > 1e-12) {
                val m = 0.5 * (p + q)
                if (p > 1e-12) js += 0.5 * p * ln(p / m)
                if (q > 1e-12) js += 0.5 * q * ln(q / m)
            }
        }
        return (js / ln(2.0)).coerceIn(0.0, 1.0)
    }

    private fun vectorNorm(arr: DoubleArray): Double {
        var s = 0.0
        for (v in arr) s += v * v
        return sqrt(s)
    }

    private fun circularBinDist(a: Int, b: Int): Int {
        val d = abs(a - b)
        return minOf(d, BINS - d)
    }

    private fun signedCircularBinDiff(target: Int, ref: Int): Int {
        var d = target - ref
        if (d > BINS / 2) d -= BINS
        if (d < -BINS / 2) d += BINS
        return d
    }

    /**
     * Suppresses low-energy wobble bins and greedily collapses weaker neighboring bins
     * within ±mergeKomas into their closest dominant circular peak on a working copy.
     * Falls back to rawObserved if aggressive pruning leaves too little energy.
     */
    private fun collapseHistogramClusters(
        rawObserved: DoubleArray,
        mergeKomas: Double,
        noiseFloorRatio: Double
    ): DoubleArray {
        val peak = rawObserved.maxOrNull() ?: return rawObserved
        if (peak <= 1e-9) return rawObserved

        val floor = if (noiseFloorRatio > 0.0) peak * noiseFloorRatio else 0.0
        val working = DoubleArray(BINS) { i ->
            if (rawObserved[i] >= floor) rawObserved[i] else 0.0
        }
        val baseWorking = if (working.sum() >= MIN_ENERGY_FOR_CLASSIFY) working else rawObserved.copyOf()
        val mergeBins = kotlin.math.round(mergeKomas * 2.0).toInt().coerceAtLeast(0)
        if (mergeBins <= 0) return baseWorking

        val rankedBins = baseWorking.indices
            .filter { baseWorking[it] > 0.0 }
            .sortedByDescending { baseWorking[it] }

        val peakBins = mutableListOf<Int>()
        val absorbed = BooleanArray(BINS)
        val out = DoubleArray(BINS)

        for (b in rankedBins) {
            if (absorbed[b]) continue
            var nearestPeak = -1
            var bestDist = Int.MAX_VALUE
            for (p in peakBins) {
                val d = circularBinDist(b, p)
                if (d <= mergeBins && d < bestDist) {
                    bestDist = d
                    nearestPeak = p
                }
            }
            if (nearestPeak >= 0) {
                out[nearestPeak] += baseWorking[b]
                absorbed[b] = true
            } else {
                peakBins.add(b)
                out[b] = baseWorking[b]
                absorbed[b] = true
            }
        }

        return if (out.sum() >= MIN_ENERGY_FOR_CLASSIFY) out else rawObserved
    }
}
