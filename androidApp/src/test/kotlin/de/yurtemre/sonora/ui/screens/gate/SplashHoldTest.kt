package de.yurtemre.sonora.ui.screens.gate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashHoldTest {
    private var now = 5_000L
    private val splash = SplashHold { now }

    @Test fun staysUntilTheSettingsAndTheGateAreReady() {
        assertTrue(splash.keep())
        splash.onGateDecided()
        assertTrue(splash.keep())
        splash.onSettingsLoaded()
        assertFalse(splash.keep())
    }

    @Test fun givesUpWhenTheStartIsSlow() {
        now += SplashHold.MAX_MS - 1
        assertTrue(splash.keep())
        now++
        assertFalse(splash.keep())
    }
}
