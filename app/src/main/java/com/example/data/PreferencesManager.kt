package com.example.data

import android.content.Context
import com.example.dsp.KomaSystem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local SharedPreferences store for acoustic tuning, sensitivity, window lengths,
 * privacy toggle (raw audio retention), and personal calibration profile.
 */
class PreferencesManager(context: Context) {
    private val prefs = context.getSharedPreferences("makam_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings {
        val ahenkName = prefs.getString("ahenk", KomaSystem.Ahenk.BOLAHENK.name)
        val ahenk = KomaSystem.Ahenk.entries.find { it.name == ahenkName } ?: KomaSystem.Ahenk.BOLAHENK
        val rangeName = prefs.getString("voiceRange", KomaSystem.VoiceRange.ALL.name)
        val range = KomaSystem.VoiceRange.entries.find { it.name == rangeName } ?: KomaSystem.VoiceRange.ALL

        val engineName = prefs.getString("pitchEngineMode", PitchEngineMode.PYIN_FAST.name)
        val engineMode = PitchEngineMode.entries.find { it.name == engineName } ?: PitchEngineMode.PYIN_FAST
        val profileName = prefs.getString("analysisProfile", AnalysisProfile.DENGELI.name)
        val analysisProfile = AnalysisProfile.entries.find { it.name == profileName } ?: AnalysisProfile.DENGELI
        val sustainName = prefs.getString("sustainFilterMode", SustainFilterMode.ORTA.name)
        val sustainFilterMode = SustainFilterMode.entries.find { it.name == sustainName } ?: SustainFilterMode.ORTA
        val instName = prefs.getString("synthInstrument", InstrumentType.ARABESK_KEMAN.name)
        val instrument = InstrumentType.entries.find { it.name == instName } ?: InstrumentType.ARABESK_KEMAN
        val perKomaJson = prefs.getString("perKomaBiasJson", null)
        val perKomaBias = if (perKomaJson != null) {
            JsonCodec.jsonToDoubleArray(perKomaJson, KomaSystem.KOMAS_PER_OCTAVE)
        } else {
            DoubleArray(KomaSystem.KOMAS_PER_OCTAVE)
        }

        return AppSettings(
            referenceA4Hz = prefs.getFloat("referenceA4Hz", 440.0f).toDouble(),
            ahenk = ahenk,
            confidenceThreshold = prefs.getFloat("confidenceThreshold", 0.70f).toDouble(),
            shortWindowSec = prefs.getFloat("shortWindowSec", 4.0f).toDouble(),
            longWindowSec = prefs.getFloat("longWindowSec", 24.0f).toDouble(),
            voiceRange = range,
            pitchEngineMode = engineMode,
            analysisProfile = analysisProfile,
            sustainFilterMode = sustainFilterMode,
            vibratoSmoothing = prefs.getBoolean("vibratoSmoothing", true),
            saveRawAudio = prefs.getBoolean("saveRawAudio", false),
            calibrationBiasKoma = prefs.getFloat("calibrationBiasKoma", 0.0f).toDouble(),
            perKomaBias = perKomaBias,
            calibratedMinHz = prefs.getFloat("calibratedMinHz", 0.0f).toDouble(),
            calibratedMaxHz = prefs.getFloat("calibratedMaxHz", 0.0f).toDouble(),
            isCalibrated = prefs.getBoolean("isCalibrated", false),
            synth = SynthSettings(
                instrument = instrument,
                tempoBpm = prefs.getInt("synthTempoBpm", 84).coerceIn(60, 150),
                reverbAmount = prefs.getFloat("synthReverb", 0.42f).coerceIn(0f, 1f),
                vibratoDepth = prefs.getFloat("synthVibrato", 0.65f).coerceIn(0f, 1f),
                glissandoMs = prefs.getInt("synthGlissandoMs", 95).coerceIn(0, 240)
            )
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit().apply {
            putFloat("referenceA4Hz", next.referenceA4Hz.toFloat())
            putString("ahenk", next.ahenk.name)
            putFloat("confidenceThreshold", next.confidenceThreshold.toFloat())
            putFloat("shortWindowSec", next.shortWindowSec.toFloat())
            putFloat("longWindowSec", next.longWindowSec.toFloat())
            putString("voiceRange", next.voiceRange.name)
            putString("pitchEngineMode", next.pitchEngineMode.name)
            putString("analysisProfile", next.analysisProfile.name)
            putString("sustainFilterMode", next.sustainFilterMode.name)
            putBoolean("vibratoSmoothing", next.vibratoSmoothing)
            putBoolean("saveRawAudio", next.saveRawAudio)
            putFloat("calibrationBiasKoma", next.calibrationBiasKoma.toFloat())
            putString("perKomaBiasJson", JsonCodec.doubleArrayToJson(next.perKomaBias))
            putFloat("calibratedMinHz", next.calibratedMinHz.toFloat())
            putFloat("calibratedMaxHz", next.calibratedMaxHz.toFloat())
            putBoolean("isCalibrated", next.isCalibrated)
            putString("synthInstrument", next.synth.instrument.name)
            putInt("synthTempoBpm", next.synth.tempoBpm)
            putFloat("synthReverb", next.synth.reverbAmount)
            putFloat("synthVibrato", next.synth.vibratoDepth)
            putInt("synthGlissandoMs", next.synth.glissandoMs)
            apply()
        }
    }

    fun resetCalibration() {
        update {
            it.copy(
                calibrationBiasKoma = 0.0,
                perKomaBias = DoubleArray(KomaSystem.KOMAS_PER_OCTAVE),
                calibratedMinHz = 0.0,
                calibratedMaxHz = 0.0,
                isCalibrated = false
            )
        }
    }
}
