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
            vibratoSmoothing = prefs.getBoolean("vibratoSmoothing", true),
            saveRawAudio = prefs.getBoolean("saveRawAudio", false),
            calibrationBiasKoma = prefs.getFloat("calibrationBiasKoma", 0.0f).toDouble(),
            perKomaBias = perKomaBias,
            calibratedMinHz = prefs.getFloat("calibratedMinHz", 0.0f).toDouble(),
            calibratedMaxHz = prefs.getFloat("calibratedMaxHz", 0.0f).toDouble(),
            isCalibrated = prefs.getBoolean("isCalibrated", false)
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
            putBoolean("vibratoSmoothing", next.vibratoSmoothing)
            putBoolean("saveRawAudio", next.saveRawAudio)
            putFloat("calibrationBiasKoma", next.calibrationBiasKoma.toFloat())
            putString("perKomaBiasJson", JsonCodec.doubleArrayToJson(next.perKomaBias))
            putFloat("calibratedMinHz", next.calibratedMinHz.toFloat())
            putFloat("calibratedMaxHz", next.calibratedMaxHz.toFloat())
            putBoolean("isCalibrated", next.isCalibrated)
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
