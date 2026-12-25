package de.yurtemre.sonora.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorStepsTest {
    private data class Step(val ms: Float, val progress: Float)

    /** The steps of one change on a display of [hz] whose first frame comes [offset] of a frame late. */
    private fun steps(hz: Int, offset: Float): List<Step> {
        val steps = ColorSteps()
        return generateSequence(offset * 1000f / hz) { it + 1000f / hz }.takeWhile { it < 500f }
            .mapNotNull { ms -> steps.at(ms)?.let { Step(ms, it) } }.toList()
    }

    @Test fun noStepAndNoPauseStandsOut() {
        for (hz in listOf(60, 90, 120, 144)) for (tenth in 0..9) {
            val shown = listOf(Step(0f, 0f)) + steps(hz, tenth / 10f)
            val what = "$hz Hz: $shown"
            assertTrue(what, shown.size - 1 in 6..8)
            assertEquals(what, 1f, shown.last().progress)
            shown.zipWithNext { a, b ->
                assertTrue(what, b.ms - a.ms <= 78f) // the longest wait and one frame
                assertTrue(what, b.progress - a.progress <= 0.3f) // the curve alone makes up to 0.15 in a frame at 60 Hz
            }
        }
    }
}
