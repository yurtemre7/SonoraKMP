package de.yurtemre.sonora.shared.audio.eq

import de.yurtemre.sonora.shared.audio.EqGains
import de.yurtemre.sonora.shared.model.EqMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EqProfileTest {
    @Test fun emptyAndZeroGainProfilesAreFlat() {
        assertTrue(EqProfile().isFlat)
        assertTrue(EqProfile(0.0, listOf(EqFilter(EqFilterType.PEAK, 1000.0, 0.0, 1.0))).isFlat)
    }

    @Test fun preampOrGainMakesItNonFlat() {
        assertFalse(EqProfile(-3.0).isFlat)
        assertFalse(EqProfile(0.0, listOf(EqFilter(EqFilterType.LOW_SHELF, 100.0, 2.0, 0.7))).isFlat)
    }

    @Test fun effectiveFiltersDropZeroGain() {
        val a = EqFilter(EqFilterType.PEAK, 1000.0, 0.0, 1.0)
        val b = EqFilter(EqFilterType.PEAK, 2000.0, -1.5, 1.0)
        assertEquals(listOf(b), EqProfile(0.0, listOf(a, b)).effectiveFilters)
    }

    @Test fun parametricWinsOverEveryAudiofxMode() {
        assertEquals(EqMode.Parametric, EqGains.mode(true, true, true, true, parametric = true))
        assertEquals(EqMode.LoFi, EqGains.mode(true, true, true, true))
        assertEquals(EqMode.Off, EqGains.mode(false, false, false, false))
    }
}
