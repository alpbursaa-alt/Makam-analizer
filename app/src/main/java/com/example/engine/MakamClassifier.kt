package com.example.engine

import com.example.data.Makam
import com.example.data.MakamCandidate
import com.example.data.PersonalTemplate
import com.example.dsp.KomaSystem
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Core Turkish makam matching engine over a 106-bin (half-koma resolution) pitch-class histogram.
 * - Dual exponentially decaying histograms: short (~4s) for instantaneous modulations, long (~24s) for main makam.
 * - Dwell-time weighting: sustained tones outweigh passing ornaments.
 * - Phrase-end cadence bonus: pitches before pauses reinforce tonic candidates.
 * - Joint (makam, tonic) search over all 53 possible tonic transpositions.
 * - Theoretical Gaussian peaks (σ ≈ 1.5 koma) + forbidden-pitch penalty + distinctive-pitch bonus + seyir contour bonus.
 * - Personal template blending: weight scales smoothly from 0.50 up to 0.70 as personal training grows.
 */
class MakamClassifier {

    companion object {
        const val BINS = KomaSystem.BINS_PER_OCTAVE // 106
        private const val SIGMA_BINS = 3.0 // 1.5 komas = 3.0 half-koma bins
        private const val TWO_SIGMA_SQ = 2.0 * SIGMA_BINS * SIGMA_BINS
        private const val PAUSE_THRESHOLD_MS = 280L
        private const val MIN_ENERGY_FOR_CLASSIFY = 2.5
    }

    // Dual exponentially decaying pitch histograms
    private val shortHist = DoubleArray(BINS)
    private val longHist = DoubleArray(BINS)
    // Session-wide un-decayed histogram (for end-of-session feedback & personal templates)
    private val sessionHist = DoubleArray(BINS)
    // Cadence (phrase-ending) histogram tracking notes heard just before pauses
    private val cadenceHist = DoubleArray(BINS)

    // For dwell-time weighting
    private var lastBin: Int = -1
    private var dwellCount: Int = 0
    private var lastVoicedTsMs: Long = -1L
    private var lastContinuousKoma: Double = Double.NaN
    private var lastSeenBin: Int = -1

    // For seyir contour tracking
    private var initialMeanKoma: Double = Double.NaN
    private var earlySamplesCount: Int = 0
    private var earlyKomaSum: Double = 0.0
    private var totalVoicedMs: Long = 0L
    private var totalDeviationAbsSum: Double = 0.0
    private var totalDeviationSignedSum: Double = 0.0
    private var deviationSampleCount: Long = 0L
    private var observedMinHz: Double = Double.MAX_VALUE
    private var observedMaxHz: Double = 0.0

    // Precomputed theoretical template cache keyed by makam id + hash of definition
    private data class CachedTemplate(
        val key: Int,
        val template: DoubleArray, // length 106
        val forbiddenMask: BooleanArray, // true if bin is far from any scale pitch
        val distinctiveBins: List<Int>,
        val norm: Double
    )

    private val templateCache = HashMap<String, CachedTemplate>()

    fun reset() {
        shortHist.fill(0.0)
        longHist.fill(0.0)
        sessionHist.fill(0.0)
        cadenceHist.fill(0.0)
        lastBin = -1
        dwellCount = 0
        lastVoicedTsMs = -1L
        lastContinuousKoma = Double.NaN
        lastSeenBin = -1
        initialMeanKoma = Double.NaN
        earlySamplesCount = 0
        earlyKomaSum = 0.0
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
    fun getSessionHistogramRelativeToTonic(tonicKoma: Int): DoubleArray {
        return shiftHistogram(sessionHist, KomaSystem.wrapKomaInt(tonicKoma) * 2)
    }

    fun getAverageAbsDeviation(): Double =
        if (deviationSampleCount > 0) totalDeviationAbsSum / deviationSampleCount else 0.0

    fun getAverageSignedDeviation(): Double =
        if (deviationSampleCount > 0) totalDeviationSignedSum / deviationSampleCount else 0.0

    fun getObservedRangeHz(): Pair<Double, Double> =
        if (observedMaxHz > 0.0 && observedMinHz < Double.MAX_VALUE) observedMinHz to observedMaxHz else 0.0 to 0.0

    fun getTotalVoicedSeconds(): Double = totalVoicedMs / 1000.0

    /**
     * Feeds a voiced pitch reading (already filtered for confidence & silence).
     */
    fun addObservation(
        timestampMs: Long,
        freqHz: Double,
        confidence: Double,
        continuousKoma: Double,
        deviationKoma: Double,
        shortHalfLifeSec: Double = 4.0,
        longHalfLifeSec: Double = 12.0,
        calibrationBiasKoma: Double = 0.0
    ) {
        val dtSec = if (lastVoicedTsMs >= 0) {
            ((timestampMs - lastVoicedTsMs).coerceIn(1L, 5000L)) / 1000.0
        } else {
            0.01
        }

        // Detect phrase boundary (pause >= 280 ms): reinforce previous final pitch as cadence tonic!
        if (lastVoicedTsMs >= 0 && (timestampMs - lastVoicedTsMs) >= PAUSE_THRESHOLD_MS && lastSeenBin >= 0) {
            cadenceHist[lastSeenBin] += 2.8
            cadenceHist[(lastSeenBin + 1) % BINS] += 1.0
            cadenceHist[(lastSeenBin - 1 + BINS) % BINS] += 1.0
        }

        // Apply exponential decay to short & long histograms
        val shortDecay = exp(-ln(2.0) * dtSec / shortHalfLifeSec.coerceAtLeast(1.5))
        val longDecay = exp(-ln(2.0) * dtSec / longHalfLifeSec.coerceAtLeast(4.0))
        val cadDecay = exp(-ln(2.0) * dtSec / 30.0)
        for (i in 0 until BINS) {
            shortHist[i] *= shortDecay
            longHist[i] *= longDecay
            cadenceHist[i] *= cadDecay
        }

        // Apply personal intonation calibration bias compensation
        val compensatedKoma = continuousKoma - calibrationBiasKoma
        val bin = KomaSystem.komaToBinIndex(compensatedKoma)

        // Dwell-time weight: longer sustained pitches dominate passing ornaments
        if (lastBin >= 0 && circularBinDist(bin, lastBin) <= 2) {
            dwellCount = (dwellCount + 1).coerceAtMost(40)
        } else {
            dwellCount = 1
            lastBin = bin
        }
        val dwellWeight = 0.6 + (dwellCount.toDouble() / 16.0).coerceAtMost(2.2)
        val weight = confidence.coerceIn(0.5, 1.0) * dwellWeight

        // Soft kernel spread across immediate neighbor bins for microtonal smoothness
        shortHist[bin] += weight
        shortHist[(bin + 1) % BINS] += weight * 0.35
        shortHist[(bin - 1 + BINS) % BINS] += weight * 0.35

        longHist[bin] += weight
        longHist[(bin + 1) % BINS] += weight * 0.35
        longHist[(bin - 1 + BINS) % BINS] += weight * 0.35

        sessionHist[bin] += weight
        sessionHist[(bin + 1) % BINS] += weight * 0.25
        sessionHist[(bin - 1 + BINS) % BINS] += weight * 0.25

        // Track seyir entry register (first ~2.5s of singing)
        if (earlySamplesCount < 180) {
            earlyKomaSum += compensatedKoma
            earlySamplesCount++
            initialMeanKoma = earlyKomaSum / earlySamplesCount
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

    /**
     * Classifies against all makams and all 53 possible tonic transpositions.
     * Pass `useShortWindow = true` for fast modulation candidate checks,
     * `false` for stable long-window main makam estimation.
     */
    fun classify(
        makams: List<Makam>,
        personalTemplates: Map<String, PersonalTemplate>,
        useShortWindow: Boolean = false
    ): List<MakamCandidate> {
        val observed = if (useShortWindow) shortHist else longHist
        val energy = observed.sum()
        if (energy < MIN_ENERGY_FOR_CLASSIFY || makams.isEmpty()) return emptyList()

        // Normalized observed distribution for JS divergence + cosine
        val obsProb = DoubleArray(BINS) { observed[it] / energy }
        val obsNorm = vectorNorm(observed)
        if (obsNorm < 1e-9) return emptyList()

        val cadenceSum = cadenceHist.sum()
        val finalBin = lastSeenBin
        val seyirDetected = inferObservedSeyir()

        val bestPerMakam = ArrayList<MakamCandidate>(makams.size)

        for (makam in makams) {
            val cached = if (makam.dizi.isNotEmpty()) getOrBuildTemplate(makam) else null
            val personal = personalTemplates[makam.id]
            val hasPersonal = personal != null && personal.totalDurationSec >= 5.0

            if (cached == null && !hasPersonal) continue

            // Personal weight scales smoothly from 0.50 to 0.70 as training duration grows (5..20 min)
            val personalWeight = if (hasPersonal) {
                val pDurMin = personal!!.totalDurationSec / 60.0
                if (cached == null) 1.0
                else (0.50 + (pDurMin / 20.0) * 0.20).coerceIn(0.50, 0.70)
            } else {
                0.0
            }
            val theoWeight = 1.0 - personalWeight
            val personalNorm = if (hasPersonal) vectorNorm(personal!!.histogram) else 0.0
            val personalProb = if (hasPersonal) normalizeProb(personal!!.histogram) else null

            var bestScore = Double.NEGATIVE_INFINITY
            var bestTonic = makam.varsayilanKararPerde

            // Joint search over all 53 possible tonics!
            for (tonic in 0 until KomaSystem.KOMAS_PER_OCTAVE) {
                val shiftBins = tonic * 2
                var combinedScore = 0.0

                // 1. Theoretical template match (cosine + Jensen-Shannon + distinctive + forbidden penalty)
                if (cached != null && theoWeight > 0.0) {
                    val theoScore = scoreAgainstTemplate(
                        observed = observed,
                        obsNorm = obsNorm,
                        obsProb = obsProb,
                        shiftBins = shiftBins,
                        cached = cached,
                        tonic = tonic,
                        cadenceSum = cadenceSum,
                        finalBin = finalBin,
                        makam = makam,
                        seyirDetected = seyirDetected
                    )
                    combinedScore += theoWeight * theoScore
                }

                // 2. Personal template match (if trained via Öğret or icra sonu feedback)
                if (hasPersonal && personalProb != null && personalNorm > 1e-9) {
                    var dot = 0.0
                    for (b in 0 until BINS) {
                        val obsVal = observed[(b + shiftBins) % BINS]
                        dot += obsVal * personal!!.histogram[b]
                    }
                    val cos = (dot / (obsNorm * personalNorm)).coerceIn(0.0, 1.0)
                    val jsSim = 1.0 - jensenShannonDivergenceShifted(obsProb, personalProb, shiftBins)
                    combinedScore += personalWeight * (cos * 0.55 + jsSim * 0.45)
                }

                // Small gentle prior toward the makam's traditional home tonic when tied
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

        // Normalize top-3 confidence percentages nicely relative to winner + absolute match quality
        val topScore = sorted.first().score.coerceAtLeast(0.01)
        return sorted.take(3).map { cand ->
            val relativeBoost = (cand.score / topScore)
            val calibratedPct = ((cand.score * 0.65 + relativeBoost * cand.score * 0.35) * 118.0)
                .toInt().coerceIn(1, 98)
            cand.copy(confidencePercent = calibratedPct)
        }
    }

    private fun scoreAgainstTemplate(
        observed: DoubleArray,
        obsNorm: Double,
        obsProb: DoubleArray,
        shiftBins: Int,
        cached: CachedTemplate,
        tonic: Int,
        cadenceSum: Double,
        finalBin: Int,
        makam: Makam,
        seyirDetected: String?
    ): Double {
        var dot = 0.0
        var forbiddenMass = 0.0
        var totalShiftedMass = 0.0
        var jsSum = 0.0

        val tpl = cached.template
        val tplProb = normalizeProbCached(tpl)

        for (b in 0 until BINS) {
            val obsIdx = (b + shiftBins) % BINS
            val ov = observed[obsIdx]
            val tv = tpl[b]
            dot += ov * tv
            totalShiftedMass += ov
            if (cached.forbiddenMask[b]) {
                forbiddenMass += ov
            }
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

        // Forbidden-pitch penalty ("yasak perde cezası")
        val forbiddenRatio = if (totalShiftedMass > 1e-9) (forbiddenMass / totalShiftedMass) else 0.0
        val forbiddenPenalty = (forbiddenRatio * 0.42).coerceAtMost(0.32)

        // Distinctive-pitch bonus ("ayırt edici perde")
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
            cadenceBonus = ((cMass / cadenceSum) * 0.14).coerceAtMost(0.10)
        } else if (finalBin >= 0 && circularBinDist(finalBin, shiftBins) <= 2) {
            cadenceBonus = 0.03
        }

        // Seyir contour match bonus
        val seyirBonus = if (seyirDetected != null && seyirDetected == makam.seyir) 0.04 else 0.0

        return (cosine * 0.58 + jsSim * 0.42) + distinctiveBonus + cadenceBonus + seyirBonus - forbiddenPenalty
    }

    private fun inferObservedSeyir(): String? {
        if (earlySamplesCount < 30 || totalVoicedMs < 2500L || initialMeanKoma.isNaN() || lastContinuousKoma.isNaN()) {
            return null
        }
        // Check average register of observed histogram vs entry note
        var weightedSum = 0.0
        var totalW = 0.0
        for (i in 0 until BINS) {
            val v = longHist[i]
            if (v > 0.01) {
                weightedSum += (i / 2.0) * v
                totalW += v
            }
        }
        if (totalW < 1e-6) return null
        val entryWrapped = KomaSystem.wrapKoma(initialMeanKoma)
        val meanKoma = weightedSum / totalW
        return when {
            entryWrapped >= 30.0 && meanKoma < entryWrapped - 3.0 -> "inici"
            entryWrapped <= 16.0 && meanKoma > entryWrapped + 3.0 -> "cikici"
            else -> "cikici-inici"
        }
    }

    private fun getOrBuildTemplate(makam: Makam): CachedTemplate {
        val hash = makam.dizi.hashCode() * 31 + makam.agirlik.hashCode() + makam.ayirtedici.hashCode() * 7 + makam.guclu
        val existing = templateCache[makam.id]
        if (existing != null && existing.key == hash) return existing

        val template = DoubleArray(BINS)
        val nearScale = BooleanArray(BINS)

        for (i in makam.dizi.indices) {
            val koma = KomaSystem.wrapKomaInt(makam.dizi[i])
            val centerBin = koma * 2
            val w = makam.agirlik.getOrElse(i) { 0.45 }.coerceIn(0.1, 1.0)
            // Gaussian peak with σ = 1.5 koma (3.0 half-koma bins)
            for (b in 0 until BINS) {
                val dist = circularBinDist(b, centerBin).toDouble()
                val g = w * exp(-(dist * dist) / TWO_SIGMA_SQ)
                if (g > template[b]) {
                    template[b] = g
                }
                if (dist <= 3.5) {
                    nearScale[b] = true
                }
            }
        }

        // Reinforce güçlü slightly if present
        val gucluBin = KomaSystem.wrapKomaInt(makam.guclu) * 2
        template[gucluBin] = maxOf(template[gucluBin], 0.90)

        val forbidden = BooleanArray(BINS) { !nearScale[it] }
        val distBins = makam.ayirtedici.map { KomaSystem.wrapKomaInt(it) * 2 }
        val norm = vectorNorm(template)
        val created = CachedTemplate(hash, template, forbidden, distBins, norm)
        templateCache[makam.id] = created
        return created
    }

    private fun normalizeProb(arr: DoubleArray): DoubleArray {
        val sum = arr.sum()
        if (sum < 1e-12) return DoubleArray(arr.size)
        return DoubleArray(arr.size) { arr[it] / sum }
    }

    private fun normalizeProbCached(arr: DoubleArray): DoubleArray = normalizeProb(arr)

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

    private fun shiftHistogram(src: DoubleArray, shiftBins: Int): DoubleArray {
        val out = DoubleArray(src.size)
        for (i in out.indices) {
            out[i] = src[(i + shiftBins) % src.size]
        }
        return out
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
}
