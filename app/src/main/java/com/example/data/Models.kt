package com.example.data

import com.example.dsp.KomaSystem
import org.json.JSONArray
import org.json.JSONObject

data class Makam(
    val id: String,
    val ad: String,
    val karar: Int = 0,
    val dizi: List<Int>,
    val agirlik: List<Double>,
    val guclu: Int,
    val seyir: String, // "cikici" | "inici" | "cikici-inici"
    val ayirtedici: List<Int>,
    val varsayilanKararPerde: Int = 0,
    val renkHex: String = "#E5A93C",
    val dogrulanmali: Boolean = false,
    val isCustom: Boolean = false
)

data class PersonalTemplate(
    val makamId: String,
    val histogram: DoubleArray, // length 106 (half-koma resolution relative to karar=0)
    val sessionCount: Int,
    val totalDurationSec: Double,
    val lastUpdatedMs: Long,
    val avgBiasKoma: Double
) {
    val isWellKnown: Boolean get() = totalDurationSec >= 300.0 // 5+ minutes
}

data class MakamCandidate(
    val makam: Makam,
    val tonicKoma: Int,
    val tonicName: String,
    val score: Double, // 0..1 normalized
    val confidencePercent: Int, // 0..100
    val personalWeightUsed: Double
)

enum class ModulationPhase(val label: String) {
    ANA_MAKAM("Ana makam"),
    GECKI_ADAYI("Geçki adayı"),
    GECKI_ONAYLANDI("Geçki onaylandı"),
    DONUS("Ana makama dönüş")
}

data class ModulationSnapshot(
    val phase: ModulationPhase,
    val activeMakam: Makam?,
    val activeTonicKoma: Int,
    val activeTonicName: String,
    val activeConfidence: Int,
    val candidateMakam: Makam?,
    val candidateTonicName: String?,
    val candidateProgress: Float, // 0..1 hysteresis timer progress
    val bannerMessage: String?,
    val initialMakamId: String?,
    val isWarmingUp: Boolean = false,
    val warmupProgress: Float = 1f
)

data class TimelinePoint(
    val timeMs: Long,
    val continuousKoma: Double,
    val perdeName: String,
    val deviationKoma: Double,
    val makamId: String?,
    val colorHex: String
)

data class FeedEntry(
    val id: Long,
    val timestampMs: Long,
    val formattedTime: String,
    val text: String,
    val kind: Kind
) {
    enum class Kind { SEYIR, CANDIDATE, MODULATION, RETURN, INFO }
}

data class SessionSegment(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val detectedMakamId: String,
    val detectedMakamName: String,
    val detectedTonicKoma: Int,
    val confirmedMakamId: String? = null,
    val confirmedMakamName: String? = null,
    val histogram: DoubleArray = DoubleArray(KomaSystem.BINS_PER_OCTAVE),
    val avgAbsDeviation: Double = 0.0,
    val avgSignedDeviation: Double = 0.0,
    val avgConfidence: Int = 0
)

data class ModulationRecord(
    val timeMs: Long,
    val fromMakamName: String,
    val toMakamName: String,
    val isReturn: Boolean
)

enum class PitchEngineMode(val label: String, val desc: String) {
    PYIN_FAST("pYIN (Hızlı · Vokal)", "İnsan sesi için düşük gecikmeli klasik pYIN"),
    HARMONIC_INSTRUMENT("Harmonik pYIN (Çalgı)", "Ud, kanun, ney için doğuşkan ve oktav korumalı mod")
}

enum class AnalysisProfile(
    val label: String,
    val shortDesc: String,
    val pitchAlphaSteady: Double,
    val pitchAlphaJump: Double,
    val medianWindow: Int,
    val silenceResetMs: Long,
    val ornamentMinDwellMs: Long,
    val ornamentBaseWeight: Double,
    val scoreEmaAlpha: Double,
    val initialWarmupMs: Long,
    val warmupMinEnergy: Double,
    val modulationHoldMs: Long,
    val modulationLeadPercent: Double,
    val modulationGraceMs: Long,
    val displayKomaEmaAlpha: Double,
    val displayDevEmaAlpha: Double
) {
    HIZLI(
        label = "Hızlı",
        shortDesc = "Süsleme ve çarpmaları korur",
        pitchAlphaSteady = 0.34,
        pitchAlphaJump = 0.78,
        medianWindow = 5,
        silenceResetMs = 450L,
        ornamentMinDwellMs = 100L,
        ornamentBaseWeight = 0.42,
        scoreEmaAlpha = 0.48,
        initialWarmupMs = 1500L,
        warmupMinEnergy = 6.0,
        modulationHoldMs = 4500L,
        modulationLeadPercent = 12.0,
        modulationGraceMs = 900L,
        displayKomaEmaAlpha = 0.55,
        displayDevEmaAlpha = 0.48
    ),
    DENGELI(
        label = "Dengeli",
        shortDesc = "Doğal akış, sakin geçki",
        pitchAlphaSteady = 0.20,
        pitchAlphaJump = 0.62,
        medianWindow = 7,
        silenceResetMs = 600L,
        ornamentMinDwellMs = 160L,
        ornamentBaseWeight = 0.28,
        scoreEmaAlpha = 0.28,
        initialWarmupMs = 2500L,
        warmupMinEnergy = 11.0,
        modulationHoldMs = 6500L,
        modulationLeadPercent = 15.0,
        modulationGraceMs = 1400L,
        displayKomaEmaAlpha = 0.34,
        displayDevEmaAlpha = 0.28
    ),
    OTURAKLI(
        label = "Oturaklı",
        shortDesc = "En sakin grafik, yüksek kararlılık",
        pitchAlphaSteady = 0.13,
        pitchAlphaJump = 0.48,
        medianWindow = 9,
        silenceResetMs = 750L,
        ornamentMinDwellMs = 240L,
        ornamentBaseWeight = 0.18,
        scoreEmaAlpha = 0.18,
        initialWarmupMs = 4000L,
        warmupMinEnergy = 18.0,
        modulationHoldMs = 9000L,
        modulationLeadPercent = 18.0,
        modulationGraceMs = 2000L,
        displayKomaEmaAlpha = 0.22,
        displayDevEmaAlpha = 0.18
    )
}

/**
 * Three-level sustain-focused note filter ("Asma Kalış Modu") that rejects brief
 * nağme/ornaments, low-confidence wobble frames, and merges vibrato oscillations
 * into a single held anchor pitch across both Live Listen and Batch Analysis.
 */
enum class SustainFilterMode(
    val label: String,
    val shortDesc: String,
    val minHoldMs: Long,
    val mergeKomaTolerance: Double,
    val overshootGraceMs: Long,
    val clusterMergeKomas: Double,
    val confidenceFloorBoost: Double,
    val dominantShareCutoff: Double,
    val dominantTopNotesLimit: Int,
    val shortNoteWeightScale: Double,
    val liveNoiseBinFloorRatio: Double
) {
    HAFIF(
        label = "Hafif",
        shortDesc = "150 ms+ · ±1.6 k",
        minHoldMs = 150L,
        mergeKomaTolerance = 1.6,
        overshootGraceMs = 80L,
        clusterMergeKomas = 1.8,
        confidenceFloorBoost = 0.00,
        dominantShareCutoff = 0.0,
        dominantTopNotesLimit = 10,
        shortNoteWeightScale = 0.25,
        liveNoiseBinFloorRatio = 0.03
    ),
    ORTA(
        label = "Orta",
        shortDesc = "300 ms+ · ±2.6 k",
        minHoldMs = 300L,
        mergeKomaTolerance = 2.6,
        overshootGraceMs = 150L,
        clusterMergeKomas = 2.8,
        confidenceFloorBoost = 0.06,
        dominantShareCutoff = 0.07,
        dominantTopNotesLimit = 7,
        shortNoteWeightScale = 0.02,
        liveNoiseBinFloorRatio = 0.12
    ),
    SIKI(
        label = "Sıkı",
        shortDesc = "480 ms+ · ±3.2 k",
        minHoldMs = 480L,
        mergeKomaTolerance = 3.2,
        overshootGraceMs = 240L,
        clusterMergeKomas = 3.4,
        confidenceFloorBoost = 0.12,
        dominantShareCutoff = 0.10,
        dominantTopNotesLimit = 6,
        shortNoteWeightScale = 0.0,
        liveNoiseBinFloorRatio = 0.20
    )
}

enum class InstrumentType(
    val label: String,
    val subtitle: String,
    val supportsGlissando: Boolean,
    val defaultReverb: Float,
    val defaultVibrato: Float,
    val defaultGlissandoMs: Int
) {
    ARABESK_KEMAN(
        label = "Arabesk Keman",
        subtitle = "Glissando & vibrato",
        supportsGlissando = true,
        defaultReverb = 0.45f,
        defaultVibrato = 0.78f,
        defaultGlissandoMs = 115
    ),
    PIYANO(
        label = "Akustik Piyano",
        subtitle = "53-koma akortlu",
        supportsGlissando = false,
        defaultReverb = 0.34f,
        defaultVibrato = 0.0f,
        defaultGlissandoMs = 0
    ),
    UD(
        label = "Ud",
        subtitle = "Mizraplı sıcak tel",
        supportsGlissando = false,
        defaultReverb = 0.30f,
        defaultVibrato = 0.15f,
        defaultGlissandoMs = 0
    ),
    NEY(
        label = "Ney",
        subtitle = "Nefesli ve sıcak",
        supportsGlissando = true,
        defaultReverb = 0.52f,
        defaultVibrato = 0.48f,
        defaultGlissandoMs = 95
    ),
    KANUN(
        label = "Kanun",
        subtitle = "Parlak çift tel",
        supportsGlissando = false,
        defaultReverb = 0.36f,
        defaultVibrato = 0.0f,
        defaultGlissandoMs = 0
    ),
    TANBUR(
        label = "Tanbur",
        subtitle = "Derin gövde rezonansı",
        supportsGlissando = true,
        defaultReverb = 0.42f,
        defaultVibrato = 0.30f,
        defaultGlissandoMs = 70
    )
}

data class SynthSettings(
    val instrument: InstrumentType = InstrumentType.ARABESK_KEMAN,
    val tempoBpm: Int = 84,
    val reverbAmount: Float = 0.42f,
    val vibratoDepth: Float = 0.65f,
    val glissandoMs: Int = 95
)

data class PlaybackUiState(
    val isPlayingSeyir: Boolean = false,
    val playingMakamId: String? = null,
    val playingMakamName: String? = null,
    val activePerdeName: String? = null,
    val activeKoma: Int? = null,
    val progress: Float = 0f,
    val isDroneActive: Boolean = false,
    val droneMakamName: String? = null
)

data class AppSettings(
    val referenceA4Hz: Double = 440.0,
    val ahenk: KomaSystem.Ahenk = KomaSystem.Ahenk.BOLAHENK,
    val confidenceThreshold: Double = 0.70,
    val shortWindowSec: Double = 4.0,
    val longWindowSec: Double = 24.0,
    val voiceRange: KomaSystem.VoiceRange = KomaSystem.VoiceRange.ALL,
    val pitchEngineMode: PitchEngineMode = PitchEngineMode.PYIN_FAST,
    val analysisProfile: AnalysisProfile = AnalysisProfile.DENGELI,
    val sustainFilterMode: SustainFilterMode = SustainFilterMode.ORTA,
    val vibratoSmoothing: Boolean = true,
    val saveRawAudio: Boolean = false,
    val calibrationBiasKoma: Double = 0.0,
    val perKomaBias: DoubleArray = DoubleArray(KomaSystem.KOMAS_PER_OCTAVE),
    val calibratedMinHz: Double = 0.0,
    val calibratedMaxHz: Double = 0.0,
    val isCalibrated: Boolean = false,
    val synth: SynthSettings = SynthSettings()
)

object JsonCodec {
    fun doubleArrayToJson(arr: DoubleArray): String {
        val ja = JSONArray()
        for (v in arr) {
            ja.put(String.format(java.util.Locale.US, "%.5f", v).toDouble())
        }
        return ja.toString()
    }

    fun jsonToDoubleArray(json: String, expectedSize: Int = KomaSystem.BINS_PER_OCTAVE): DoubleArray {
        val out = DoubleArray(expectedSize)
        try {
            val ja = JSONArray(json)
            val n = minOf(ja.length(), expectedSize)
            for (i in 0 until n) out[i] = ja.optDouble(i, 0.0)
        } catch (_: Exception) {
        }
        return out
    }

    fun intListToJson(list: List<Int>): String = JSONArray(list).toString()

    fun jsonToIntList(json: String): List<Int> {
        val out = mutableListOf<Int>()
        try {
            val ja = JSONArray(json)
            for (i in 0 until ja.length()) out.add(ja.optInt(i))
        } catch (_: Exception) {
        }
        return out
    }

    fun doubleListToJson(list: List<Double>): String = JSONArray(list).toString()

    fun jsonToDoubleList(json: String): List<Double> {
        val out = mutableListOf<Double>()
        try {
            val ja = JSONArray(json)
            for (i in 0 until ja.length()) out.add(ja.optDouble(i, 0.5))
        } catch (_: Exception) {
        }
        return out
    }

    fun segmentsToJson(segments: List<SessionSegment>): String {
        val ja = JSONArray()
        for (s in segments) {
            ja.put(JSONObject().apply {
                put("id", s.id)
                put("startMs", s.startMs)
                put("endMs", s.endMs)
                put("detectedMakamId", s.detectedMakamId)
                put("detectedMakamName", s.detectedMakamName)
                put("detectedTonicKoma", s.detectedTonicKoma)
                put("confirmedMakamId", s.confirmedMakamId ?: JSONObject.NULL)
                put("confirmedMakamName", s.confirmedMakamName ?: JSONObject.NULL)
                put("avgAbsDeviation", s.avgAbsDeviation)
                put("avgSignedDeviation", s.avgSignedDeviation)
                put("avgConfidence", s.avgConfidence)
            })
        }
        return ja.toString()
    }

    fun jsonToSegments(json: String): List<SessionSegment> {
        val out = mutableListOf<SessionSegment>()
        try {
            val ja = JSONArray(json)
            for (i in 0 until ja.length()) {
                val o = ja.getJSONObject(i)
                out.add(
                    SessionSegment(
                        id = o.optString("id"),
                        startMs = o.optLong("startMs"),
                        endMs = o.optLong("endMs"),
                        detectedMakamId = o.optString("detectedMakamId"),
                        detectedMakamName = o.optString("detectedMakamName"),
                        detectedTonicKoma = o.optInt("detectedTonicKoma"),
                        confirmedMakamId = if (o.isNull("confirmedMakamId")) null else o.optString("confirmedMakamId"),
                        confirmedMakamName = if (o.isNull("confirmedMakamName")) null else o.optString("confirmedMakamName"),
                        avgAbsDeviation = o.optDouble("avgAbsDeviation", 0.0),
                        avgSignedDeviation = o.optDouble("avgSignedDeviation", 0.0),
                        avgConfidence = o.optInt("avgConfidence", 0)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun modulationsToJson(mods: List<ModulationRecord>): String {
        val ja = JSONArray()
        for (m in mods) {
            ja.put(JSONObject().apply {
                put("timeMs", m.timeMs)
                put("from", m.fromMakamName)
                put("to", m.toMakamName)
                put("isReturn", m.isReturn)
            })
        }
        return ja.toString()
    }

    fun jsonToModulations(json: String): List<ModulationRecord> {
        val out = mutableListOf<ModulationRecord>()
        try {
            val ja = JSONArray(json)
            for (i in 0 until ja.length()) {
                val o = ja.getJSONObject(i)
                out.add(
                    ModulationRecord(
                        timeMs = o.optLong("timeMs"),
                        fromMakamName = o.optString("from"),
                        toMakamName = o.optString("to"),
                        isReturn = o.optBoolean("isReturn", false)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun makamsToJson(makams: List<Makam>): String {
        val ja = JSONArray()
        for (m in makams) {
            ja.put(JSONObject().apply {
                put("id", m.id)
                put("ad", m.ad)
                put("karar", m.karar)
                put("dizi", JSONArray(m.dizi))
                put("agirlik", JSONArray(m.agirlik))
                put("guclu", m.guclu)
                put("seyir", m.seyir)
                put("ayirtedici", JSONArray(m.ayirtedici))
                put("varsayilanKararPerde", m.varsayilanKararPerde)
                put("renkHex", m.renkHex)
                put("dogrulanmali", m.dogrulanmali)
                put("isCustom", m.isCustom)
            })
        }
        return ja.toString(2)
    }

    fun jsonToMakams(json: String): List<Makam> {
        val out = mutableListOf<Makam>()
        val ja = JSONArray(json)
        for (i in 0 until ja.length()) {
            val o = ja.getJSONObject(i)
            val diziArr = o.optJSONArray("dizi") ?: JSONArray()
            val dizi = (0 until diziArr.length()).map { diziArr.optInt(it) }
            val agirlikArr = o.optJSONArray("agirlik") ?: JSONArray()
            val agirlik = if (agirlikArr.length() == dizi.size) {
                (0 until agirlikArr.length()).map { agirlikArr.optDouble(it, 0.5) }
            } else {
                dizi.map { if (it == 0) 1.0 else 0.5 }
            }
            val ayirtArr = o.optJSONArray("ayirtedici") ?: JSONArray()
            val ayirt = (0 until ayirtArr.length()).map { ayirtArr.optInt(it) }
            out.add(
                Makam(
                    id = o.getString("id"),
                    ad = o.getString("ad"),
                    karar = o.optInt("karar", 0),
                    dizi = dizi,
                    agirlik = agirlik,
                    guclu = o.optInt("guclu", 31),
                    seyir = o.optString("seyir", "cikici-inici"),
                    ayirtedici = ayirt,
                    varsayilanKararPerde = o.optInt("varsayilanKararPerde", 0),
                    renkHex = o.optString("renkHex", "#E5A93C"),
                    dogrulanmali = o.optBoolean("dogrulanmali", false),
                    isCustom = o.optBoolean("isCustom", false)
                )
            )
        }
        return out
    }
}

fun formatDurationMmSs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(java.util.Locale.US, "%02d:%02d", min, sec)
}
