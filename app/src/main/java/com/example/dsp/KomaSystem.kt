package com.example.dsp

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 53-TET (Holdrian comma / Arel-Ezgi-Uzdilek) pitch conversion and perde naming.
 * 1 octave = 53 komas (1 koma = 1200 / 53 ≈ 22.6415 cents).
 */
object KomaSystem {
    const val KOMAS_PER_OCTAVE = 53
    const val BINS_PER_OCTAVE = 106 // half-koma resolution
    const val CENTS_PER_KOMA = 1200.0 / 53.0

    /**
     * Standard Turkish Ahenk presets expressed as transposition offset in komas
     * relative to Bolahenk (A4 = 440 Hz standard concert reference where Rast ≈ G3/G4).
     */
    enum class Ahenk(val label: String, val offsetKoma: Int, val noteDesc: String) {
        BOLAHENK("Bolahenk", 0, "Yerinde (G)"),
        SUPURDE("Süpürde", 4, "+1 ses / +4 k"),
        KIZ("Kız Neyi", 18, "+4'lü (D)"),
        MANSUR("Mansur", 22, "+5'li (C)"),
        SAH("Şah", 26, "+1 ses"),
        DAVUD("Davud", -9, "-1 ses (F)")
    }

    enum class VoiceRange(val label: String, val minHz: Double, val maxHz: Double) {
        ALL("Tümü", 65.0, 950.0),
        MALE("Erkek", 70.0, 480.0),
        FEMALE("Kadın", 145.0, 950.0)
    }

    /**
     * Primary Arel-Ezgi-Uzdilek perde names mapped onto the 53-koma octave starting from Rast = 0.
     */
    private val RAST_BASED_PERDE_MAP = mapOf(
        0 to "Rast",
        1 to "Kaba Nîm Zirgüle+",
        4 to "Nîm Zirgüle",
        5 to "Zirgüle",
        8 to "Dik Zirgüle",
        9 to "Dügâh",
        13 to "Kürdî",
        14 to "Dik Kürdî",
        17 to "Segâh",
        18 to "Bûselik",
        22 to "Çargâh",
        26 to "Nîm Hicaz",
        27 to "Hicaz",
        30 to "Dik Hicaz",
        31 to "Nevâ",
        35 to "Nîm Hisar",
        36 to "Hisar",
        39 to "Dik Hisar",
        40 to "Hüseynî",
        44 to "Acem",
        45 to "Dik Acem",
        48 to "Eviç",
        49 to "Mâhûr",
        52 to "Dik Mâhûr"
    )

    private val DEGREE_LABELS_FROM_KARAR = mapOf(
        0 to "Karar",
        4 to "Küçük 2'li",
        5 to "Artık 2'li-",
        8 to "Eksik 2'li+",
        9 to "2'li (Tanînî)",
        13 to "Küçük 3'lü",
        14 to "Dik Kürdî",
        17 to "Segâh 3'lü",
        18 to "Büyük 3'lü",
        22 to "Tam 4'lü",
        26 to "Artık 4'lü-",
        27 to "Artık 4'lü",
        30 to "Eksik 5'li",
        31 to "Tam 5'li",
        35 to "Küçük 6'lı",
        36 to "Artık 5'li+",
        39 to "Dik 6'lı",
        40 to "Büyük 6'lı",
        44 to "Küçük 7'li",
        45 to "Dik Acem",
        48 to "Mücenneb 7'li",
        49 to "Büyük 7'li"
    )

    private val WESTERN_REF_NAMES = arrayOf(
        "C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"
    )

    /**
     * Converts frequency (Hz) to continuous 53-TET koma position relative to Rast (G3 ≈ 196.0 Hz when A4 = 440 Hz).
     */
    fun freqToContinuousKoma(freqHz: Double, referenceA4Hz: Double = 440.0, ahenkOffsetKoma: Int = 0): Double {
        if (freqHz <= 0.0 || referenceA4Hz <= 0.0) return 0.0
        // Rast (standard Bolahenk G3) is 2 semitones below A3 (A4/2 = 220 Hz)
        val rastRefHz = (referenceA4Hz / 2.0) * 2.0.pow(-2.0 / 12.0)
        val rawKoma = KOMAS_PER_OCTAVE * (ln(freqHz / rastRefHz) / ln(2.0))
        return rawKoma - ahenkOffsetKoma
    }

    /**
     * Wraps any continuous koma value into [0, 53).
     */
    fun wrapKoma(koma: Double): Double {
        val m = koma % KOMAS_PER_OCTAVE
        return if (m < 0.0) m + KOMAS_PER_OCTAVE else m
    }

    fun wrapKomaInt(koma: Int): Int {
        val m = koma % KOMAS_PER_OCTAVE
        return if (m < 0) m + KOMAS_PER_OCTAVE else m
    }

    /**
     * Returns continuous bin index in [0, 106) for half-koma histogram.
     */
    fun komaToBinIndex(koma: Double): Int {
        val wrapped = wrapKoma(koma)
        val idx = (wrapped * 2.0).roundToInt() % BINS_PER_OCTAVE
        return if (idx < 0) idx + BINS_PER_OCTAVE else idx
    }

    /**
     * Returns nearest integer koma [0..52] and signed deviation in komas [-0.5..+0.5].
     */
    fun quantizeKoma(continuousKoma: Double): Pair<Int, Double> {
        val nearest = continuousKoma.roundToInt()
        val deviation = continuousKoma - nearest
        return wrapKomaInt(nearest) to deviation
    }

    /**
     * Returns the closest Arel-Ezgi-Uzdilek perde name and deviation relative to the closest named perde.
     */
    fun getPerdeName(komaClass: Int, octaveShift: Int = 0): String {
        val wrapped = wrapKomaInt(komaClass)
        val exact = RAST_BASED_PERDE_MAP[wrapped]
        if (exact != null) {
            return when {
                octaveShift >= 1 -> when (wrapped) {
                    0 -> "Gerdâniye"
                    9 -> "Muhayyer"
                    13 -> "Sünbüle"
                    17 -> "Tîz Segâh"
                    18 -> "Tîz Bûselik"
                    22 -> "Tîz Çargâh"
                    31 -> "Tîz Nevâ"
                    40 -> "Tîz Hüseynî"
                    else -> "Tîz $exact"
                }
                octaveShift <= -1 -> when (wrapped) {
                    31 -> "Yegâh"
                    40 -> "Hüseynî Aşîran"
                    44 -> "Acemaşîran"
                    48 -> "Irak"
                    49 -> "Geveşt"
                    else -> "Kaba $exact"
                }
                else -> exact
            }
        }
        // Find closest named perde
        var bestKey = 0
        var bestDist = Int.MAX_VALUE
        for (key in RAST_BASED_PERDE_MAP.keys) {
            val d = circularKomaDistance(wrapped, key)
            if (d < bestDist) {
                bestDist = d
                bestKey = key
            }
        }
        val base = RAST_BASED_PERDE_MAP[bestKey] ?: "Rast"
        val signedDiff = signedCircularKomaDiff(wrapped, bestKey)
        val suffix = if (signedDiff > 0) "+${signedDiff}k" else "${signedDiff}k"
        return "$base$suffix"
    }

    /**
     * Formats the exact tonic name (e.g., "Dügâh", "Rast", "Segâh") from a 0..52 koma shift.
     */
    fun getTonicName(tonicKoma: Int): String = getPerdeName(tonicKoma, octaveShift = 0)

    /**
     * Renames a pitch relative to a detected tonic (karar).
     */
    fun getRelativeDegreeLabel(komaClass: Int, tonicKoma: Int): String {
        val rel = wrapKomaInt(komaClass - tonicKoma)
        DEGREE_LABELS_FROM_KARAR[rel]?.let { return it }
        return "+$rel k"
    }

    /**
     * Formats pitch info with octave name and western reference note hint.
     */
    data class KomaReading(
        val freqHz: Double,
        val continuousKoma: Double,
        val komaClass: Int,
        val deviationKoma: Double,
        val perdeName: String,
        val westernNote: String,
        val relativeToTonic: String
    )

    fun analyzeFrequency(
        freqHz: Double,
        referenceA4Hz: Double,
        ahenkOffsetKoma: Int,
        detectedTonicKoma: Int = 0
    ): KomaReading {
        val cont = freqToContinuousKoma(freqHz, referenceA4Hz, ahenkOffsetKoma)
        val (komaClass, dev) = quantizeKoma(cont)
        val oct = floor(cont / KOMAS_PER_OCTAVE).toInt()
        val perde = getPerdeName(komaClass, oct.coerceIn(-1, 1))
        val midi = 69.0 + 12.0 * (ln(freqHz / referenceA4Hz) / ln(2.0))
        val midiRound = midi.roundToInt()
        val wName = WESTERN_REF_NAMES[((midiRound % 12) + 12) % 12] + ((midiRound / 12) - 1)
        val rel = getRelativeDegreeLabel(komaClass, detectedTonicKoma)
        return KomaReading(
            freqHz = freqHz,
            continuousKoma = cont,
            komaClass = komaClass,
            deviationKoma = dev,
            perdeName = perde,
            westernNote = wName,
            relativeToTonic = rel
        )
    }

    fun circularKomaDistance(a: Int, b: Int): Int {
        val d = abs(wrapKomaInt(a) - wrapKomaInt(b))
        return minOf(d, KOMAS_PER_OCTAVE - d)
    }

    fun signedCircularKomaDiff(target: Int, ref: Int): Int {
        var d = wrapKomaInt(target) - wrapKomaInt(ref)
        if (d > KOMAS_PER_OCTAVE / 2) d -= KOMAS_PER_OCTAVE
        if (d < -KOMAS_PER_OCTAVE / 2) d += KOMAS_PER_OCTAVE
        return d
    }

    fun formatDeviation(devKoma: Double): String {
        val rounded = (devKoma * 10.0).roundToInt() / 10.0
        val sign = if (rounded > 0) "+" else ""
        return "$sign${String.format(java.util.Locale.US, "%.1f", rounded)} k"
    }

    /**
     * Converts a 53-koma class into the corresponding frequency around octave 3/4 for audio test or visualization.
     */
    fun komaToFreq(continuousKoma: Double, referenceA4Hz: Double = 440.0): Double {
        val rastRefHz = (referenceA4Hz / 2.0) * 2.0.pow(-2.0 / 12.0)
        return rastRefHz * 2.0.pow(continuousKoma / KOMAS_PER_OCTAVE)
    }
}
