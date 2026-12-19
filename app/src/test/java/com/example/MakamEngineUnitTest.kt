package com.example

import com.example.data.Makam
import com.example.data.MakamCandidate
import com.example.data.ModulationPhase
import com.example.dsp.KomaSystem
import com.example.dsp.PitchTracker
import com.example.engine.MakamClassifier
import com.example.engine.ModulationTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class MakamEngineUnitTest {

    @Test
    fun komaRoundTripAndPerdeNames() {
        val rastHz = KomaSystem.komaToFreq(0.0, 440.0)
        val k = KomaSystem.freqToContinuousKoma(rastHz, 440.0, 0)
        assertTrue("Rast should map near 0 koma, got $k", abs(k) < 0.05)
        assertEquals("Rast", KomaSystem.getPerdeName(0))
        assertEquals("Dügâh", KomaSystem.getPerdeName(9))
        assertEquals("Segâh", KomaSystem.getPerdeName(17))
        assertEquals("Nevâ", KomaSystem.getPerdeName(31))
    }

    @Test
    fun pitchTrackerDetects440HzAnd220Hz() {
        val sr = PitchTracker.TARGET_SAMPLE_RATE
        val tracker = PitchTracker(sr)

        val pcm440 = FloatArray(PitchTracker.FRAME_SIZE) { i ->
            (0.7 * sin(2.0 * PI * 440.0 * i / sr)).toFloat()
        }
        val frame440 = tracker.processFrame(pcm440, 0, 100L, confidenceThreshold = 0.70)
        assertTrue("Expected voiced frame for 440 Hz", frame440.isVoiced)
        assertTrue("440 Hz estimate off: ${frame440.freqHz}", abs(frame440.freqHz - 440.0) < 3.0)

        tracker.reset()
        val pcm220 = FloatArray(PitchTracker.FRAME_SIZE) { i ->
            (0.7 * sin(2.0 * PI * 220.0 * i / sr)).toFloat()
        }
        val frame220 = tracker.processFrame(pcm220, 0, 200L, confidenceThreshold = 0.70)
        assertTrue("Expected voiced frame for 220 Hz", frame220.isVoiced)
        assertTrue("220 Hz estimate off: ${frame220.freqHz}", abs(frame220.freqHz - 220.0) < 2.0)
    }

    @Test
    fun classifierDistinguishesHicazAndRastTransposed() {
        val hicaz = Makam(
            id = "hicaz", ad = "Hicaz", dizi = listOf(0, 5, 17, 22, 31, 39, 44, 53),
            agirlik = listOf(1.0, 0.85, 0.85, 0.9, 0.5, 0.5, 0.4, 0.55),
            guclu = 22, seyir = "cikici-inici", ayirtedici = listOf(5, 17), varsayilanKararPerde = 9
        )
        val rast = Makam(
            id = "rast", ad = "Rast", dizi = listOf(0, 9, 17, 22, 31, 40, 48, 53),
            agirlik = listOf(1.0, 0.45, 0.72, 0.45, 0.9, 0.45, 0.6, 0.7),
            guclu = 31, seyir = "cikici", ayirtedici = listOf(17, 48), varsayilanKararPerde = 0
        )

        val classifier = MakamClassifier()
        // Feed Hicaz transposed by +14 komas
        val shift = 14.0
        val notes = listOf(0, 0, 0, 5, 5, 17, 17, 22, 22, 22, 31, 22, 17, 5, 0, 0)
        var t = 0L
        for (rep in 0..4) {
            for (n in notes) {
                val koma = shift + n
                classifier.addObservation(
                    timestampMs = t,
                    freqHz = KomaSystem.komaToFreq(koma),
                    confidence = 0.92,
                    continuousKoma = koma,
                    deviationKoma = 0.0
                )
                t += 120L
            }
        }

        val top = classifier.classify(listOf(hicaz, rast), emptyMap(), useShortWindow = false)
        assertTrue(top.isNotEmpty())
        assertEquals("hicaz", top.first().makam.id)
        assertTrue("Detected tonic should be near 14, got ${top.first().tonicKoma}", KomaSystem.circularKomaDistance(top.first().tonicKoma, 14) <= 1)
    }

    @Test
    fun modulationTrackerEnforcesHysteresis() {
        val ussak = Makam(
            id = "ussak", ad = "Uşşak", dizi = listOf(0, 8, 13, 22, 31, 35, 44, 53),
            agirlik = listOf(1.0, 0.85, 0.45, 0.9, 0.55, 0.4, 0.35, 0.5),
            guclu = 22, seyir = "cikici", ayirtedici = listOf(8, 22)
        )
        val hicaz = Makam(
            id = "hicaz", ad = "Hicaz", dizi = listOf(0, 5, 17, 22, 31, 39, 44, 53),
            agirlik = listOf(1.0, 0.85, 0.85, 0.9, 0.5, 0.5, 0.4, 0.55),
            guclu = 22, seyir = "cikici-inici", ayirtedici = listOf(5, 17)
        )

        val tracker = ModulationTracker(minHoldMs = 6500L, minLeadMarginPercent = 15.0)
        val uCand = MakamCandidate(ussak, 9, "Dügâh", 0.78, 82, 0.0)
        val hCand = MakamCandidate(hicaz, 9, "Dügâh", 0.95, 96, 0.0)
        val uLow = MakamCandidate(ussak, 9, "Dügâh", 0.65, 68, 0.0)

        // Histogram containing Hicaz distinctive pitch 5+9=14 -> bin 28
        val hist = DoubleArray(106)
        hist[(9 + 5) * 2] = 10.0
        hist[(9 + 17) * 2] = 10.0
        hist[0] = 20.0

        // Lock in Uşşak
        val snap0 = tracker.update(0L, listOf(uCand), listOf(uCand), hist)
        assertEquals("ussak", snap0.activeMakam?.id)

        // 2 seconds of Hicaz lead -> must stay GECKI_ADAYI, NOT switch yet!
        tracker.update(1000L, listOf(uCand, hCand), listOf(hCand, uLow), hist)
        val snap3s = tracker.update(3500L, listOf(uCand, hCand), listOf(hCand, uLow), hist)
        assertEquals(ModulationPhase.GECKI_ADAYI, snap3s.phase)
        assertEquals("ussak", snap3s.activeMakam?.id)

        // After 7.5 seconds of Hicaz lead -> confirms modulation!
        val snap8s = tracker.update(8000L, listOf(hCand, uLow), listOf(hCand, uLow), hist)
        assertEquals(ModulationPhase.GECKI_ONAYLANDI, snap8s.phase)
        assertEquals("hicaz", snap8s.activeMakam?.id)
        assertNotEquals(snap0.activeMakam?.id, snap8s.activeMakam?.id)
    }
}
