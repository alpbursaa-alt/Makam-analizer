package com.example.audio

import com.example.data.Makam
import com.example.dsp.KomaSystem

data class SeyirNote(
    val relKoma: Int,
    val beats: Double,
    val velocity: Float = 0.8f,
    val isRest: Boolean = false
)

/**
 * Generates expressive, musically authentic Turkish makam seyir phrases tailored
 * to each makam's scale (dizi), dominant (güçlü), distinctive pitches (ayırt edici),
 * and contour direction (çıkıcı / inici / çıkıcı-inici).
 */
object SeyirComposer {

    fun compose(makam: Makam): List<SeyirNote> {
        val rawScale = if (makam.dizi.isNotEmpty()) {
            makam.dizi.distinct().sorted()
        } else {
            listOf(0, 9, 17, 22, 31, 40, 48, 53)
        }
        val d1 = rawScale.getOrElse(1) { 8 }
        val d2 = rawScale.getOrElse(2) { 13 }
        val d3 = rawScale.getOrElse(3) { 22 }
        val d4 = rawScale.getOrElse(4) { 31 }
        val d5 = rawScale.getOrElse(5) { 40 }
        val d6 = rawScale.getOrElse(6) { 48 }
        val oct = rawScale.last().coerceAtLeast(53)
        val guclu = makam.guclu.takeIf { it > 0 } ?: d4
        val distinct = makam.ayirtedici.firstOrNull { it != 0 && it != guclu } ?: d2

        return when (makam.seyir) {
            "inici" -> listOf(
                // Open boldly in upper octave (Mahur, Muhayyer, Hicazkâr)
                SeyirNote(oct, 1.3, 0.90f),
                SeyirNote(d6, 0.7, 0.80f),
                SeyirNote(d5, 0.85, 0.85f),
                SeyirNote(distinct, 1.0, 0.88f),
                SeyirNote(guclu, 1.5, 0.92f),
                SeyirNote(0, 0.30, 0f, isRest = true),
                SeyirNote(d4, 0.75, 0.82f),
                SeyirNote(d3, 0.80, 0.80f),
                SeyirNote(d2, 0.95, 0.84f),
                SeyirNote(d1, 0.80, 0.78f),
                SeyirNote(0, 2.0, 0.90f)
            )

            "cikici" -> listOf(
                // Grounded start at karar, rising via distinctive pitch to güçlü, resolving home
                SeyirNote(0, 1.1, 0.84f),
                SeyirNote(d1, 0.75, 0.78f),
                SeyirNote(distinct, 1.05, 0.88f),
                SeyirNote(d3, 0.85, 0.82f),
                SeyirNote(guclu, 1.45, 0.92f),
                SeyirNote(0, 0.30, 0f, isRest = true),
                SeyirNote(d5, 0.75, 0.84f),
                SeyirNote(d6, 0.80, 0.86f),
                SeyirNote(oct, 1.15, 0.90f),
                SeyirNote(d5, 0.70, 0.78f),
                SeyirNote(guclu, 0.95, 0.84f),
                SeyirNote(d2, 0.80, 0.80f),
                SeyirNote(d1, 0.85, 0.76f),
                SeyirNote(0, 2.1, 0.88f)
            )

            else -> listOf(
                // Çıkıcı-inici: open near güçlü/middle, visit both registers, settle warmly on karar
                SeyirNote(d2, 0.9, 0.82f),
                SeyirNote(d3, 0.8, 0.84f),
                SeyirNote(guclu, 1.4, 0.92f),
                SeyirNote(d5, 0.8, 0.86f),
                SeyirNote(distinct, 1.05, 0.90f),
                SeyirNote(0, 0.28, 0f, isRest = true),
                SeyirNote(d4, 0.8, 0.84f),
                SeyirNote(d3, 0.75, 0.80f),
                SeyirNote(d1, 0.9, 0.82f),
                SeyirNote(0, 0.85, 0.78f),
                SeyirNote(d1, 0.7, 0.76f),
                SeyirNote(0, 2.1, 0.90f)
            )
        }
    }

    fun noteToHz(
        makam: Makam,
        relKoma: Int,
        referenceA4Hz: Double,
        ahenkOffsetKoma: Int
    ): Double {
        val base = makam.varsayilanKararPerde + ahenkOffsetKoma
        var hz = KomaSystem.komaToFreq((base + relKoma).toDouble(), referenceA4Hz)
        while (hz < 165.0) hz *= 2.0
        while (hz > 760.0) hz *= 0.5
        return hz
    }
}
