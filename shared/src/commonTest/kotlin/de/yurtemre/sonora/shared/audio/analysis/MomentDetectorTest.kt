package de.yurtemre.sonora.shared.audio.analysis

import de.yurtemre.sonora.shared.model.SongMoment
import de.yurtemre.sonora.shared.model.SongMoment.Kind
import de.yurtemre.sonora.shared.model.SongShape
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Synthetic songs, put together from a pad, a kick with bass, and hi-hats, so that the right answer is known. */
class MomentDetectorTest {
    /** [seconds] of music with the given loudness of each layer. */
    private class Section(val seconds: Int, val pad: Double = 0.1, val beat: Double = 0.0, val hats: Double = 0.0)

    private val rate = 22_050

    private fun analyse(vararg song: Section): SongShape {
        val rng = Random(5)
        val analyzer = TrackAnalyzer(rate, 1)
        var last = 0f
        var t = 0
        for (section in song) {
            val chunk = FloatArray(section.seconds * rate) {
                val sinceBeat = (t % (rate / 2)).toDouble() / rate
                val noise = rng.nextFloat() - 0.5f
                val bright = noise - last // the difference of neighbours leaves mostly treble
                last = noise
                val time = t++.toDouble() / rate
                (section.pad * (sin(2 * PI * 440 * time) + sin(2 * PI * 1000 * time)) / 2 +
                    section.beat * exp(-sinceBeat * 6) * sin(2 * PI * 60 * time) +
                    section.hats * exp(-(sinceBeat % 0.25) * 30) * bright).toFloat()
            }
            analyzer.process(arrayOf(chunk))
        }
        return analyzer.result().shape
    }

    /** A drop is placed on its beat. Music stops with the last beat before a break, up to half a second earlier. */
    private fun assertMoments(expected: List<Pair<Int, Kind>>, actual: List<SongMoment>) {
        assertEquals(expected.map { it.second }, actual.map { it.kind }, "$actual")
        for ((e, a) in expected.zip(actual)) assertTrue(abs(e.first * 1000 - a.positionMs) <= if (a.kind == Kind.Break) 500 else 50, "expected ${e.first} s: $actual")
    }

    @Test fun findsTheBreakAndTheDropAfterIt() {
        val shape = analyse(Section(40, beat = 0.6, hats = 0.2), Section(20), Section(40, beat = 0.6, hats = 0.2))
        assertMoments(listOf(40 to Kind.Break, 60 to Kind.Drop), shape.moments)
        assertEquals(100_000L, shape.lengthMs)
    }

    @Test fun aSongWithSeveralDropsGetsThemAll() {
        val full = Section(32, beat = 0.6, hats = 0.2)
        val moments = analyse(full, Section(16), full, Section(16), full).moments
        assertMoments(listOf(32 to Kind.Break, 48 to Kind.Drop, 80 to Kind.Break, 96 to Kind.Drop), moments)
    }

    /** The case a listener pointed out: the last layer comes in halfway through, and the song gets no louder. */
    @Test fun trebleThatJoinsHalfwayThroughADropIsADropToo() {
        val moments = analyse(
            Section(30, beat = 0.3, hats = 0.02), Section(30, pad = 0.05), Section(30, beat = 0.6, hats = 0.04),
            Section(30, beat = 0.6, hats = 0.08), Section(20, pad = 0.05),
        ).moments
        val drops = moments.filter { it.kind == Kind.Drop }.map { it.positionMs }
        assertEquals(2, drops.size, "$moments")
        assertEquals(60_000L, drops[0])
        assertTrue(abs(drops[1] - 90_000) <= 1_000, "$moments") // on a beat close by: no beat is louder than the others here
    }

    /** All of it comes back at once except the bass, which never left: that could be a drop or just the next verse. */
    @Test fun aReturnWithoutBassIsAskedAboutAndNotCalledADrop() {
        val full = Section(40, pad = 0.2, beat = 0.05, hats = 0.2)
        val moments = analyse(full, Section(20, pad = 0.1, beat = 0.05, hats = 0.04), full).moments
        assertMoments(listOf(40 to Kind.Break, 60 to Kind.Maybe), moments)
    }

    /** Rock that is loud all the way: only an instrument more or less tells verse from chorus. */
    @Test fun smallChangesCountWhenASongHasNoBigOnes() {
        val verse = Section(30, pad = 0.1, beat = 0.6, hats = 0.1)
        val chorus = Section(30, pad = 0.2, beat = 0.6, hats = 0.15)
        val moments = analyse(verse, chorus, verse, chorus).moments
        assertEquals(3, moments.size, "$moments")
        for ((e, m) in listOf(30, 60, 90).zip(moments)) assertTrue(abs(e * 1000 - m.positionMs) <= 5_000, "$moments")
        assertTrue(moments.none { it.kind == Kind.Drop || it.kind == Kind.Maybe }, "$moments")
    }

    @Test fun musicThatStaysTheSameHasNoMoments() {
        assertEquals(emptyList(), analyse(Section(100, beat = 0.6, hats = 0.2)).moments)
    }

    @Test fun musicThatSetsInAfterAnIntroIsNoDrop() {
        assertTrue(analyse(Section(14), Section(80, beat = 0.6, hats = 0.2)).moments.none { it.kind == Kind.Drop })
    }

    @Test fun silenceAndVeryShortSongsHaveNone() {
        assertEquals(emptyList(), analyse(Section(60, pad = 0.0)).moments)
        assertEquals(emptyList(), analyse(Section(10), Section(10, beat = 0.6)).moments)
    }
}
