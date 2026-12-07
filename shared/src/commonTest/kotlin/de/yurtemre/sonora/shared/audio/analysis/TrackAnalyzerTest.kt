package de.yurtemre.sonora.shared.audio.analysis

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackAnalyzerTest {
    /**
     * Decaying 150 Hz thumps every beat at [bpm] for [seconds]; every [accentEvery]th one is louder. Mono, peak about
     * [level]. A stand-in for a kick drum: strong onsets on a known grid and nothing else.
     */
    private fun clicks(bpm: Double, seconds: Int, sampleRate: Int = 44_100, accentEvery: Int = 4, level: Float = 0.5f): FloatArray {
        val out = FloatArray(seconds * sampleRate)
        val period = 60.0 / bpm
        val len = (0.03 * sampleRate).toInt()
        var beat = 0
        var t = 0.0
        while (t < seconds - 0.05) {
            val start = (t * sampleRate).toInt()
            val gain = if (beat % accentEvery == 0) 1f else 0.6f
            for (i in 0 until len) {
                if (start + i >= out.size) break
                out[start + i] += (gain * level * exp(-i / (0.006 * sampleRate)) * sin(2 * PI * 150 * i / sampleRate)).toFloat()
            }
            t += period
            beat++
        }
        return out
    }

    private fun analyze(mono: FloatArray, sampleRate: Int = 44_100, channels: Int = 1, chunk: Int = 4096): AnalysisResult {
        val a = TrackAnalyzer(sampleRate, channels)
        var pos = 0
        while (pos < mono.size) {
            val n = minOf(chunk, mono.size - pos)
            a.process(Array(channels) { mono.copyOfRange(pos, pos + n) }, n)
            pos += n
        }
        return a.result()
    }

    private fun assertBpm(expected: Double, r: AnalysisResult, tolerance: Double = 2.0) {
        val bpm = assertNotNull(r.bpm, "no tempo found, confidence ${r.bpmConfidence}")
        assertEquals(expected, bpm, tolerance, "bpm $bpm confidence ${r.bpmConfidence}")
        assertTrue(r.bpmConfidence >= 0.5, "confidence ${r.bpmConfidence}")
    }

    @Test fun findsTempoOfAClickTrain() {
        for (bpm in listOf(90.0, 100.0, 128.0, 140.0, 150.0)) assertBpm(bpm, analyze(clicks(bpm, 30)))
    }

    @Test fun tempoDoesNotDependOnSampleRateOrChannelsOrChunking() {
        val at48 = clicks(100.0, 30, sampleRate = 48_000)
        assertBpm(100.0, analyze(at48, 48_000, channels = 2, chunk = 1000))
        assertEquals(analyze(at48, 48_000, chunk = 777).bpm, analyze(at48, 48_000, chunk = 8192).bpm)
    }

    @Test fun accentedBarFoldsToTheBeatNotTheBar() {
        // Every fourth beat is louder, so the strongest repeat is the bar (60 BPM); the beat is what is reported.
        assertBpm(120.0, analyze(clicks(120.0, 40)))
    }

    @Test fun slowTempoBelowThePreferredRangeIsKept() {
        assertBpm(70.0, analyze(clicks(70.0, 40)))
    }

    @Test fun noiseAndTonesHaveNoTempo() {
        val rng = Random(7)
        val noise = FloatArray(44_100 * 30) { (rng.nextFloat() - 0.5f) * 0.2f }
        assertNull(analyze(noise).bpm)
        val tone = FloatArray(44_100 * 30) { (0.3 * sin(2 * PI * 440 * it / 44_100)).toFloat() }
        assertNull(analyze(tone).bpm)
    }

    @Test fun tooShortForATempo() {
        val r = analyze(clicks(120.0, 5))
        assertNull(r.bpm)
        assertNotNull(r.energy)
    }

    @Test fun silenceIsAResultWithoutEnergyOrTempo() {
        val r = analyze(FloatArray(44_100 * 20))
        assertNull(r.bpm)
        assertEquals(0.0, r.energy!!, 1e-9)
    }

    @Test fun nothingFedGivesNothing() {
        val r = TrackAnalyzer(44_100, 2).result()
        assertNull(r.bpm)
        assertNull(r.energy)
    }

    @Test fun energyRisesWithLevelDensityAndBrightness() {
        val rng = Random(3)
        val calm = FloatArray(44_100 * 20) { (0.02 * sin(2 * PI * 220 * it / 44_100)).toFloat() }
        val soft = clicks(100.0, 20, level = 0.05f)
        val loudNoise = FloatArray(44_100 * 20) { (rng.nextFloat() - 0.5f) * 1.2f }
        val e = listOf(calm, soft, loudNoise).map { analyze(it).energy!! }
        assertTrue(e.all { it in 0.0..1.0 }, "$e")
        assertTrue(e[0] < e[2], "$e")
        assertTrue(e[1] < e[2], "$e")
        assertTrue(e[2] > 0.6, "$e")
        assertTrue(e[0] < 0.3, "$e")
    }

    @Test fun rejectsUnsupportedFormats() {
        var failed = 0
        try { TrackAnalyzer(100, 2) } catch (_: IllegalArgumentException) { failed++ }
        try { TrackAnalyzer(44_100, 0) } catch (_: IllegalArgumentException) { failed++ }
        assertEquals(2, failed)
    }
}
