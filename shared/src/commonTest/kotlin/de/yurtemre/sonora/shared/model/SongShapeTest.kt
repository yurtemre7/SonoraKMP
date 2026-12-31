package de.yurtemre.sonora.shared.model

import de.yurtemre.sonora.shared.audio.analysis.ShapeRecorder
import de.yurtemre.sonora.shared.model.SongMoment.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SongShapeTest {
    private val moments = listOf(SongMoment(30_000, Kind.Break), SongMoment(60_000, Kind.Drop), SongMoment(90_000, Kind.Part))

    @Test fun momentsSurviveTheDatabaseAndUnknownOnesAreSkipped() {
        assertEquals(moments, SongMoment.decode(SongMoment.encode(moments)))
        assertEquals(emptyList(), SongMoment.decode(""))
        assertEquals(listOf(SongMoment(5, Kind.Drop)), SongMoment.decode("x1,d5,d,b?"))
    }

    @Test fun aClipShowsOnlyItsOwnMomentsCountedFromItsStart() {
        val shape = SongShape(moments, 120_000, null)
        assertEquals(moments, shape.momentsIn(0, 120_000))
        assertEquals(listOf(SongMoment(10_000, Kind.Drop)), shape.momentsIn(50_000, 40_000))
    }

    /** First half quiet, second half loud with half its power in the bass. */
    private fun halves(frames: Int) = ShapeRecorder().apply {
        repeat(frames) { if (it < frames / 2) add(0.0, 0.01, 0.0) else add(0.5, 0.5, 0.0) }
    }.bands()!!

    @Test fun waveformFollowsTheMusicWhateverTheLength() {
        for (frames in listOf(500, 801, 10_000, 100_000)) {
            val shape = SongShape(emptyList(), 100_000, halves(frames))
            assertTrue(shape.points <= 2 * SongShape.MIN_POINTS, "$frames")
            val wave = assertNotNull(shape.waveform(0, 100_000, 50))
            assertEquals(0.1f, wave.level[10], 0.01f, "$frames")
            assertEquals(1f, wave.level[40], 0.02f, "$frames")
            assertEquals(0f, wave.bass[10])
            assertEquals(0.71f, wave.bass[40], 0.02f)
        }
    }

    @Test fun waveformOfAClipStartsAtTheClip() {
        val wave = SongShape(emptyList(), 100_000, halves(10_000)).waveform(60_000, 30_000, 10)!!
        assertTrue(wave.level.all { it > 0.95f })
    }

    @Test fun nothingToDrawIsNoWaveform() {
        assertNull(SongShape.Unreadable.waveform(0, 100_000, 50))
        assertNull(SongShape(emptyList(), 100_000, ByteArray(300)).waveform(0, 100_000, 50))
        assertNull(SongShape(emptyList(), 100_000, halves(500)).waveform(0, 0, 50))
    }
}
