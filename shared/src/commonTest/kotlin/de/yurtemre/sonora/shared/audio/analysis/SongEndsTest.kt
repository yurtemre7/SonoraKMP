package de.yurtemre.sonora.shared.audio.analysis

import de.yurtemre.sonora.shared.model.SongShape
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SongEndsTest {
    /** A song of 200 s, four points a second, with the level in dB at each second. */
    private fun find(level: (second: Double) -> Double): SongEnds.Ends {
        val bands = ByteArray(800 * SongShape.BANDS) { i ->
            val wobble = (i / SongShape.BANDS) % 3 - 1.0
            ((level(i / SongShape.BANDS / 4.0) + wobble + 60) / 60 * 255).toInt().coerceIn(0, 255).toByte()
        }
        return SongEnds.find(SongShape(emptyList(), 200_000, bands))
    }

    private fun assertNear(expected: Long, actual: Long?) =
        assertTrue(abs(assertNotNull(actual) - expected) <= 1_000, "$actual instead of $expected")

    @Test fun aQuietStartAndEndAreFoundAfterTheSilence() {
        val ends = find { if (it < 3 || it > 197) -60.0 else if (it < 20 || it >= 180) -25.0 else -12.0 }
        assertNear(20_000, ends.introEndMs)
        assertNear(180_000, ends.outroStartMs)
    }

    @Test fun aSongThatGoesOnBuildingUpStillHasAnIntro() =
        assertNear(30_000, find { if (it < 30) -32.0 else if (it < 90) -20.0 else -12.0 }.introEndMs)

    @Test fun noneIsInventedForASongThatIsFullOrFades() {
        for (level in listOf<(Double) -> Double>(
            { -12.0 },
            { if (it < 2 || it > 198) -60.0 else -12.0 }, // silence
            { if (it < 15) -45.0 + it * 2.2 else if (it > 185) -12.0 - (it - 185) * 2.2 else -12.0 }, // fades
            { if (it > 197) -25.0 else -12.0 }, // the last chord
            { if (it in 90.0..110.0) -28.0 else -12.0 }, // a break in the middle
        )) {
            val ends = find(level)
            assertNull(ends.introEndMs)
            assertNull(ends.outroStartMs)
        }
    }

    @Test fun nothingToSayWithoutALevelOrInAJingle() {
        assertNull(SongEnds.find(SongShape.Unreadable).introEndMs)
        assertNull(SongEnds.find(SongShape(emptyList(), 30_000, ByteArray(1200) { if (it < 300) 50 else 120 })).introEndMs)
    }
}
