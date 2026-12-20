package com.example.data

import com.example.dsp.KomaSystem

enum class BatchPhase { IDLE, RECORDING, ANALYZING, RESULT }

/**
 * Aggregated statistic for a single quantized 53-koma perde class
 * observed across a completed batch (delayed) analysis recording.
 */
data class BatchNoteStat(
    val komaClass: Int,
    val perdeName: String,
    val totalDurationMs: Long,
    val sharePercent: Int,
    val occurrenceCount: Int,
    val avgSignedDeviation: Double,
    val isAnchor: Boolean = true
)

/**
 * Full-pass retrospective makam analysis report paired with the
 * streaming dynamic prediction captured on the exact same recording.
 */
data class BatchAnalysisReport(
    val totalDurationMs: Long,
    val voicedDurationMs: Long,
    val breathCount: Int,
    val phraseCount: Int,
    val isShortRecording: Boolean,
    val entryRegister: String?,     // "tiz" | "orta" | "karar"
    val seyirDetected: String?,     // "inici" | "cikici" | "cikici-inici"
    val cadencePerdeName: String,
    val cadenceKomaClass: Int,
    val stabilityPercent: Int,
    val avgAbsDeviation: Double,
    val avgSignedDeviation: Double,
    val noteStats: List<BatchNoteStat>,
    val batchTop: List<MakamCandidate>,
    val dynamicTop: List<MakamCandidate>,
    val isAgreement: Boolean,
    val agreementSummary: String,
    val rawHistogram: DoubleArray = DoubleArray(KomaSystem.BINS_PER_OCTAVE),
    val sustainModeLabel: String = SustainFilterMode.ORTA.label,
    val sustainModeSummary: String = SustainFilterMode.ORTA.shortDesc,
    val filteredOrnamentMs: Long = 0L
)

/**
 * UI state for the dedicated "Toplu Analiz" tab.
 */
data class BatchUiState(
    val phase: BatchPhase = BatchPhase.IDLE,
    val elapsedMs: Long = 0L,
    val voicedMs: Long = 0L,
    val currentRmsDb: Double = -96.0,
    val isVoicedNow: Boolean = false,
    val isBreathPause: Boolean = false,
    val breathCount: Int = 0,
    val phraseCount: Int = 0,
    val stableNoteCount: Int = 0,
    val currentPerdeName: String? = null,
    val report: BatchAnalysisReport? = null,
    val isSavedToLearning: Boolean = false,
    val savedMakamName: String? = null,
    val errorHint: String? = null
)
