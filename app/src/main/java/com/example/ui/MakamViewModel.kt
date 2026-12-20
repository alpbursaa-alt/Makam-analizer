package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioEngine
import com.example.audio.AudioFileDecoder
import com.example.audio.FilePlayerController
import com.example.audio.FilePlayerState
import com.example.audio.MakamSynthesizer
import com.example.audio.SeyirComposer
import com.example.data.AnalysisProfile
import com.example.data.AppSettings
import com.example.data.BatchPhase
import com.example.data.BatchUiState
import com.example.data.FeedEntry
import com.example.data.InstrumentType
import com.example.data.JsonCodec
import com.example.data.Makam
import com.example.data.MakamCandidate
import com.example.data.MakamRepository
import com.example.data.ModulationPhase
import com.example.data.ModulationRecord
import com.example.data.ModulationSnapshot
import com.example.data.PersonalTemplate
import com.example.data.PlaybackUiState
import com.example.data.PreferencesManager
import com.example.data.SessionSegment
import com.example.data.SustainFilterMode
import com.example.data.SynthSettings
import com.example.data.TimelinePoint
import com.example.data.db.AppDatabase
import com.example.data.db.LearningEventEntity
import com.example.data.db.SessionEntity
import com.example.dsp.KomaSystem
import com.example.dsp.PitchFrame
import com.example.dsp.SustainGate
import com.example.engine.BatchMakamAnalyzer
import com.example.engine.MakamClassifier
import com.example.engine.ModulationTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class AnalysisMode { IDLE, LIVE_MIC, FILE_ANALYSIS, TEACH, CALIBRATION, BATCH }

data class PendingFeedback(
    val sourceType: String,
    val startedAtMs: Long,
    val durationMs: Long,
    val segments: List<SessionSegment>,
    val modulations: List<ModulationRecord>,
    val sessionHistogram: DoubleArray,
    val avgAbsDeviation: Double,
    val avgSignedDeviation: Double = 0.0,
    val primaryTonicKoma: Int,
    val primaryTonicName: String,
    val savedAudioPath: String?
)

data class SessionSummaryUi(
    val primaryMakamName: String,
    val primaryTonicName: String,
    val durationMs: Long,
    val segments: List<SessionSegment>,
    val modulations: List<ModulationRecord>,
    val avgAbsDeviation: Double,
    val usedKomaClasses: List<Int>,
    val sessionHistogram: DoubleArray
)

data class LiveUiState(
    val mode: AnalysisMode = AnalysisMode.IDLE,
    val elapsedMs: Long = 0L,
    val fileProgress: Float = 0f,
    val fileName: String? = null,
    val currentReading: KomaSystem.KomaReading? = null,
    val currentConfidence: Double = 0.0,
    val currentRmsDb: Double = -96.0,
    val isVoicedNow: Boolean = false,
    val isSustainLocked: Boolean = false,
    val pendingHoldProgress: Float = 0f,
    val isNoisyEnvironment: Boolean = false,
    val isDroneActive: Boolean = false,
    val droneMakamName: String? = null,
    val isPlayingSeyir: Boolean = false,
    val topCandidates: List<MakamCandidate> = emptyList(),
    val modulation: ModulationSnapshot = ModulationSnapshot(
        phase = ModulationPhase.ANA_MAKAM,
        activeMakam = null,
        activeTonicKoma = 0,
        activeTonicName = "—",
        activeConfidence = 0,
        candidateMakam = null,
        candidateTonicName = null,
        candidateProgress = 0f,
        bannerMessage = null,
        initialMakamId = null
    ),
    val timeline: List<TimelinePoint> = emptyList(),
    val liveHistogram: DoubleArray = DoubleArray(KomaSystem.BINS_PER_OCTAVE),
    val feed: List<FeedEntry> = emptyList(),
    val teachTargetMakam: Makam? = null,
    val teachElapsedSec: Int = 0,
    val teachGoalSec: Int = 60,
    val calibrationElapsedSec: Int = 0,
    val errorMessage: String? = null,
    val statusToast: String? = null,
    val pendingUndoEvent: LearningEventEntity? = null
)

class MakamViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    val repository = MakamRepository(application, database.appDao())
    private val prefs = PreferencesManager(application)
    private val audioEngine = AudioEngine(application)
    private val fileDecoder = AudioFileDecoder(application)
    private val synthesizer = MakamSynthesizer()
    private val filePlayer = FilePlayerController(application)
    private val classifier = MakamClassifier()
    private val modulationTracker = ModulationTracker(minHoldMs = 6500L, minLeadMarginPercent = 15.0)
    private val liveSustainGate = SustainGate()
    private val batchSustainGate = SustainGate()

    val settings: StateFlow<AppSettings> = prefs.settings
    val filePlayerState: StateFlow<FilePlayerState> = filePlayer.state
    val makams: StateFlow<List<Makam>> = repository.makamsFlow.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList()
    )
    val personalTemplates: StateFlow<Map<String, PersonalTemplate>> = repository.personalTemplatesFlow.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyMap()
    )
    val learningEvents: StateFlow<List<LearningEventEntity>> = repository.learningEventsFlow.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList()
    )
    val sessions: StateFlow<List<SessionEntity>> = repository.sessionsFlow.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList()
    )

    private val _liveState = MutableStateFlow(LiveUiState())
    val liveState: StateFlow<LiveUiState> = _liveState.asStateFlow()

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    private val _pendingFeedback = MutableStateFlow<PendingFeedback?>(null)
    val pendingFeedback: StateFlow<PendingFeedback?> = _pendingFeedback.asStateFlow()

    private val _lastSummary = MutableStateFlow<SessionSummaryUi?>(null)
    val lastSummary: StateFlow<SessionSummaryUi?> = _lastSummary.asStateFlow()

    private val _batchState = MutableStateFlow(BatchUiState())
    val batchState: StateFlow<BatchUiState> = _batchState.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val analysisDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val sessionGeneration = AtomicLong(0L)
    private val seyirPlayToken = AtomicLong(0L)

    // Isolated batch recording state (accessed strictly on analysisDispatcher)
    private val batchFrames = ArrayList<PitchFrame>(2048)
    private val batchDynamicClassifier = MakamClassifier()
    private var batchLastDynamicTop: List<MakamCandidate> = emptyList()
    private var batchLastDynamicClassifyMs: Long = -1000L
    private var batchStartedAtMs: Long = 0L
    private var batchLastVoicedTsMs: Long = -1L
    private var batchVoicedMs: Long = 0L
    private var batchBreathCount: Int = 0
    private var batchPhraseCount: Int = 0
    private var batchStableNoteCount: Int = 0
    private var batchPrevLocked: Boolean = false
    private var batchPrevDwellMs: Long = 0L
    private var batchLastUiUpdateMs: Long = -100L

    private var activeJob: Job? = null
    private var sessionStartedAtMs: Long = 0L
    private var lastClassifyTsMs: Long = -1000L
    private var lastTimelineTsMs: Long = -100L
    private var lastUiUpdateTsMs: Long = -100L
    private var consecutiveNoisyFrames: Int = 0
    private var displayStage1Koma: Double = Double.NaN
    private var displaySmoothedKoma: Double = Double.NaN
    private var displaySmoothedDev: Double = 0.0
    private var lastDisplayVoicedTsMs: Long = -1L
    private val timelineBuffer = ArrayDeque<TimelinePoint>(400)

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
        }
    }

    private fun resetAnalysisStateLocked() {
        classifier.reset()
        modulationTracker.reset()
        liveSustainGate.reset()
        timelineBuffer.clear()
        consecutiveNoisyFrames = 0
        sessionStartedAtMs = System.currentTimeMillis()
        lastClassifyTsMs = -1000L
        lastTimelineTsMs = -100L
        lastUiUpdateTsMs = -100L
        displayStage1Koma = Double.NaN
        displaySmoothedKoma = Double.NaN
        displaySmoothedDev = 0.0
        lastDisplayVoicedTsMs = -1L
    }

    fun startLiveMic() {
        stopCurrentSession(openFeedback = false)
        val myGen = sessionGeneration.incrementAndGet()

        _liveState.update {
            it.copy(
                mode = AnalysisMode.LIVE_MIC,
                elapsedMs = 0L,
                timeline = emptyList(),
                feed = emptyList(),
                topCandidates = emptyList(),
                isNoisyEnvironment = false,
                errorMessage = null
            )
        }

        activeJob = viewModelScope.launch(analysisDispatcher) {
            if (sessionGeneration.get() != myGen) return@launch
            resetAnalysisStateLocked()
            try {
                audioEngine.capturePitchStream(
                    confidenceThresholdProvider = {
                        (settings.value.confidenceThreshold + settings.value.sustainFilterMode.confidenceFloorBoost)
                            .coerceAtMost(0.92)
                    },
                    voiceRangeProvider = { settings.value.voiceRange },
                    engineModeProvider = { settings.value.pitchEngineMode },
                    vibratoSmoothingProvider = { settings.value.vibratoSmoothing },
                    analysisProfileProvider = { settings.value.analysisProfile },
                    saveRawAudio = settings.value.saveRawAudio
                ).collect { frame ->
                    if (sessionGeneration.get() != myGen) return@collect
                    handlePitchFrame(frame, AnalysisMode.LIVE_MIC, fileProgress = 0f)
                }
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                if (sessionGeneration.get() == myGen) {
                    _liveState.update {
                        it.copy(
                            mode = AnalysisMode.IDLE,
                            errorMessage = e.message ?: "Mikrofon akışı sırasında hata oluştu."
                        )
                    }
                }
            }
        }
    }

    fun analyzeAudioFile(uri: Uri, displayName: String?) {
        stopCurrentSession(openFeedback = false)
        val myGen = sessionGeneration.incrementAndGet()

        // Prepare synchronized audio player for post/live listening
        filePlayer.load(uri, displayName)

        _liveState.update {
            it.copy(
                mode = AnalysisMode.FILE_ANALYSIS,
                fileName = displayName ?: "Ses dosyası",
                fileProgress = 0f,
                timeline = emptyList(),
                feed = emptyList(),
                topCandidates = emptyList(),
                errorMessage = null
            )
        }

        activeJob = viewModelScope.launch(analysisDispatcher) {
            if (sessionGeneration.get() != myGen) return@launch
            resetAnalysisStateLocked()
            try {
                val cfg = settings.value
                val finalDurationMs = fileDecoder.analyzeAudioFile(
                    uri = uri,
                    confidenceThreshold = (cfg.confidenceThreshold + cfg.sustainFilterMode.confidenceFloorBoost)
                        .coerceAtMost(0.92),
                    voiceRange = cfg.voiceRange,
                    engineMode = cfg.pitchEngineMode,
                    vibratoSmoothing = cfg.vibratoSmoothing,
                    analysisProfile = cfg.analysisProfile
                ) { dp ->
                    if (sessionGeneration.get() != myGen) return@analyzeAudioFile
                    val f = dp.frame
                    if (f != null) {
                        kotlinx.coroutines.withContext(analysisDispatcher) {
                            if (sessionGeneration.get() == myGen) {
                                handlePitchFrame(f, AnalysisMode.FILE_ANALYSIS, fileProgress = dp.progress)
                            }
                        }
                    } else {
                        _liveState.update { it.copy(fileProgress = dp.progress, elapsedMs = dp.totalDurationMs) }
                    }
                }
                if (sessionGeneration.get() == myGen) {
                    finalizeAndPromptFeedbackLocked(
                        sourceType = "file",
                        endTimestampMs = finalDurationMs.coerceAtLeast(_liveState.value.elapsedMs),
                        savedAudioPath = null
                    )
                }
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                if (sessionGeneration.get() == myGen) {
                    _liveState.update {
                        it.copy(
                            mode = AnalysisMode.IDLE,
                            errorMessage = e.message ?: "Ses dosyası çözümlenemedi."
                        )
                    }
                }
            }
        }
    }

    fun toggleFilePlayPause() {
        filePlayer.togglePlayPause(viewModelScope)
    }

    fun seekFileTo(ms: Long) {
        filePlayer.seekTo(ms)
    }

    fun closeFilePlayer() {
        filePlayer.release()
    }

    fun toggleDrone(targetMakam: Makam? = null) {
        if (_liveState.value.isDroneActive) {
            synthesizer.stopDrone()
            _liveState.update { it.copy(isDroneActive = false, droneMakamName = null) }
            _playbackState.update { it.copy(isDroneActive = false, droneMakamName = null) }
            return
        }
        val activeMod = _liveState.value.modulation
        val kararKoma = targetMakam?.varsayilanKararPerde
            ?: if (activeMod.activeMakam != null) activeMod.activeTonicKoma else 9 // default Dügâh
        val label = targetMakam?.ad ?: activeMod.activeMakam?.ad ?: KomaSystem.getTonicName(kararKoma)
        val cfg = settings.value
        _liveState.update { it.copy(isDroneActive = true, droneMakamName = label) }
        _playbackState.update { it.copy(isDroneActive = true, droneMakamName = label) }
        synthesizer.startDrone(
            scope = viewModelScope,
            kararKoma = kararKoma,
            referenceA4Hz = cfg.referenceA4Hz,
            ahenkOffsetKoma = cfg.ahenk.offsetKoma,
            reverbAmount = cfg.synth.reverbAmount
        ) {
            _liveState.update { it.copy(isDroneActive = false, droneMakamName = null) }
            _playbackState.update { it.copy(isDroneActive = false, droneMakamName = null) }
        }
    }

    fun selectInstrument(type: InstrumentType) {
        prefs.update { app ->
            app.copy(
                synth = app.synth.copy(
                    instrument = type,
                    reverbAmount = type.defaultReverb,
                    vibratoDepth = type.defaultVibrato,
                    glissandoMs = type.defaultGlissandoMs
                )
            )
        }
    }

    fun updateSynthSettings(transform: (SynthSettings) -> SynthSettings) {
        prefs.update { app -> app.copy(synth = transform(app.synth)) }
    }

    fun stopSampleSeyir() {
        seyirPlayToken.incrementAndGet()
        synthesizer.stopSeyir()
        _liveState.update { it.copy(isPlayingSeyir = false) }
        _playbackState.update {
            it.copy(
                isPlayingSeyir = false,
                playingMakamId = null,
                playingMakamName = null,
                activePerdeName = null,
                activeKoma = null,
                progress = 0f
            )
        }
    }

    fun playSampleSeyir(makam: Makam) {
        val current = _playbackState.value
        if (current.isPlayingSeyir && current.playingMakamId == makam.id) {
            stopSampleSeyir()
            return
        }
        val myToken = seyirPlayToken.incrementAndGet()
        val cfg = settings.value
        _liveState.update { it.copy(isPlayingSeyir = true) }
        _playbackState.update {
            it.copy(
                isPlayingSeyir = true,
                playingMakamId = makam.id,
                playingMakamName = makam.ad,
                activePerdeName = null,
                activeKoma = null,
                progress = 0f
            )
        }
        synthesizer.playSampleSeyir(
            scope = viewModelScope,
            makam = makam,
            synthSettings = cfg.synth,
            referenceA4Hz = cfg.referenceA4Hz,
            ahenkOffsetKoma = cfg.ahenk.offsetKoma,
            onProgress = { perdeName, relKoma, progress ->
                if (seyirPlayToken.get() == myToken) {
                    _playbackState.update {
                        if (it.playingMakamId == makam.id) {
                            it.copy(
                                activePerdeName = perdeName,
                                activeKoma = relKoma,
                                progress = progress
                            )
                        } else it
                    }
                }
            }
        ) {
            if (seyirPlayToken.get() == myToken) {
                _liveState.update { it.copy(isPlayingSeyir = false) }
                _playbackState.update {
                    if (it.playingMakamId == makam.id) {
                        it.copy(
                            isPlayingSeyir = false,
                            playingMakamId = null,
                            playingMakamName = null,
                            activePerdeName = null,
                            activeKoma = null,
                            progress = 0f
                        )
                    } else it
                }
            }
        }
    }

    fun startKeyboard() {
        synthesizer.startKeyboardEngine(
            scope = viewModelScope,
            synthSettingsProvider = { settings.value.synth }
        )
    }

    fun stopKeyboard() {
        synthesizer.stopKeyboardEngine()
    }

    fun playKeyboardNote(makam: Makam, relKoma: Int, isSlide: Boolean) {
        val cfg = settings.value
        val hz = SeyirComposer.noteToHz(makam, relKoma, cfg.referenceA4Hz, cfg.ahenk.offsetKoma)
        synthesizer.triggerKeyNote(keyId = relKoma, freqHz = hz, velocity = 0.88f, isSlide = isSlide)
    }

    fun releaseKeyboardNote(relKoma: Int) {
        synthesizer.releaseKeyNote(relKoma)
    }

    fun startTeachMode(makam: Makam, goalSec: Int = 60) {
        stopCurrentSession(openFeedback = false)
        val myGen = sessionGeneration.incrementAndGet()

        _liveState.update {
            it.copy(
                mode = AnalysisMode.TEACH,
                teachTargetMakam = makam,
                teachGoalSec = goalSec,
                teachElapsedSec = 0,
                timeline = emptyList()
            )
        }

        activeJob = viewModelScope.launch(analysisDispatcher) {
            if (sessionGeneration.get() != myGen) return@launch
            resetAnalysisStateLocked()
            try {
                audioEngine.capturePitchStream(
                    confidenceThresholdProvider = { settings.value.confidenceThreshold },
                    voiceRangeProvider = { settings.value.voiceRange },
                    engineModeProvider = { settings.value.pitchEngineMode },
                    vibratoSmoothingProvider = { settings.value.vibratoSmoothing },
                    analysisProfileProvider = { settings.value.analysisProfile },
                    saveRawAudio = false
                ).collect { frame ->
                    if (sessionGeneration.get() != myGen) return@collect
                    handleTeachFrame(frame, makam)
                }
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                if (sessionGeneration.get() == myGen) {
                    _liveState.update {
                        it.copy(
                            mode = AnalysisMode.IDLE,
                            errorMessage = e.message ?: "Öğret modu başlatılamadı."
                        )
                    }
                }
            }
        }
    }

    fun finishTeachModeAndSave() {
        val target = _liveState.value.teachTargetMakam
        val fallbackElapsedSec = _liveState.value.elapsedMs / 1000.0
        stopCurrentSession(openFeedback = false)

        if (target == null) {
            showToast("Yeterli ses verisi toplanamadı. En az birkaç saniye okuyun.")
            return
        }

        // Snapshot histogram, duration, bias, and align to target makam's detected KARAR
        // (not the raw peak bin, which is often güçlü rather than karar).
        viewModelScope.launch(analysisDispatcher) {
            val rawHist = classifier.getSessionHistogramCopy()
            val durationSec = classifier.getTotalVoicedSeconds().coerceAtLeast(fallbackElapsedSec)
            val bias = classifier.getAverageSignedDeviation()
            if (rawHist.sum() < 5.0) {
                showToast("Yeterli ses verisi toplanamadı. En az birkaç saniye okuyun.")
                return@launch
            }
            val detectedTonicKoma = classifier.classify(
                makams = listOf(target),
                personalTemplates = emptyMap(),
                useShortWindow = false,
                profile = settings.value.analysisProfile
            ).firstOrNull()?.tonicKoma ?: target.varsayilanKararPerde
            val alignedHist = shiftHistogram(rawHist, detectedTonicKoma * 2)

            repository.recordLearningEvent(
                makam = target,
                histogram = alignedHist,
                durationSec = durationSec.coerceAtLeast(10.0),
                weightMultiplier = 1.5,
                avgBiasKoma = bias,
                source = "ogret"
            )
            val updatedEvents = learningEvents.value.filter { it.makamId == target.id }
            val count = updatedEvents.size + 1
            val totalSec = updatedEvents.sumOf { it.durationSec } + durationSec
            val totalMin = (totalSec / 60.0).toInt().coerceAtLeast(1)
            val msg = if (totalSec >= 300.0) {
                "${target.ad} şablonun $count. kez güncellendi (toplam $totalMin dk) · Bu makamı artık daha iyi tanıyorum"
            } else {
                "${target.ad} şablonun $count. kez güncellendi (toplam $totalMin dk)"
            }
            showToast(msg)
        }
    }

    fun applySuggestedWeightsForMakam(makam: Makam) {
        val tpl = personalTemplates.value[makam.id] ?: return
        val refined = MakamClassifier.suggestRefinedWeights(makam, tpl)
        if (refined.isEmpty()) return
        saveMakam(makam.copy(agirlik = refined, dogrulanmali = false))
        showToast("${makam.ad} ağırlıkları kişisel verinle güncellendi ve doğrulandı.")
    }

    fun startCalibration20s() {
        stopCurrentSession(openFeedback = false)
        val myGen = sessionGeneration.incrementAndGet()
        _liveState.update {
            it.copy(
                mode = AnalysisMode.CALIBRATION,
                calibrationElapsedSec = 0
            )
        }
        activeJob = viewModelScope.launch(analysisDispatcher) {
            if (sessionGeneration.get() != myGen) return@launch
            resetAnalysisStateLocked()
            try {
                audioEngine.capturePitchStream(
                    confidenceThresholdProvider = { settings.value.confidenceThreshold },
                    voiceRangeProvider = { KomaSystem.VoiceRange.ALL },
                    engineModeProvider = { settings.value.pitchEngineMode },
                    vibratoSmoothingProvider = { settings.value.vibratoSmoothing },
                    analysisProfileProvider = { settings.value.analysisProfile },
                    saveRawAudio = false
                ).collect { frame ->
                    if (sessionGeneration.get() != myGen) return@collect
                    val elapsedSec = (frame.timestampMs / 1000L).toInt()
                    val cfg = settings.value
                    var reading: KomaSystem.KomaReading? = null
                    if (frame.isVoiced) {
                        reading = KomaSystem.analyzeFrequency(
                            frame.freqHz, cfg.referenceA4Hz, cfg.ahenk.offsetKoma
                        )
                        classifier.addObservation(
                            frame.timestampMs,
                            frame.freqHz,
                            frame.confidence,
                            reading.continuousKoma,
                            reading.deviationKoma
                        )
                    }
                    _liveState.update {
                        it.copy(
                            elapsedMs = frame.timestampMs,
                            calibrationElapsedSec = elapsedSec.coerceAtMost(20),
                            currentReading = reading ?: it.currentReading,
                            isVoicedNow = frame.isVoiced,
                            currentRmsDb = frame.rmsDb
                        )
                    }
                    if (elapsedSec >= 20) {
                        completeCalibrationLocked(myGen)
                    }
                }
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                if (sessionGeneration.get() == myGen) {
                    _liveState.update {
                        it.copy(mode = AnalysisMode.IDLE, errorMessage = e.message)
                    }
                }
            }
        }
    }

    private fun completeCalibrationLocked(myGen: Long) {
        if (sessionGeneration.get() != myGen) return
        sessionGeneration.incrementAndGet()
        val bias = classifier.getAverageSignedDeviation().coerceIn(-1.5, 1.5)
        val perKomaMap = classifier.getMeasuredPerKomaBias()
        val calibratedCount = perKomaMap.count { kotlin.math.abs(it) > 0.02 }
        val (minHz, maxHz) = classifier.getObservedRangeHz()
        activeJob?.cancel()
        activeJob = null
        _liveState.update { it.copy(mode = AnalysisMode.IDLE) }

        if (maxHz > minHz && minHz > 0.0) {
            prefs.update {
                it.copy(
                    calibrationBiasKoma = bias,
                    perKomaBias = perKomaMap,
                    calibratedMinHz = minHz,
                    calibratedMaxHz = maxHz,
                    isCalibrated = true
                )
            }
            val sign = if (bias >= 0) "+" else ""
            showToast("Kalibrasyon tamamlandı · $calibratedCount perde haritalandı (ort. ${sign}${String.format(Locale.US, "%.2f", bias)} k)")
        } else {
            showToast("Kalibrasyon için yeterli ses algılanamadı.")
        }
    }

    fun stopCurrentSession(openFeedback: Boolean = true) {
        val prevMode = _liveState.value.mode
        val endMs = _liveState.value.elapsedMs
        val savedPath = audioEngine.lastSavedAudioPath
        sessionGeneration.incrementAndGet()
        activeJob?.cancel()
        activeJob = null

        if (openFeedback && (prevMode == AnalysisMode.LIVE_MIC || prevMode == AnalysisMode.FILE_ANALYSIS) && endMs >= 2500L) {
            val sourceType = if (prevMode == AnalysisMode.FILE_ANALYSIS) "file" else "mic"
            val audioPath = if (settings.value.saveRawAudio) savedPath else null
            // Serialized on analysisDispatcher (FIFO) so it runs strictly after any in-flight frame
            // and strictly before any subsequent session's reset.
            viewModelScope.launch(analysisDispatcher) {
                finalizeAndPromptFeedbackLocked(
                    sourceType = sourceType,
                    endTimestampMs = endMs,
                    savedAudioPath = audioPath
                )
            }
        } else {
            if (!settings.value.saveRawAudio && savedPath != null) {
                try { File(savedPath).delete() } catch (_: Exception) {}
            }
            if (prevMode == AnalysisMode.BATCH && _batchState.value.phase == BatchPhase.RECORDING) {
                _batchState.update { it.copy(phase = BatchPhase.IDLE, isVoicedNow = false, isBreathPause = false) }
            }
            _liveState.update { it.copy(mode = AnalysisMode.IDLE, isNoisyEnvironment = false) }
        }
    }

    private fun resetBatchAccumulatorsLocked() {
        batchFrames.clear()
        batchDynamicClassifier.reset()
        batchSustainGate.reset()
        batchLastDynamicTop = emptyList()
        batchLastDynamicClassifyMs = -1000L
        batchStartedAtMs = System.currentTimeMillis()
        batchLastVoicedTsMs = -1L
        batchVoicedMs = 0L
        batchBreathCount = 0
        batchPhraseCount = 0
        batchStableNoteCount = 0
        batchPrevLocked = false
        batchPrevDwellMs = 0L
        batchLastUiUpdateMs = -100L
    }

    fun startBatchAnalysis() {
        stopCurrentSession(openFeedback = false)
        val myGen = sessionGeneration.incrementAndGet()

        _liveState.update { it.copy(mode = AnalysisMode.BATCH, errorMessage = null) }
        _batchState.value = BatchUiState(phase = BatchPhase.RECORDING)

        activeJob = viewModelScope.launch(analysisDispatcher) {
            if (sessionGeneration.get() != myGen) return@launch
            resetBatchAccumulatorsLocked()
            try {
                audioEngine.capturePitchStream(
                    confidenceThresholdProvider = {
                        (settings.value.confidenceThreshold + settings.value.sustainFilterMode.confidenceFloorBoost)
                            .coerceAtMost(0.92)
                    },
                    voiceRangeProvider = { settings.value.voiceRange },
                    engineModeProvider = { settings.value.pitchEngineMode },
                    vibratoSmoothingProvider = { settings.value.vibratoSmoothing },
                    analysisProfileProvider = { settings.value.analysisProfile },
                    saveRawAudio = false
                ).collect { frame ->
                    if (sessionGeneration.get() != myGen) return@collect
                    handleBatchFrameLocked(frame)
                }
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                if (sessionGeneration.get() == myGen) {
                    _batchState.update {
                        it.copy(
                            phase = BatchPhase.IDLE,
                            isVoicedNow = false,
                            isBreathPause = false,
                            errorHint = e.message ?: "Mikrofon akışı sırasında hata oluştu."
                        )
                    }
                    _liveState.update {
                        it.copy(
                            mode = AnalysisMode.IDLE,
                            errorMessage = e.message ?: "Mikrofon akışı sırasında hata oluştu."
                        )
                    }
                }
            }
        }
    }

    private fun handleBatchFrameLocked(frame: PitchFrame) {
        // Cap raw frame storage at ~3 minutes (18,000 frames @ 100 Hz) to keep memory bounded
        if (batchFrames.size < 18_000) {
            batchFrames.add(frame)
        }

        val cfg = settings.value
        val isBreathNow = !frame.isVoiced || frame.isNoisy
        var currentPerde: String? = null

        if (!isBreathNow && frame.freqHz > 0.0) {
            val reading = KomaSystem.analyzeFrequency(
                freqHz = frame.freqHz,
                referenceA4Hz = cfg.referenceA4Hz,
                ahenkOffsetKoma = cfg.ahenk.offsetKoma
            )
            currentPerde = reading.perdeName

            val gapMs = if (batchLastVoicedTsMs >= 0L) (frame.timestampMs - batchLastVoicedTsMs).coerceAtLeast(0L) else 0L
            val isNewPhrase = batchLastVoicedTsMs < 0L || gapMs >= BatchMakamAnalyzer.BREATH_GAP_MS
            val stepMs = if (batchLastVoicedTsMs >= 0L && gapMs in 1L..240L) gapMs else 10L
            batchVoicedMs += stepMs
            batchLastVoicedTsMs = frame.timestampMs

            if (isNewPhrase) {
                batchPhraseCount++
                if (batchPhraseCount > 1) batchBreathCount++
            }

            val gateOut = batchSustainGate.process(
                timestampMs = frame.timestampMs,
                continuousKoma = reading.continuousKoma,
                confidence = frame.confidence,
                baseConfidenceThreshold = cfg.confidenceThreshold,
                mode = cfg.sustainFilterMode
            )
            if (gateOut.isLocked && (!batchPrevLocked || gateOut.dwellMs < batchPrevDwellMs)) {
                batchStableNoteCount++
            }
            batchPrevLocked = gateOut.isLocked
            batchPrevDwellMs = gateOut.dwellMs

            if (gateOut.acceptedForHistogram) {
                // Quietly feed the isolated dynamic engine on the exact same audio stream
                batchDynamicClassifier.addObservation(
                    timestampMs = frame.timestampMs,
                    freqHz = frame.freqHz,
                    confidence = frame.confidence,
                    continuousKoma = gateOut.stabilizedKoma,
                    deviationKoma = reading.deviationKoma,
                    shortHalfLifeSec = cfg.shortWindowSec,
                    longHalfLifeSec = cfg.longWindowSec * 0.45,
                    calibrationBiasKoma = cfg.calibrationBiasKoma,
                    perKomaBias = if (cfg.isCalibrated) cfg.perKomaBias else null,
                    profile = cfg.analysisProfile,
                    sustainWeight = gateOut.weightScale
                )
            }
        }

        if (frame.timestampMs - batchLastDynamicClassifyMs >= 220L) {
            batchLastDynamicClassifyMs = frame.timestampMs
            val currentMakams = makams.value
            val currentTemplates = personalTemplates.value
            batchLastDynamicTop = batchDynamicClassifier.classify(
                makams = currentMakams,
                personalTemplates = currentTemplates,
                useShortWindow = false,
                profile = cfg.analysisProfile,
                sustainMode = cfg.sustainFilterMode
            )
        }

        if (frame.timestampMs - batchLastUiUpdateMs >= 60L) {
            batchLastUiUpdateMs = frame.timestampMs
            val breathFlag = isBreathNow && batchPhraseCount > 0 &&
                (frame.timestampMs - batchLastVoicedTsMs) >= 180L
            _batchState.update {
                it.copy(
                    elapsedMs = frame.timestampMs,
                    voicedMs = batchVoicedMs,
                    currentRmsDb = frame.rmsDb,
                    isVoicedNow = !isBreathNow,
                    isBreathPause = breathFlag,
                    breathCount = batchBreathCount,
                    phraseCount = batchPhraseCount,
                    stableNoteCount = batchStableNoteCount,
                    currentPerdeName = currentPerde ?: it.currentPerdeName
                )
            }
        }
    }

    fun stopAndAnalyzeBatch() {
        if (_batchState.value.phase != BatchPhase.RECORDING) return
        val myGen = sessionGeneration.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        _liveState.update { it.copy(mode = AnalysisMode.IDLE, isNoisyEnvironment = false) }
        _batchState.update { it.copy(phase = BatchPhase.ANALYZING, isVoicedNow = false, isBreathPause = false) }

        val cfg = settings.value
        val currentMakams = makams.value
        val currentTemplates = personalTemplates.value

        viewModelScope.launch(analysisDispatcher) {
            val framesCopy = batchFrames.toList()
            val dynamicTopCopy = batchLastDynamicTop.ifEmpty {
                batchDynamicClassifier.classify(
                    makams = currentMakams,
                    personalTemplates = currentTemplates,
                    useShortWindow = false,
                    profile = cfg.analysisProfile,
                    sustainMode = cfg.sustainFilterMode
                )
            }
            val report = BatchMakamAnalyzer.analyze(
                frames = framesCopy,
                makams = currentMakams,
                personalTemplates = currentTemplates,
                dynamicTop = dynamicTopCopy,
                referenceA4Hz = cfg.referenceA4Hz,
                ahenkOffsetKoma = cfg.ahenk.offsetKoma,
                calibrationBiasKoma = cfg.calibrationBiasKoma,
                perKomaBias = if (cfg.isCalibrated) cfg.perKomaBias else null,
                baseConfidenceThreshold = cfg.confidenceThreshold,
                sustainMode = cfg.sustainFilterMode
            )
            if (sessionGeneration.get() != myGen) return@launch
            if (report == null) {
                _batchState.value = BatchUiState(
                    phase = BatchPhase.IDLE,
                    errorHint = "Analiz için en az 2 saniyelik net ses kaydı gerekli. Lütfen tekrar deneyin."
                )
                showToast("Yeterli sesli kayıt algılanamadı (en az 2 sn gerekli).")
            } else {
                _batchState.update {
                    it.copy(
                        phase = BatchPhase.RESULT,
                        report = report,
                        isSavedToLearning = false,
                        savedMakamName = null,
                        errorHint = null
                    )
                }
            }
        }
    }

    fun cancelBatchAnalysis() {
        sessionGeneration.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        _liveState.update { it.copy(mode = AnalysisMode.IDLE, isNoisyEnvironment = false) }
        _batchState.value = BatchUiState(phase = BatchPhase.IDLE)
    }

    fun resetBatchToIdle() {
        _batchState.value = BatchUiState(phase = BatchPhase.IDLE)
    }

    fun confirmBatchResult(chosenMakam: Makam, chosenTonicKoma: Int? = null) {
        val currentBatch = _batchState.value
        val report = currentBatch.report ?: return
        if (currentBatch.isSavedToLearning) return

        val tonicKoma = chosenTonicKoma
            ?: report.batchTop.firstOrNull { it.makam.id == chosenMakam.id }?.tonicKoma
            ?: report.dynamicTop.firstOrNull { it.makam.id == chosenMakam.id }?.tonicKoma
            ?: report.batchTop.firstOrNull()?.tonicKoma
            ?: chosenMakam.varsayilanKararPerde

        val aligned = shiftHistogram(report.rawHistogram, tonicKoma * 2)
        val durSec = (report.voicedDurationMs / 1000.0).coerceAtLeast(2.0)
        val matchesBatch = report.batchTop.firstOrNull()?.makam?.id == chosenMakam.id
        val weight = if (matchesBatch) 1.25 else 2.0

        _batchState.update {
            it.copy(isSavedToLearning = true, savedMakamName = chosenMakam.ad)
        }

        viewModelScope.launch {
            repository.recordLearningEvent(
                makam = chosenMakam,
                histogram = aligned,
                durationSec = durSec,
                weightMultiplier = weight,
                avgBiasKoma = report.avgSignedDeviation,
                source = "toplu"
            )
            val mainSeg = SessionSegment(
                id = "batch_main",
                startMs = 0L,
                endMs = report.totalDurationMs.coerceAtLeast(report.voicedDurationMs),
                detectedMakamId = report.batchTop.firstOrNull()?.makam?.id ?: chosenMakam.id,
                detectedMakamName = report.batchTop.firstOrNull()?.makam?.ad ?: chosenMakam.ad,
                detectedTonicKoma = tonicKoma,
                confirmedMakamId = chosenMakam.id,
                confirmedMakamName = chosenMakam.ad,
                avgAbsDeviation = report.avgAbsDeviation,
                avgSignedDeviation = report.avgSignedDeviation,
                avgConfidence = report.batchTop.firstOrNull()?.confidencePercent ?: 0
            )
            repository.saveSession(
                SessionEntity(
                    startedAtMs = if (batchStartedAtMs > 0L) batchStartedAtMs else System.currentTimeMillis(),
                    durationMs = report.totalDurationMs.coerceAtLeast(report.voicedDurationMs),
                    sourceType = "batch",
                    primaryMakamId = chosenMakam.id,
                    primaryMakamName = chosenMakam.ad,
                    primaryTonicName = KomaSystem.getTonicName(tonicKoma),
                    segmentsJson = JsonCodec.segmentsToJson(listOf(mainSeg)),
                    modulationsJson = "[]",
                    histogramJson = JsonCodec.doubleArrayToJson(report.rawHistogram),
                    avgAbsDeviation = report.avgAbsDeviation,
                    savedAudioPath = null
                )
            )
            showToast("${chosenMakam.ad} toplu analiz sonucu kişisel öğrenmeye eklendi")
        }
    }

    private fun handlePitchFrame(
        frame: PitchFrame,
        mode: AnalysisMode,
        fileProgress: Float
    ) {
        val cfg = settings.value
        val curMod = _liveState.value.modulation
        var reading: KomaSystem.KomaReading? = null

        if (frame.isNoisy) {
            consecutiveNoisyFrames = (consecutiveNoisyFrames + 1).coerceAtMost(100)
        } else {
            consecutiveNoisyFrames = (consecutiveNoisyFrames - 1).coerceAtLeast(0)
        }
        val noisyWarn = consecutiveNoisyFrames >= 18

        var isSustainLockedNow = false
        var holdProgressNow = 0f

        if (frame.isVoiced) {
            val rawReading = KomaSystem.analyzeFrequency(
                freqHz = frame.freqHz,
                referenceA4Hz = cfg.referenceA4Hz,
                ahenkOffsetKoma = cfg.ahenk.offsetKoma,
                detectedTonicKoma = curMod.activeTonicKoma
            )
            val profile = cfg.analysisProfile
            val dtSec = if (lastDisplayVoicedTsMs >= 0L) {
                ((frame.timestampMs - lastDisplayVoicedTsMs).coerceIn(5L, 250L)) / 1000.0
            } else 0.01
            val gapReset = lastDisplayVoicedTsMs >= 0L && (frame.timestampMs - lastDisplayVoicedTsMs) > maxOf(profile.silenceResetMs, 1200L)
            if (gapReset || displaySmoothedKoma.isNaN() || displayStage1Koma.isNaN()) {
                displayStage1Koma = rawReading.continuousKoma
                displaySmoothedKoma = rawReading.continuousKoma
                displaySmoothedDev = rawReading.deviationKoma
            } else {
                // Two-stage critically damped smoother with human slew-rate cap (never teleports on glitches)
                val maxKomasPerSec = when (profile) {
                    AnalysisProfile.HIZLI -> 62.0
                    AnalysisProfile.DENGELI -> 38.0
                    AnalysisProfile.OTURAKLI -> 26.0
                }
                val maxStep = maxKomasPerSec * dtSec
                val targetDiff = (rawReading.continuousKoma - displayStage1Koma).coerceIn(-maxStep * 1.6, maxStep * 1.6)
                val a1 = (profile.displayKomaEmaAlpha * 0.62).coerceIn(0.10, 0.34)
                val a2 = (profile.displayKomaEmaAlpha * 0.50).coerceIn(0.08, 0.28)
                displayStage1Koma += a1 * targetDiff
                displaySmoothedKoma += (displayStage1Koma - displaySmoothedKoma).coerceIn(-maxStep, maxStep) * a2
                displaySmoothedDev += (profile.displayDevEmaAlpha * 0.65).coerceIn(0.08, 0.30) * (rawReading.deviationKoma - displaySmoothedDev)
            }
            lastDisplayVoicedTsMs = frame.timestampMs
            reading = rawReading.copy(deviationKoma = displaySmoothedDev)

            val gateOut = liveSustainGate.process(
                timestampMs = frame.timestampMs,
                continuousKoma = rawReading.continuousKoma,
                confidence = frame.confidence,
                baseConfidenceThreshold = cfg.confidenceThreshold,
                mode = cfg.sustainFilterMode
            )
            isSustainLockedNow = gateOut.isLocked
            holdProgressNow = gateOut.holdProgress

            if (gateOut.acceptedForHistogram) {
                classifier.addObservation(
                    timestampMs = frame.timestampMs,
                    freqHz = frame.freqHz,
                    confidence = frame.confidence,
                    continuousKoma = gateOut.stabilizedKoma,
                    deviationKoma = rawReading.deviationKoma,
                    shortHalfLifeSec = cfg.shortWindowSec,
                    longHalfLifeSec = cfg.longWindowSec * 0.45,
                    calibrationBiasKoma = cfg.calibrationBiasKoma,
                    perKomaBias = if (cfg.isCalibrated) cfg.perKomaBias else null,
                    profile = profile,
                    sustainWeight = gateOut.weightScale
                )
                modulationTracker.recordPitchSample(
                    continuousKoma = gateOut.stabilizedKoma,
                    absDevKoma = kotlin.math.abs(rawReading.deviationKoma),
                    currentConf = curMod.activeConfidence,
                    signedDevKoma = rawReading.deviationKoma
                )
            }
            if (frame.timestampMs - lastTimelineTsMs >= 45L) {
                lastTimelineTsMs = frame.timestampMs
                timelineBuffer.addLast(
                    TimelinePoint(
                        timeMs = frame.timestampMs,
                        continuousKoma = displaySmoothedKoma,
                        perdeName = rawReading.perdeName,
                        deviationKoma = displaySmoothedDev,
                        makamId = curMod.activeMakam?.id,
                        colorHex = curMod.activeMakam?.renkHex ?: "#E5A93C"
                    )
                )
                while (timelineBuffer.size > 320) timelineBuffer.removeFirst()
            }
        }

        var topLong = _liveState.value.topCandidates
        var modSnap = _liveState.value.modulation
        if (frame.timestampMs - lastClassifyTsMs >= 220L) {
            lastClassifyTsMs = frame.timestampMs
            val currentMakams = makams.value
            val currentTemplates = personalTemplates.value
            val profile = cfg.analysisProfile
            val sustainMode = cfg.sustainFilterMode
            topLong = classifier.classify(
                currentMakams,
                currentTemplates,
                useShortWindow = false,
                profile = profile,
                sustainMode = sustainMode
            )
            val topShort = classifier.classify(
                currentMakams,
                currentTemplates,
                useShortWindow = true,
                profile = profile,
                sustainMode = sustainMode
            )
            modSnap = modulationTracker.update(
                timestampMs = frame.timestampMs,
                longTop = topLong,
                shortTop = topShort,
                shortHistogram = classifier.getShortHistogramCopy(),
                profile = profile,
                longEnergy = classifier.getLongEnergy()
            )
        }

        if (frame.timestampMs - lastUiUpdateTsMs >= 40L || (mode == AnalysisMode.FILE_ANALYSIS && fileProgress >= 0.99f)) {
            lastUiUpdateTsMs = frame.timestampMs
            _liveState.update {
                it.copy(
                    mode = mode,
                    elapsedMs = frame.timestampMs,
                    fileProgress = fileProgress,
                    currentReading = reading ?: it.currentReading,
                    currentConfidence = if (frame.isVoiced) frame.confidence else it.currentConfidence * 0.9,
                    currentRmsDb = frame.rmsDb,
                    isVoicedNow = frame.isVoiced,
                    isSustainLocked = isSustainLockedNow,
                    pendingHoldProgress = holdProgressNow,
                    isNoisyEnvironment = noisyWarn,
                    topCandidates = topLong,
                    modulation = modSnap,
                    timeline = timelineBuffer.toList(),
                    liveHistogram = classifier.getLongHistogramCopy(),
                    feed = modulationTracker.feedEntries.toList()
                )
            }
        }
    }

    private fun handleTeachFrame(frame: PitchFrame, target: Makam) {
        val cfg = settings.value
        var reading: KomaSystem.KomaReading? = null
        if (frame.isVoiced) {
            reading = KomaSystem.analyzeFrequency(
                frame.freqHz, cfg.referenceA4Hz, cfg.ahenk.offsetKoma
            )
            classifier.addObservation(
                frame.timestampMs,
                frame.freqHz,
                frame.confidence,
                reading.continuousKoma,
                reading.deviationKoma,
                calibrationBiasKoma = cfg.calibrationBiasKoma,
                perKomaBias = if (cfg.isCalibrated) cfg.perKomaBias else null
            )
            if (frame.timestampMs - lastTimelineTsMs >= 65L) {
                lastTimelineTsMs = frame.timestampMs
                timelineBuffer.addLast(
                    TimelinePoint(
                        timeMs = frame.timestampMs,
                        continuousKoma = reading.continuousKoma,
                        perdeName = reading.perdeName,
                        deviationKoma = reading.deviationKoma,
                        makamId = target.id,
                        colorHex = target.renkHex
                    )
                )
                while (timelineBuffer.size > 160) timelineBuffer.removeFirst()
            }
        }
        if (frame.timestampMs - lastUiUpdateTsMs >= 60L) {
            lastUiUpdateTsMs = frame.timestampMs
            _liveState.update {
                it.copy(
                    elapsedMs = frame.timestampMs,
                    teachElapsedSec = (frame.timestampMs / 1000L).toInt(),
                    currentReading = reading ?: it.currentReading,
                    isVoicedNow = frame.isVoiced,
                    currentRmsDb = frame.rmsDb,
                    liveHistogram = classifier.getSessionHistogramCopy(),
                    timeline = timelineBuffer.toList()
                )
            }
        }
    }

    private fun finalizeAndPromptFeedbackLocked(
        sourceType: String,
        endTimestampMs: Long,
        savedAudioPath: String?
    ) {
        val segments = modulationTracker.finalizeSegments(endTimestampMs)
        val sessionHist = classifier.getSessionHistogramCopy()
        val modSnap = _liveState.value.modulation
        val topCand = _liveState.value.topCandidates.firstOrNull()
        val avgDev = classifier.getAverageAbsDeviation()
        val avgSignedDev = classifier.getAverageSignedDeviation()

        _liveState.update { it.copy(mode = AnalysisMode.IDLE, isNoisyEnvironment = false) }

        val effectiveSegments = if (segments.isNotEmpty()) {
            segments
        } else if (topCand != null) {
            listOf(
                SessionSegment(
                    id = "seg_main",
                    startMs = 0L,
                    endMs = endTimestampMs,
                    detectedMakamId = topCand.makam.id,
                    detectedMakamName = topCand.makam.ad,
                    detectedTonicKoma = topCand.tonicKoma,
                    histogram = sessionHist,
                    avgAbsDeviation = avgDev,
                    avgSignedDeviation = avgSignedDev,
                    avgConfidence = topCand.confidencePercent
                )
            )
        } else {
            emptyList()
        }

        if (effectiveSegments.isEmpty() || sessionHist.sum() < 3.0) {
            if (!settings.value.saveRawAudio && savedAudioPath != null) {
                try { File(savedAudioPath).delete() } catch (_: Exception) {}
            }
            showToast("Yeterli ses verisi algılanamadı.")
            return
        }

        _pendingFeedback.value = PendingFeedback(
            sourceType = sourceType,
            startedAtMs = sessionStartedAtMs,
            durationMs = endTimestampMs,
            segments = effectiveSegments,
            modulations = modulationTracker.modulationRecords.toList(),
            sessionHistogram = sessionHist,
            avgAbsDeviation = avgDev,
            avgSignedDeviation = avgSignedDev,
            primaryTonicKoma = modSnap.activeTonicKoma,
            primaryTonicName = if (modSnap.activeTonicName != "—") modSnap.activeTonicName else (topCand?.tonicName ?: "Dügâh"),
            savedAudioPath = savedAudioPath
        )
    }

    fun submitFeedback(decisions: Map<String, Pair<Makam, Boolean>>) {
        val fb = _pendingFeedback.value ?: return
        _pendingFeedback.value = null

        viewModelScope.launch {
            val updatedMessages = mutableListOf<String>()
            val finalSegments = fb.segments.map { seg ->
                val dec = decisions[seg.id]
                if (dec != null) {
                    val (chosenMakam, wasCorrect) = dec
                    val weight = if (wasCorrect) 1.0 else 2.0
                    val source = if (wasCorrect) "onay" else "duzeltme"
                    val segHist = if (seg.histogram.sum() > 0.5) seg.histogram else fb.sessionHistogram
                    val aligned = shiftHistogram(segHist, seg.detectedTonicKoma * 2)
                    val segDurSec = ((seg.endMs - seg.startMs) / 1000.0).coerceAtLeast(3.0)

                    repository.recordLearningEvent(
                        makam = chosenMakam,
                        histogram = aligned,
                        durationSec = segDurSec,
                        weightMultiplier = weight,
                        avgBiasKoma = seg.avgSignedDeviation,
                        source = source
                    )

                    val prevEvents = learningEvents.value.filter { it.makamId == chosenMakam.id }
                    val newCount = prevEvents.size + 1
                    val newTotalSec = prevEvents.sumOf { it.durationSec } + segDurSec
                    val newMin = (newTotalSec / 60.0).toInt().coerceAtLeast(1)
                    val bonus = if (newTotalSec >= 300.0) " · Bu makamı artık daha iyi tanıyorum" else ""
                    updatedMessages.add("${chosenMakam.ad} şablonun $newCount. kez güncellendi (toplam $newMin dk)$bonus")

                    seg.copy(confirmedMakamId = chosenMakam.id, confirmedMakamName = chosenMakam.ad)
                } else {
                    seg
                }
            }

            val mainSeg = finalSegments.maxByOrNull { it.endMs - it.startMs } ?: finalSegments.first()
            val primaryName = mainSeg.confirmedMakamName ?: mainSeg.detectedMakamName
            val primaryId = mainSeg.confirmedMakamId ?: mainSeg.detectedMakamId

            repository.saveSession(
                SessionEntity(
                    startedAtMs = fb.startedAtMs,
                    durationMs = fb.durationMs,
                    sourceType = fb.sourceType,
                    primaryMakamId = primaryId,
                    primaryMakamName = primaryName,
                    primaryTonicName = fb.primaryTonicName,
                    segmentsJson = JsonCodec.segmentsToJson(finalSegments),
                    modulationsJson = JsonCodec.modulationsToJson(fb.modulations),
                    histogramJson = JsonCodec.doubleArrayToJson(fb.sessionHistogram),
                    avgAbsDeviation = fb.avgAbsDeviation,
                    savedAudioPath = if (settings.value.saveRawAudio) fb.savedAudioPath else null
                )
            )

            _lastSummary.value = SessionSummaryUi(
                primaryMakamName = primaryName,
                primaryTonicName = fb.primaryTonicName,
                durationMs = fb.durationMs,
                segments = finalSegments,
                modulations = fb.modulations,
                avgAbsDeviation = fb.avgAbsDeviation,
                usedKomaClasses = extractTopUsedKomas(fb.sessionHistogram),
                sessionHistogram = fb.sessionHistogram
            )

            if (updatedMessages.isNotEmpty()) {
                showToast(updatedMessages.last())
            }
        }
    }

    fun skipFeedback() {
        val fb = _pendingFeedback.value ?: return
        _pendingFeedback.value = null
        if (!settings.value.saveRawAudio && fb.savedAudioPath != null) {
            try { File(fb.savedAudioPath).delete() } catch (_: Exception) {}
        }
        val mainSeg = fb.segments.maxByOrNull { it.endMs - it.startMs } ?: fb.segments.first()
        viewModelScope.launch {
            repository.saveSession(
                SessionEntity(
                    startedAtMs = fb.startedAtMs,
                    durationMs = fb.durationMs,
                    sourceType = fb.sourceType,
                    primaryMakamId = mainSeg.detectedMakamId,
                    primaryMakamName = mainSeg.detectedMakamName,
                    primaryTonicName = fb.primaryTonicName,
                    segmentsJson = JsonCodec.segmentsToJson(fb.segments),
                    modulationsJson = JsonCodec.modulationsToJson(fb.modulations),
                    histogramJson = JsonCodec.doubleArrayToJson(fb.sessionHistogram),
                    avgAbsDeviation = fb.avgAbsDeviation,
                    savedAudioPath = if (settings.value.saveRawAudio) fb.savedAudioPath else null
                )
            )
            _lastSummary.value = SessionSummaryUi(
                primaryMakamName = mainSeg.detectedMakamName,
                primaryTonicName = fb.primaryTonicName,
                durationMs = fb.durationMs,
                segments = fb.segments,
                modulations = fb.modulations,
                avgAbsDeviation = fb.avgAbsDeviation,
                usedKomaClasses = extractTopUsedKomas(fb.sessionHistogram),
                sessionHistogram = fb.sessionHistogram
            )
        }
    }

    fun dismissSummary() { _lastSummary.value = null }

    fun createNewCustomMakam(name: String, onCreated: (Makam) -> Unit) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val created = repository.createCustomMakam(name)
            onCreated(created)
            showToast("${created.ad} eklendi (kişisel şablonla başlayacak)")
        }
    }

    fun saveMakam(makam: Makam) {
        viewModelScope.launch {
            repository.saveMakam(makam)
            showToast("${makam.ad} güncellendi")
        }
    }

    fun deleteCustomMakam(id: String) {
        viewModelScope.launch {
            repository.deleteCustomMakam(id)
            showToast("Kişisel makam silindi")
        }
    }

    fun resetDefaultMakams() {
        viewModelScope.launch {
            repository.resetDefaultMakams()
            showToast("Varsayılan 20 makam geri yüklendi")
        }
    }

    fun deleteLearningEventWithUndo(event: LearningEventEntity) {
        viewModelScope.launch {
            repository.deleteLearningEvent(event.id)
            _liveState.update { it.copy(pendingUndoEvent = event, statusToast = "${event.makamName} kaydı silindi") }
        }
    }

    fun undoDeleteLearningEvent() {
        val ev = _liveState.value.pendingUndoEvent ?: return
        viewModelScope.launch {
            repository.restoreLearningEvent(ev)
            _liveState.update { it.copy(pendingUndoEvent = null, statusToast = "${ev.makamName} kaydı geri alındı") }
        }
    }

    fun clearAllLearning() {
        viewModelScope.launch {
            repository.clearAllLearning()
            showToast("Tüm kişisel şablonlar sıfırlandı")
        }
    }

    fun deleteSession(session: SessionEntity) {
        viewModelScope.launch { repository.deleteSession(session) }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) { prefs.update(transform) }

    fun selectAnalysisProfile(profile: AnalysisProfile) {
        prefs.update { it.copy(analysisProfile = profile) }
        showToast("${profile.label} profil etkin · ${profile.shortDesc}")
    }

    fun selectSustainFilterMode(mode: SustainFilterMode) {
        prefs.update { it.copy(sustainFilterMode = mode) }
        showToast("${mode.label} asma kalış etkin · ${mode.shortDesc}")
    }

    fun resetCalibration() {
        prefs.resetCalibration()
        showToast("Ses kalibrasyonu sıfırlandı")
    }

    fun exportMakamsJson(): String = JsonCodec.makamsToJson(makams.value)

    fun importMakamsJson(json: String) {
        viewModelScope.launch {
            try {
                val count = repository.importMakamsFromJson(json)
                showToast("$count makam başarıyla içe aktarıldı")
            } catch (_: Exception) {
                showToast("JSON içe aktarma hatası: geçersiz biçim")
            }
        }
    }

    fun exportLearningJson(): String = repository.exportLearningTemplatesToJson(
        personalTemplates.value, learningEvents.value
    )

    fun exportSessionsJson(): String = repository.exportSessionsToJson(sessions.value)

    fun clearToast() { _liveState.update { it.copy(statusToast = null, pendingUndoEvent = null) } }
    fun clearError() { _liveState.update { it.copy(errorMessage = null) } }
    private fun showToast(msg: String) { _liveState.update { it.copy(statusToast = msg) } }

    private fun extractTopUsedKomas(hist: DoubleArray): List<Int> {
        val komaEnergy = DoubleArray(KomaSystem.KOMAS_PER_OCTAVE)
        for (b in hist.indices) {
            komaEnergy[(b / 2) % KomaSystem.KOMAS_PER_OCTAVE] += hist[b]
        }
        val peak = komaEnergy.maxOrNull() ?: 0.0
        if (peak < 1e-6) return emptyList()
        return komaEnergy.indices.filter { komaEnergy[it] >= peak * 0.20 }.sorted()
    }

    private fun shiftHistogram(src: DoubleArray, shiftBins: Int): DoubleArray {
        val out = DoubleArray(src.size)
        for (i in out.indices) out[i] = src[(i + shiftBins) % src.size]
        return out
    }

    override fun onCleared() {
        super.onCleared()
        activeJob?.cancel()
        synthesizer.releaseAll()
        filePlayer.release()
    }
}
