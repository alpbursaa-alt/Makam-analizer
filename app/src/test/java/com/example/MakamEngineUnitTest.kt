package com.example

import com.example.audio.InstrumentVoiceFactory
import com.example.audio.SchroederReverb
import com.example.audio.SeyirComposer
import com.example.data.AnalysisProfile
import com.example.data.InstrumentType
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
        val frame440 = tracker.processFrame(pcm440, 0, 100L, confidenceThreshold = 0.70, vibratoSmoothing = false)
        assertTrue("Expected voiced frame for 440 Hz", frame440.isVoiced)
        assertTrue("440 Hz estimate off: ${frame440.freqHz}", abs(frame440.freqHz - 440.0) < 3.0)

        tracker.reset()
        val pcm220 = FloatArray(PitchTracker.FRAME_SIZE) { i ->
            (0.7 * sin(2.0 * PI * 220.0 * i / sr)).toFloat()
        }
        val frame220 = tracker.processFrame(pcm220, 0, 200L, confidenceThreshold = 0.70, vibratoSmoothing = false)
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

    @Test
    fun entryRegisterAndDescendingContourSeparateMahurFromCargah() {
        val cargah = Makam(
            id = "cargah", ad = "Çargâh", dizi = listOf(0, 9, 18, 22, 31, 40, 49, 53),
            agirlik = listOf(1.0, 0.45, 0.5, 0.45, 0.9, 0.45, 0.6, 0.65),
            guclu = 31, seyir = "cikici", ayirtedici = listOf(18, 31), varsayilanKararPerde = 0
        )
        val mahur = Makam(
            id = "mahur", ad = "Mahur", dizi = listOf(0, 9, 18, 22, 31, 40, 49, 53),
            agirlik = listOf(1.0, 0.45, 0.5, 0.45, 0.72, 0.45, 0.62, 0.92),
            guclu = 53, seyir = "inici", ayirtedici = listOf(18, 53), varsayilanKararPerde = 0
        )

        val classifier = MakamClassifier()
        // Open high around Gerdâniye (53) and descend to Rast (0)
        val phrase = listOf(53, 53, 53, 49, 49, 40, 40, 31, 22, 18, 9, 0, 0, 0)
        var t = 0L
        for (rep in 0..3) {
            for (n in phrase) {
                classifier.addObservation(
                    timestampMs = t,
                    freqHz = KomaSystem.komaToFreq(n.toDouble()),
                    confidence = 0.92,
                    continuousKoma = n.toDouble(),
                    deviationKoma = 0.0
                )
                t += 150L
            }
        }
        val top = classifier.classify(listOf(cargah, mahur), emptyMap())
        assertTrue(top.isNotEmpty())
        assertEquals("mahur", top.first().makam.id)
    }

    @Test
    fun perKomaBiasAndSuggestedWeightsWork() {
        val classifier = MakamClassifier()
        // Sing Segâh (17) consistently +0.4 koma sharp
        var t = 0L
        for (i in 0 until 20) {
            classifier.addObservation(
                timestampMs = t,
                freqHz = KomaSystem.komaToFreq(17.4),
                confidence = 0.9,
                continuousKoma = 17.4,
                deviationKoma = 0.4
            )
            t += 50L
        }
        val biasMap = classifier.getMeasuredPerKomaBias()
        assertTrue("Expected positive Segâh bias, got ${biasMap[17]}", biasMap[17] > 0.30)

        val tplHist = DoubleArray(106)
        tplHist[0] = 1.0
        tplHist[16] = 0.9
        tplHist[44] = 0.8
        val tpl = com.example.data.PersonalTemplate("ussak", tplHist, 3, 200.0, 0L, 0.0)
        val ussak = Makam(
            id = "ussak", ad = "Uşşak", dizi = listOf(0, 8, 13, 22, 31, 35, 44, 53),
            agirlik = listOf(1.0, 0.5, 0.4, 0.5, 0.5, 0.4, 0.3, 0.5),
            guclu = 22, seyir = "cikici", ayirtedici = listOf(8, 22), dogrulanmali = true
        )
        val refined = MakamClassifier.suggestRefinedWeights(ussak, tpl)
        assertEquals(ussak.dizi.size, refined.size)
        assertEquals(1.0, refined[0], 0.001)
        assertTrue("Expected Segâh weight raised by personal template", refined[1] > 0.65)
    }

    @Test
    fun allSixInstrumentsProduceFiniteBoundedNonSilentSamples() {
        for (inst in InstrumentType.entries) {
            val voice = InstrumentVoiceFactory.create(
                type = inst,
                freqHz = 293.66,
                velocity = 0.85f,
                vibratoDepth = inst.defaultVibrato,
                glissandoMs = inst.defaultGlissandoMs,
                initialFromFreqHz = if (inst.supportsGlissando) 261.63 else 293.66
            )
            var peak = 0f
            for (i in 0 until 2400) {
                if (i == 1200 && inst.supportsGlissando) {
                    voice.retune(330.0, 90)
                }
                val s = InstrumentVoiceFactory.softLimit(voice.nextSample())
                assertTrue("${inst.name} produced NaN/Inf at sample $i", s.isFinite())
                assertTrue("${inst.name} clipped at sample $i: $s", abs(s) <= 1.0f)
                if (abs(s) > peak) peak = abs(s)
            }
            assertTrue("${inst.name} appears silent (peak=$peak)", peak > 0.02f)
            voice.releaseNote()
            val tailSample = InstrumentVoiceFactory.softLimit(voice.nextSample())
            assertTrue("${inst.name} tail produced NaN/Inf", tailSample.isFinite())
        }
    }

    @Test
    fun schroederReverbRemainsStableOnImpulseAndSustainedInput() {
        val reverb = SchroederReverb(InstrumentVoiceFactory.SAMPLE_RATE)
        var maxOut = 0f
        for (i in 0 until 12000) {
            val input = when {
                i == 0 -> 1.0f
                i in 2000..4000 -> (0.5 * sin(2.0 * PI * 330.0 * i / 44100.0)).toFloat()
                else -> 0f
            }
            val out = reverb.process(input, 0.55f)
            assertTrue("Reverb produced NaN/Inf at sample $i", out.isFinite())
            if (abs(out) > maxOut) maxOut = abs(out)
        }
        assertTrue("Reverb exceeded expected bound: $maxOut", maxOut <= 1.5f)
        assertTrue("Reverb output was silent", maxOut > 0.2f)
    }

    @Test
    fun seyirComposerCoversAllDirectionsAndComfortableFrequencies() {
        val directions = listOf("cikici", "inici", "cikici-inici")
        for (dir in directions) {
            val makam = Makam(
                id = "test_$dir",
                ad = "Test $dir",
                dizi = listOf(0, 8, 13, 22, 31, 35, 44, 53),
                agirlik = listOf(1.0, 0.85, 0.45, 0.9, 0.55, 0.4, 0.35, 0.5),
                guclu = 22,
                seyir = dir,
                ayirtedici = listOf(8, 22),
                varsayilanKararPerde = 9
            )
            val notes = SeyirComposer.compose(makam)
            assertTrue("$dir phrase should not be empty", notes.isNotEmpty())
            assertTrue("$dir phrase must include karar (0)", notes.any { !it.isRest && it.relKoma == 0 })
            assertTrue("$dir phrase must include guclu (22)", notes.any { !it.isRest && it.relKoma == 22 })
            for (n in notes.filter { !it.isRest }) {
                val hz = SeyirComposer.noteToHz(makam, n.relKoma, 440.0, 0)
                assertTrue("Frequency out of range: $hz Hz", hz in 165.0..760.0)
            }
        }
    }

    @Test
    fun analysisProfilesAreMonotonicallyOrdered() {
        val h = AnalysisProfile.HIZLI
        val d = AnalysisProfile.DENGELI
        val o = AnalysisProfile.OTURAKLI

        assertTrue(h.medianWindow < d.medianWindow && d.medianWindow < o.medianWindow)
        assertTrue(h.ornamentMinDwellMs < d.ornamentMinDwellMs && d.ornamentMinDwellMs < o.ornamentMinDwellMs)
        assertTrue(h.initialWarmupMs < d.initialWarmupMs && d.initialWarmupMs < o.initialWarmupMs)
        assertTrue(h.modulationHoldMs < d.modulationHoldMs && d.modulationHoldMs < o.modulationHoldMs)
        assertTrue(h.modulationGraceMs < d.modulationGraceMs && d.modulationGraceMs < o.modulationGraceMs)
        assertTrue(h.pitchAlphaSteady > d.pitchAlphaSteady && d.pitchAlphaSteady > o.pitchAlphaSteady)
        assertTrue(h.scoreEmaAlpha > d.scoreEmaAlpha && d.scoreEmaAlpha > o.scoreEmaAlpha)
    }

    @Test
    fun ornamentDampingReducesShortGraceNoteImpact() {
        val classifier = MakamClassifier()
        // Sustained note on Rast (0) for 400 ms (40 frames x 10ms)
        var t = 0L
        repeat(40) {
            classifier.addObservation(
                timestampMs = t,
                freqHz = KomaSystem.komaToFreq(0.0),
                confidence = 0.9,
                continuousKoma = 0.0,
                deviationKoma = 0.0,
                profile = AnalysisProfile.OTURAKLI
            )
            t += 10L
        }
        // Very brief passing grace note on koma 28 (40 ms -> 4 frames)
        repeat(4) {
            classifier.addObservation(
                timestampMs = t,
                freqHz = KomaSystem.komaToFreq(28.0),
                confidence = 0.9,
                continuousKoma = 28.0,
                deviationKoma = 0.0,
                profile = AnalysisProfile.OTURAKLI
            )
            t += 10L
        }
        val hist = classifier.getLongHistogramCopy()
        val sustainedEnergy = hist[0]
        val ornamentEnergy = hist[56] // 28 * 2
        assertTrue(
            "Expected sustained energy ($sustainedEnergy) to vastly outweigh damped ornament ($ornamentEnergy)",
            sustainedEnergy > ornamentEnergy * 10.0
        )
    }

    @Test
    fun warmupDelaysFirstMakamLockInUntilReady() {
        val rast = Makam(
            id = "rast", ad = "Rast", dizi = listOf(0, 9, 17, 22, 31, 40, 48, 53),
            agirlik = listOf(1.0, 0.45, 0.72, 0.45, 0.9, 0.45, 0.6, 0.7),
            guclu = 31, seyir = "cikici", ayirtedici = listOf(17, 48)
        )
        val cand = MakamCandidate(rast, 0, "Rast", 0.85, 86, 0.0)
        val hist = DoubleArray(106)
        val tracker = ModulationTracker()
        val profile = AnalysisProfile.DENGELI // 2500 ms warmup, minEnergy 11.0

        val s0 = tracker.update(0L, listOf(cand), listOf(cand), hist, profile = profile, longEnergy = 5.0)
        assertTrue(s0.isWarmingUp)
        assertEquals(null, s0.activeMakam)

        val s1 = tracker.update(1200L, listOf(cand), listOf(cand), hist, profile = profile, longEnergy = 9.0)
        assertTrue(s1.isWarmingUp)
        assertEquals(null, s1.activeMakam)

        val s2 = tracker.update(2700L, listOf(cand), listOf(cand), hist, profile = profile, longEnergy = 16.0)
        assertTrue(!s2.isWarmingUp)
        assertEquals("rast", s2.activeMakam?.id)
    }

    @Test
    fun leakyBucketHysteresisToleratesBriefDipAndClearsOnLongDrop() {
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
        val uStrong = MakamCandidate(ussak, 9, "Dügâh", 0.82, 82, 0.0)
        val hStrong = MakamCandidate(hicaz, 9, "Dügâh", 0.95, 95, 0.0)
        val uTie = MakamCandidate(ussak, 9, "Dügâh", 0.88, 86, 0.0)
        val hist = DoubleArray(106)
        hist[(9 + 5) * 2] = 10.0

        val profile = AnalysisProfile.DENGELI // 6500ms hold, 1400ms grace
        val tracker = ModulationTracker()
        // Lock in Uşşak
        tracker.update(0L, listOf(uStrong), listOf(uStrong), hist, profile = profile, longEnergy = 20.0)
        tracker.update(2600L, listOf(uStrong), listOf(uStrong), hist, profile = profile, longEnergy = 20.0)

        // Build up Hicaz candidate for 3.6 seconds
        tracker.update(3600L, listOf(uStrong, hStrong), listOf(hStrong, uStrong), hist, profile = profile, longEnergy = 25.0)
        val beforeDip = tracker.update(6200L, listOf(uStrong, hStrong), listOf(hStrong, uStrong), hist, profile = profile, longEnergy = 25.0)
        assertEquals(ModulationPhase.GECKI_ADAYI, beforeDip.phase)
        assertTrue(beforeDip.candidateProgress > 0.35f)

        // Brief 500 ms dip -> must stay GECKI_ADAYI with retained progress!
        val duringDip = tracker.update(6700L, listOf(uStrong), listOf(uTie, hStrong), hist, profile = profile, longEnergy = 25.0)
        assertEquals(ModulationPhase.GECKI_ADAYI, duringDip.phase)
        assertTrue("Expected leaky bucket to preserve progress, got ${duringDip.candidateProgress}", duringDip.candidateProgress > 0.2f)

        // Long sustained drop (> 1400 ms grace) -> clears candidate cleanly back to ANA_MAKAM
        val afterLongDrop = tracker.update(8600L, listOf(uStrong), listOf(uTie, hStrong), hist, profile = profile, longEnergy = 25.0)
        assertEquals(ModulationPhase.ANA_MAKAM, afterLongDrop.phase)
        assertEquals(0f, afterLongDrop.candidateProgress, 0.001f)
    }

    @Test
    fun classifierEmaSmoothingDampensSuddenScoreChanges() {
        val rast = Makam(
            id = "rast", ad = "Rast", dizi = listOf(0, 9, 17, 22, 31, 40, 48, 53),
            agirlik = listOf(1.0, 0.45, 0.72, 0.45, 0.9, 0.45, 0.6, 0.7),
            guclu = 31, seyir = "cikici", ayirtedici = listOf(17, 48)
        )
        val fastCls = MakamClassifier()
        val calmCls = MakamClassifier()
        var t = 0L
        repeat(40) {
            val k = listOf(0.0, 9.0, 17.0, 31.0)[it % 4]
            fastCls.addObservation(t, KomaSystem.komaToFreq(k), 0.92, k, 0.0, profile = AnalysisProfile.HIZLI)
            calmCls.addObservation(t, KomaSystem.komaToFreq(k), 0.92, k, 0.0, profile = AnalysisProfile.OTURAKLI)
            t += 120L
        }
        val fastBase = fastCls.classify(listOf(rast), emptyMap(), profile = AnalysisProfile.HIZLI).first().score
        val calmBase = calmCls.classify(listOf(rast), emptyMap(), profile = AnalysisProfile.OTURAKLI).first().score

        // Inject short conflicting off-scale burst
        repeat(15) {
            fastCls.addObservation(t, KomaSystem.komaToFreq(25.0), 0.92, 25.0, 0.0, profile = AnalysisProfile.HIZLI)
            calmCls.addObservation(t, KomaSystem.komaToFreq(25.0), 0.92, 25.0, 0.0, profile = AnalysisProfile.OTURAKLI)
            t += 80L
        }
        val fastAfter = fastCls.classify(listOf(rast), emptyMap(), profile = AnalysisProfile.HIZLI).first().score
        val calmAfter = calmCls.classify(listOf(rast), emptyMap(), profile = AnalysisProfile.OTURAKLI).first().score

        val fastDelta = abs(fastBase - fastAfter)
        val calmDelta = abs(calmBase - calmAfter)
        assertTrue(
            "Expected OTURAKLI score delta ($calmDelta) to be smaller than HIZLI ($fastDelta)",
            calmDelta <= fastDelta
        )
    }

    @Test
    fun harmonicInstrumentModePreservesFundamentalWithoutOctaveDrop() {
        val sr = PitchTracker.TARGET_SAMPLE_RATE
        val tracker = PitchTracker(sr)

        // 220 Hz pure tone must NOT drop to 110 Hz
        val pcm220 = FloatArray(PitchTracker.FRAME_SIZE) { i ->
            (0.65 * sin(2.0 * PI * 220.0 * i / sr)).toFloat()
        }
        val f220 = tracker.processFrame(
            pcm220, 0, 100L,
            confidenceThreshold = 0.70,
            engineMode = com.example.data.PitchEngineMode.HARMONIC_INSTRUMENT,
            vibratoSmoothing = false
        )
        assertTrue("Expected voiced 220 Hz in harmonic mode", f220.isVoiced)
        assertTrue("220 Hz harmonic mode dropped octave: ${f220.freqHz}", abs(f220.freqHz - 220.0) < 3.0)

        // 392 Hz harmonic-rich tone (fundamental + 2nd + 3rd harmonic) must NOT drop to 196 Hz
        tracker.reset()
        val pcm392 = FloatArray(PitchTracker.FRAME_SIZE) { i ->
            val t = i.toDouble() / sr
            (0.50 * sin(2.0 * PI * 392.0 * t) +
                0.28 * sin(2.0 * PI * 784.0 * t) +
                0.15 * sin(2.0 * PI * 1176.0 * t)).toFloat()
        }
        val f392 = tracker.processFrame(
            pcm392, 0, 200L,
            confidenceThreshold = 0.70,
            engineMode = com.example.data.PitchEngineMode.HARMONIC_INSTRUMENT,
            vibratoSmoothing = false
        )
        assertTrue("Expected voiced 392 Hz in harmonic mode", f392.isVoiced)
        assertTrue("392 Hz harmonic mode dropped octave: ${f392.freqHz}", abs(f392.freqHz - 392.0) < 4.0)
    }

    @Test
    fun entryRegisterAndDescendingContourSeparateMahurWhenTransposed() {
        val cargah = Makam(
            id = "cargah", ad = "Çargâh", dizi = listOf(0, 9, 18, 22, 31, 40, 49, 53),
            agirlik = listOf(1.0, 0.45, 0.5, 0.45, 0.9, 0.45, 0.6, 0.65),
            guclu = 31, seyir = "cikici", ayirtedici = listOf(18, 31), varsayilanKararPerde = 0
        )
        val mahur = Makam(
            id = "mahur", ad = "Mahur", dizi = listOf(0, 9, 18, 22, 31, 40, 49, 53),
            agirlik = listOf(1.0, 0.45, 0.5, 0.45, 0.72, 0.45, 0.62, 0.92),
            guclu = 53, seyir = "inici", ayirtedici = listOf(18, 53), varsayilanKararPerde = 0
        )

        // Transposed +14 komas and +53 komas (one octave higher)
        for (shift in listOf(14.0, 53.0)) {
            val classifier = MakamClassifier()
            val phrase = listOf(53, 53, 53, 49, 49, 40, 40, 31, 22, 18, 9, 0, 0, 0)
            var t = 0L
            for (rep in 0..3) {
                for (n in phrase) {
                    val koma = shift + n
                    classifier.addObservation(
                        timestampMs = t,
                        freqHz = KomaSystem.komaToFreq(koma),
                        confidence = 0.92,
                        continuousKoma = koma,
                        deviationKoma = 0.0
                    )
                    t += 150L
                }
            }
            val top = classifier.classify(listOf(cargah, mahur), emptyMap())
            assertTrue(top.isNotEmpty())
            assertEquals("Expected mahur for shift=$shift", "mahur", top.first().makam.id)
        }
    }

    @Test
    fun modulationTrackerPreservesSignedDeviationInSegments() {
        val rast = Makam(
            id = "rast", ad = "Rast", dizi = listOf(0, 9, 17, 22, 31, 40, 48, 53),
            agirlik = listOf(1.0, 0.45, 0.72, 0.45, 0.9, 0.45, 0.6, 0.7),
            guclu = 31, seyir = "cikici", ayirtedici = listOf(17, 48)
        )
        val tracker = ModulationTracker(minHoldMs = 1000L, initialWarmupMs = 0L)
        val cand = MakamCandidate(rast, 0, "Rast", 0.88, 88, 0.0)
        val hist = DoubleArray(106)
        tracker.update(0L, listOf(cand), listOf(cand), hist)
        repeat(10) {
            tracker.recordPitchSample(continuousKoma = 17.0, absDevKoma = 0.35, currentConf = 88, signedDevKoma = -0.35)
        }
        val segments = tracker.finalizeSegments(3000L)
        assertEquals(1, segments.size)
        assertEquals(0.35, segments[0].avgAbsDeviation, 0.001)
        assertEquals(-0.35, segments[0].avgSignedDeviation, 0.001)
    }

    @Test
    fun batchAnalyzerSegmentsBreathsFiltersOrnamentsAndRecognizesHicaz() {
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

        val frames = mutableListOf<com.example.dsp.PitchFrame>()
        var t = 0L
        fun addNote(relKoma: Double, durationMs: Long, voiced: Boolean = true) {
            val steps = (durationMs / 20L).toInt().coerceAtLeast(1)
            val hz = if (voiced) KomaSystem.komaToFreq(9.0 + relKoma) else 0.0
            repeat(steps) {
                frames.add(com.example.dsp.PitchFrame(t, hz, if (voiced) 0.92 else 0.0, if (voiced) -20.0 else -65.0, voiced))
                t += 20L
            }
        }

        // Phrase 1 (Ezan-like opening with 40 ms off-scale grace blip that must be filtered out)
        addNote(22.0, 600)
        addNote(36.0, 40) // brief ornament blip (< 120 ms)
        addNote(17.0, 700)
        addNote(5.0, 650)
        addNote(0.0, 900)
        // Breath pause (600 ms >= 280 ms)
        addNote(0.0, 600, voiced = false)
        // Phrase 2
        addNote(22.0, 700)
        addNote(31.0, 500)
        addNote(17.0, 600)
        addNote(5.0, 600)
        addNote(0.0, 900)

        val dynamicMatch = listOf(MakamCandidate(hicaz, 9, "Dügâh", 0.85, 86, 0.0))
        val report = com.example.engine.BatchMakamAnalyzer.analyze(
            frames = frames,
            makams = listOf(hicaz, rast),
            personalTemplates = emptyMap(),
            dynamicTop = dynamicMatch
        )
        assertTrue("Expected non-null batch report", report != null)
        report!!
        assertEquals(2, report.phraseCount)
        assertEquals(1, report.breathCount)
        assertTrue("Short recording (<10s voiced) flag should be true", report.isShortRecording)
        assertEquals("hicaz", report.batchTop.first().makam.id)
        assertTrue("Expected agreement with dynamic Hicaz", report.isAgreement)
        assertEquals("Dügâh", report.cadencePerdeName)
        // Off-scale 40 ms ornament at 9+36=45 must NOT appear in noteStats
        assertTrue("Ornament blip should be filtered out", report.noteStats.none { it.komaClass == 45 })
    }

    @Test
    fun batchAnalyzerDetectsDescendingContourAndFlagsDisagreement() {
        val cargah = Makam(
            id = "cargah", ad = "Çargâh", dizi = listOf(0, 9, 18, 22, 31, 40, 49, 53),
            agirlik = listOf(1.0, 0.45, 0.5, 0.45, 0.9, 0.45, 0.6, 0.65),
            guclu = 31, seyir = "cikici", ayirtedici = listOf(18, 31), varsayilanKararPerde = 0
        )
        val mahur = Makam(
            id = "mahur", ad = "Mahur", dizi = listOf(0, 9, 18, 22, 31, 40, 49, 53),
            agirlik = listOf(1.0, 0.45, 0.5, 0.45, 0.72, 0.45, 0.62, 0.92),
            guclu = 53, seyir = "inici", ayirtedici = listOf(18, 53), varsayilanKararPerde = 0
        )

        val frames = mutableListOf<com.example.dsp.PitchFrame>()
        var t = 0L
        val seq = listOf(53 to 700L, 49 to 500L, 40 to 500L, 31 to 500L, 22 to 450L, 18 to 450L, 9 to 450L, 0 to 900L)
        for ((koma, dur) in seq) {
            repeat((dur / 20L).toInt()) {
                frames.add(com.example.dsp.PitchFrame(t, KomaSystem.komaToFreq(koma.toDouble()), 0.93, -18.0, true))
                t += 20L
            }
        }

        // Force disagreement by passing Çargâh as the dynamic candidate
        val dynamicDiff = listOf(MakamCandidate(cargah, 0, "Rast", 0.75, 76, 0.0))
        val report = com.example.engine.BatchMakamAnalyzer.analyze(
            frames = frames,
            makams = listOf(cargah, mahur),
            personalTemplates = emptyMap(),
            dynamicTop = dynamicDiff
        )
        assertTrue(report != null)
        report!!
        assertEquals("inici", report.seyirDetected)
        assertEquals("tiz", report.entryRegister)
        assertEquals("mahur", report.batchTop.first().makam.id)
        assertTrue("Expected disagreement flag", !report.isAgreement)
    }

    @Test
    fun batchAnalyzerReturnsNullWhenVoicedDurationTooShort() {
        val rast = Makam(
            id = "rast", ad = "Rast", dizi = listOf(0, 9, 17, 22, 31, 40, 48, 53),
            agirlik = listOf(1.0, 0.45, 0.72, 0.45, 0.9, 0.45, 0.6, 0.7),
            guclu = 31, seyir = "cikici", ayirtedici = listOf(17, 48)
        )
        val frames = List(30) { i ->
            com.example.dsp.PitchFrame(i * 20L, KomaSystem.komaToFreq(0.0), 0.9, -20.0, true)
        }
        val report = com.example.engine.BatchMakamAnalyzer.analyze(
            frames = frames,
            makams = listOf(rast),
            personalTemplates = emptyMap(),
            dynamicTop = emptyList()
        )
        assertEquals(null, report)
    }

    @Test
    fun sustainGateMergesVibratoAndRejectsShortOrnamentsAndLowConfidence() {
        val gate = com.example.dsp.SustainGate()
        val mode = com.example.data.SustainFilterMode.SIKI
        val baseConf = 0.70 // effective floor in SIKI = 0.82

        // 1. Low-confidence trembling frame must be rejected
        val lowConf = gate.process(
            timestampMs = 0L,
            continuousKoma = 17.0,
            confidence = 0.76,
            baseConfidenceThreshold = baseConf,
            mode = mode
        )
        assertTrue("Expected low-conf frame rejected in SIKI", !lowConf.acceptedForHistogram)
        assertTrue(!lowConf.isLocked)

        // 2. Brief 80 ms nağme must NOT qualify in SIKI (minHoldMs = 420 ms)
        var t = 100L
        var lastShort = lowConf
        repeat(4) {
            lastShort = gate.process(t, 36.0, 0.90, baseConf, mode)
            t += 20L
        }
        assertTrue("80 ms nağme must not be locked in SIKI", !lastShort.isLocked)
        assertTrue("80 ms nağme must be rejected in SIKI", !lastShort.acceptedForHistogram)

        // 3. Sustained note with ±1.8 koma vibrato around Segâh (17.0) must merge into ONE centroid & lock
        val wobble = listOf(17.0, 18.8, 15.2, 18.2, 15.8, 17.5, 16.5, 17.2)
        var lastLocked = lastShort
        repeat(28) { i ->
            lastLocked = gate.process(t, wobble[i % wobble.size], 0.92, baseConf, mode)
            t += 20L
        }
        assertTrue("Expected sustained vibrato tone to lock", lastLocked.isLocked)
        assertTrue("Expected locked frame accepted", lastLocked.acceptedForHistogram)
        assertTrue(
            "Expected merged vibrato centroid near 17.0, got ${lastLocked.stabilizedKoma}",
            abs(lastLocked.stabilizedKoma - 17.0) < 0.65
        )
    }

    @Test
    fun batchAnalyzerSikiModeIsolatesDominantSustainedAnchorsUnderVibrato() {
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

        val frames = mutableListOf<com.example.dsp.PitchFrame>()
        var t = 0L
        val vibratoPattern = listOf(0.0, 1.8, -1.8, 1.2, -1.2, 0.5, -0.5)
        fun addSustainedVibrato(relKoma: Double, durationMs: Long) {
            val steps = (durationMs / 20L).toInt().coerceAtLeast(1)
            repeat(steps) { idx ->
                val hz = KomaSystem.komaToFreq(9.0 + relKoma + vibratoPattern[idx % vibratoPattern.size])
                frames.add(com.example.dsp.PitchFrame(t, hz, 0.92, -18.0, true))
                t += 20L
            }
        }
        fun addNagme(relKoma: Double, durationMs: Long) {
            val steps = (durationMs / 20L).toInt().coerceAtLeast(1)
            val hz = KomaSystem.komaToFreq(9.0 + relKoma)
            repeat(steps) {
                frames.add(com.example.dsp.PitchFrame(t, hz, 0.90, -20.0, true))
                t += 20L
            }
        }

        // Dominant sustained Hicaz anchors (800 ms+ each with ±1.8 koma vibrato) + brief off-scale nağme blips
        addSustainedVibrato(22.0, 860)
        addNagme(33.0, 140)
        addSustainedVibrato(17.0, 840)
        addNagme(28.0, 120)
        addSustainedVibrato(5.0, 820)
        addNagme(11.0, 160)
        addSustainedVibrato(0.0, 960)
        addNagme(42.0, 140)
        addSustainedVibrato(22.0, 760)
        addSustainedVibrato(17.0, 720)
        addSustainedVibrato(5.0, 760)
        addSustainedVibrato(0.0, 940)

        val report = com.example.engine.BatchMakamAnalyzer.analyze(
            frames = frames,
            makams = listOf(hicaz, rast),
            personalTemplates = emptyMap(),
            dynamicTop = emptyList(),
            baseConfidenceThreshold = 0.70,
            sustainMode = com.example.data.SustainFilterMode.SIKI
        )
        assertTrue("Expected non-null SIKI batch report", report != null)
        report!!
        assertTrue("Expected filteredOrnamentMs > 0, got ${report.filteredOrnamentMs}", report.filteredOrnamentMs > 0L)
        assertEquals("hicaz", report.batchTop.first().makam.id)
        val anchorCount = report.noteStats.count { it.isAnchor }
        assertTrue("Expected at least 3 dominant anchors, got $anchorCount", anchorCount >= 3)
        assertTrue("Expected SIKI anchor cap <= 5, got $anchorCount", anchorCount <= 5)
    }

    @Test
    fun sustainGateHysteresisSurvivesLongVibratoCrestWithoutSplittingNote() {
        val gate = com.example.dsp.SustainGate()
        val mode = com.example.data.SustainFilterMode.SIKI // merge 3.6k, grace 240ms, hold 480ms
        var t = 0L
        var out = gate.process(t, 17.0, 0.92, 0.70, mode)
        // Lock cleanly around Segâh (17.0) for 600 ms
        repeat(30) {
            t += 20L
            out = gate.process(t, 17.0, 0.92, 0.70, mode)
        }
        assertTrue("Expected note to be locked", out.isLocked)
        val anchorBefore = out.stabilizedKoma

        // Inject a 120 ms wide vibrato crest (+4.2 komas outside tolerance, < 240 ms grace)
        repeat(6) {
            t += 20L
            out = gate.process(t, 21.2, 0.92, 0.70, mode)
        }
        assertTrue("Vibrato crest < 240 ms must NOT break lock", out.isLocked)

        // Return inside envelope -> anchor must stay centered near 17.0 without drift
        repeat(5) {
            t += 20L
            out = gate.process(t, 17.4, 0.92, 0.70, mode)
        }
        assertTrue("Anchor must remain locked after returning from crest", out.isLocked)
        assertTrue(
            "Anchor drifted unexpectedly: before=$anchorBefore after=${out.stabilizedKoma}",
            abs(out.stabilizedKoma - 17.0) < 0.85
        )
    }

    @Test
    fun batchAnalyzerCollapsesFourDriftingHeavyVibratoNotesIntoFourClusters() {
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

        val frames = mutableListOf<com.example.dsp.PitchFrame>()
        var t = 0L
        // Slow, wide vibrato with 80-100 ms crests hitting ±3.0 komas
        val wideVib = listOf(0.0, 1.5, 3.0, 3.0, 2.5, 1.0, -1.0, -2.8, -3.0, -3.0, -1.5, 0.0)
        fun singNote(relKoma: Double, durationMs: Long) {
            val steps = (durationMs / 20L).toInt().coerceAtLeast(1)
            repeat(steps) { i ->
                val hz = KomaSystem.komaToFreq(9.0 + relKoma + wideVib[i % wideVib.size])
                frames.add(com.example.dsp.PitchFrame(t, hz, 0.92, -19.0, true))
                t += 20L
            }
        }

        // Only 4 real Hicaz notes sung across two passes, with ±1.5 koma repeat drift on the 2nd pass!
        singNote(22.0, 1000)
        singNote(17.0, 960)
        singNote(5.0, 960)
        singNote(0.0, 1100)
        // Breath pause
        repeat(20) {
            frames.add(com.example.dsp.PitchFrame(t, 0.0, 0.0, -65.0, false))
            t += 20L
        }
        // Second pass drifts slightly (+1.4 / -1.4 komas) on the SAME 4 notes
        singNote(23.4, 900)
        singNote(15.6, 900)
        singNote(6.4, 880)
        singNote(1.2, 1050)

        val report = com.example.engine.BatchMakamAnalyzer.analyze(
            frames = frames,
            makams = listOf(hicaz, rast),
            personalTemplates = emptyMap(),
            dynamicTop = emptyList(),
            baseConfidenceThreshold = 0.70,
            sustainMode = com.example.data.SustainFilterMode.SIKI
        )
        assertTrue("Expected non-null report", report != null)
        report!!
        assertEquals("hicaz", report.batchTop.first().makam.id)
        assertEquals(
            "Expected 4 sung drifting vibrato notes to collapse into EXACTLY 4 clusters, got ${report.noteStats.map { it.komaClass }}",
            4,
            report.noteStats.size
        )
    }

    @Test
    fun pitchTrackerSuppressesOctaveGlitchSpikesAndStaysSmooth() {
        val sr = PitchTracker.TARGET_SAMPLE_RATE
        val tracker = PitchTracker(sr)

        fun sineFrame(freqHz: Double): FloatArray = FloatArray(PitchTracker.FRAME_SIZE) { i ->
            (0.60 * sin(2.0 * PI * freqHz * i / sr)).toFloat()
        }

        val baseHz = 220.0
        var t = 0L
        val outputs = mutableListOf<Double>()

        // Establish steady 220 Hz vocal tone across 12 frames (120 ms)
        repeat(12) {
            val f = tracker.processFrame(
                sineFrame(baseHz), 0, t,
                confidenceThreshold = 0.65,
                vibratoSmoothing = true,
                profile = AnalysisProfile.DENGELI
            )
            if (f.isVoiced) outputs.add(f.freqHz)
            t += 10L
        }
        assertTrue("Expected steady voiced output", outputs.size >= 10)

        // Inject 1-frame abrupt octave-down (110 Hz) and octave-up (440 Hz) glitches inside the melody
        val glitchSeq = listOf(220.0, 110.0, 220.0, 220.0, 440.0, 220.0, 220.0, 220.0)
        val afterGlitches = mutableListOf<Double>()
        for (hz in glitchSeq) {
            val f = tracker.processFrame(
                sineFrame(hz), 0, t,
                confidenceThreshold = 0.65,
                vibratoSmoothing = true,
                profile = AnalysisProfile.DENGELI
            )
            if (f.isVoiced) afterGlitches.add(f.freqHz)
            t += 10L
        }
        assertTrue("Expected continuous voiced frames through glitches", afterGlitches.isNotEmpty())
        for (hz in afterGlitches) {
            val komaDiff = abs(KomaSystem.freqToContinuousKoma(hz) - KomaSystem.freqToContinuousKoma(baseHz))
            assertTrue(
                "Expected single-frame octave glitch to stay smoothed near 220 Hz, got $hz Hz ($komaDiff komas away)",
                komaDiff < 4.0
            )
        }
    }

    @Test
    fun pitchTrackerDebouncesShortBurstAndHoldsSoftFade() {
        val sr = PitchTracker.TARGET_SAMPLE_RATE
        val tracker = PitchTracker(sr)

        fun sineFrame(freqHz: Double, amp: Double): FloatArray = FloatArray(PitchTracker.FRAME_SIZE) { i ->
            (amp * sin(2.0 * PI * freqHz * i / sr)).toFloat()
        }

        // 1. Two-frame short burst (~20 ms) must stay unvoiced in smooth vocal mode
        val f1 = tracker.processFrame(sineFrame(220.0, 0.5), 0, 0L, vibratoSmoothing = true)
        val f2 = tracker.processFrame(sineFrame(220.0, 0.5), 0, 10L, vibratoSmoothing = true)
        assertTrue("1-2 frame burst should be debounced", !f1.isVoiced && !f2.isVoiced)

        // 2. Third consecutive frame confirms real vocal onset
        val f3 = tracker.processFrame(sineFrame(220.0, 0.5), 0, 20L, vibratoSmoothing = true)
        assertTrue("Third sustained frame should open voice gate", f3.isVoiced)

        // 3. Soft fade around -44 dB (between CLOSE_RMS_DB -47 and OPEN_RMS_DB -42) stays smoothly open
        var t = 30L
        var softFrame = f3
        repeat(6) {
            softFrame = tracker.processFrame(sineFrame(220.0, 0.009), 0, t, vibratoSmoothing = true)
            t += 10L
        }
        assertTrue("Soft ezan fade above close threshold should stay voiced", softFrame.isVoiced)
    }

    @Test
    fun aeu24PerdeSnappingNeverOutputsPlusMinusKSuffixes() {
        assertEquals(24, KomaSystem.AEU_24_PERDE_KOMAS.size)
        val suffixRegex = Regex("[+-]\\d+k")
        for (k in 0 until KomaSystem.KOMAS_PER_OCTAVE) {
            val name = KomaSystem.getPerdeName(k)
            val tonicName = KomaSystem.getTonicName(k)
            assertTrue("Perde name for $k should not contain +/-k suffix, got '$name'", !suffixRegex.containsMatchIn(name))
            assertTrue("Tonic name for $k should not contain +/-k suffix, got '$tonicName'", !suffixRegex.containsMatchIn(tonicName))
            val rel = KomaSystem.getRelativeDegreeLabel(k, 9)
            assertTrue("Relative degree for $k should snap cleanly, got '$rel'", !rel.startsWith("+"))
        }
        // 28 is 1 koma sharp of Hicaz (27) -> snaps cleanly to Hicaz
        assertEquals("Hicaz", KomaSystem.getPerdeName(28))
        // 16 is 1 koma flat of Segâh (17) -> snaps cleanly to Segâh
        assertEquals("Segâh", KomaSystem.getPerdeName(16))
        // Continuous snapping helper returns canonical AEU index
        val (snapped, dev) = KomaSystem.snapContinuousToAeu24(27.8)
        assertEquals(27, snapped)
        assertTrue("Expected positive deviation from Hicaz, got $dev", dev > 0.5 && dev < 1.0)
    }

    @Test
    fun softGaussianPrefersUssakUnderFlattenedSegahIntonation() {
        val ussak = Makam(
            id = "ussak", ad = "Uşşak", dizi = listOf(0, 8, 13, 22, 31, 35, 44, 53),
            agirlik = listOf(1.0, 0.85, 0.45, 0.9, 0.55, 0.4, 0.35, 0.5),
            guclu = 22, seyir = "cikici", ayirtedici = listOf(8, 22), varsayilanKararPerde = 9
        )
        val buselik = Makam(
            id = "buselik", ad = "Buselik", dizi = listOf(0, 9, 13, 22, 31, 35, 44, 53),
            agirlik = listOf(1.0, 0.5, 0.75, 0.45, 0.9, 0.45, 0.6, 0.6),
            guclu = 31, seyir = "cikici-inici", ayirtedici = listOf(9, 13), varsayilanKararPerde = 9
        )
        val kurdi = Makam(
            id = "kurdi", ad = "Kürdî", dizi = listOf(0, 4, 13, 22, 31, 35, 44, 53),
            agirlik = listOf(1.0, 0.85, 0.5, 0.9, 0.5, 0.4, 0.4, 0.5),
            guclu = 22, seyir = "cikici", ayirtedici = listOf(4, 22), varsayilanKararPerde = 9
        )

        val classifier = MakamClassifier()
        // Real Turkish ezan Uşşak sung on Dügâh (9) with Segâh flattened ~2 komas (8 -> 6)
        val shift = 9.0
        val notes = listOf(0.0, 0.0, 6.0, 6.0, 6.0, 13.0, 22.0, 22.0, 22.0, 31.0, 22.0, 13.0, 6.0, 6.0, 0.0, 0.0)
        var t = 0L
        for (rep in 0..3) {
            for (n in notes) {
                val koma = shift + n
                repeat(4) {
                    classifier.addObservation(
                        timestampMs = t,
                        freqHz = KomaSystem.komaToFreq(koma),
                        confidence = 0.92,
                        continuousKoma = koma,
                        deviationKoma = 0.0
                    )
                    t += 20L
                }
            }
        }
        val top = classifier.classify(listOf(ussak, buselik, kurdi), emptyMap(), useShortWindow = false)
        assertTrue("Expected top candidates", top.isNotEmpty())
        assertEquals(
            "Uşşak should remain #1 even when Segâh is sung 2 komas flat (got ${top.map { "${it.makam.ad}:${it.confidencePercent}" }})",
            "ussak",
            top.first().makam.id
        )
    }

    @Test
    fun softGaussianPreservesRastHicazKurdiSeparation() {
        val rast = Makam(
            id = "rast", ad = "Rast", dizi = listOf(0, 9, 17, 22, 31, 40, 48, 53),
            agirlik = listOf(1.0, 0.45, 0.72, 0.45, 0.9, 0.45, 0.6, 0.7),
            guclu = 31, seyir = "cikici", ayirtedici = listOf(17, 48), varsayilanKararPerde = 0
        )
        val hicaz = Makam(
            id = "hicaz", ad = "Hicaz", dizi = listOf(0, 5, 17, 22, 31, 39, 44, 53),
            agirlik = listOf(1.0, 0.82, 0.85, 0.9, 0.5, 0.5, 0.4, 0.55),
            guclu = 22, seyir = "cikici-inici", ayirtedici = listOf(5, 17), varsayilanKararPerde = 9
        )
        val kurdi = Makam(
            id = "kurdi", ad = "Kürdî", dizi = listOf(0, 4, 13, 22, 31, 35, 44, 53),
            agirlik = listOf(1.0, 0.85, 0.5, 0.9, 0.5, 0.4, 0.4, 0.5),
            guclu = 22, seyir = "cikici", ayirtedici = listOf(4, 22), varsayilanKararPerde = 9
        )

        val classifier = MakamClassifier()
        val notes = listOf(0, 9, 17, 22, 31, 40, 48, 53, 48, 40, 31, 22, 17, 9, 0)
        var t = 0L
        for (rep in 0..3) {
            for (n in notes) {
                repeat(4) {
                    classifier.addObservation(
                        timestampMs = t,
                        freqHz = KomaSystem.komaToFreq(n.toDouble()),
                        confidence = 0.93,
                        continuousKoma = n.toDouble(),
                        deviationKoma = 0.0
                    )
                    t += 20L
                }
            }
        }
        val top = classifier.classify(listOf(rast, hicaz, kurdi), emptyMap(), useShortWindow = false)
        assertTrue("Expected non-empty candidates", top.isNotEmpty())
        assertEquals("Rast must clearly beat Hicaz and Kürdî", "rast", top.first().makam.id)
    }
}
