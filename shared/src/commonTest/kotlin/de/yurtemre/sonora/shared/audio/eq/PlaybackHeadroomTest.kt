package de.yurtemre.sonora.shared.audio.eq

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaybackHeadroomTest {
    private val boosts = "Filter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.00\nFilter 2: ON LSC Fc 105 Hz Gain 4.0 dB Q 0.70\n"

    private fun peakDb(p: EqProfile, rate: Int): Double =
        EqResponse.responseDb(p.effectiveFilters, rate, EqResponse.logGrid(4096), p.preampDb).max()

    @Test fun missingPreampGetsTheAutoPreampSoBoostsCannotClip() {
        val p = AutoEqParser.parseForPlayback(boosts)
        assertTrue(p.preampDb <= -6.0, "preamp ${p.preampDb}")
        for (rate in listOf(44_100, 48_000, 96_000)) {
            assertTrue(peakDb(p, rate) <= 0.1, "peak ${peakDb(p, rate)} dB at $rate Hz")
        }
    }

    @Test fun anExplicitPreampIsKept() {
        assertEquals(-2.0, AutoEqParser.parseForPlayback("Preamp: -2.0 dB\n$boosts").preampDb)
        assertEquals(0.0, AutoEqParser.parseForPlayback("Preamp: 0 dB\n$boosts").preampDb)
    }

    @Test fun cutsAndEmptyProfilesNeedNoPreamp() {
        assertEquals(0.0, AutoEqParser.parseForPlayback("Filter 1: ON PK Fc 1000 Hz Gain -4.0 dB Q 1.00").preampDb)
        assertEquals(EqProfile(), AutoEqParser.parseForPlayback(""))
    }
}
