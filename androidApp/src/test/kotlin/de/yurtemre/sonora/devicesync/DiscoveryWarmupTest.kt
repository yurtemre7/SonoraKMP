package de.yurtemre.sonora.devicesync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DiscoveryWarmupTest {
    private var warmed = 0
    private var closed = 0
    private val warm = { warmed++; AutoCloseable { closed++ } }

    @Test fun startsAfterTheDelayAndReleasesWhenTurnedOff() = runTest {
        val enabled = MutableStateFlow(true)
        val job = launch { runDiscoveryWarmup(enabled, { true }, warm, startDelayMs = 1_500) }
        runCurrent()
        assertEquals(0, warmed)
        advanceTimeBy(1_400)
        assertEquals(0, warmed)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(1, warmed)
        enabled.value = false
        runCurrent()
        assertEquals(1, closed)
        job.cancel()
    }

    @Test fun turningOffDuringTheDelayNeverStartsTheSearch() = runTest {
        val enabled = MutableStateFlow(true)
        val job = launch { runDiscoveryWarmup(enabled, { true }, warm, startDelayMs = 1_500) }
        runCurrent()
        enabled.value = false
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(0, warmed)
        assertEquals(0, closed)
        job.cancel()
    }

    @Test fun staysIdleWithoutTheLocalNetworkGrant() = runTest {
        val job = launch { runDiscoveryWarmup(MutableStateFlow(true), { false }, warm, startDelayMs = 100) }
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(0, warmed)
        job.cancel()
    }

    @Test fun cancellingReleasesTheSearch() = runTest {
        val job = launch { runDiscoveryWarmup(MutableStateFlow(true), { true }, warm) }
        runCurrent()
        assertEquals(1, warmed)
        job.cancel()
        runCurrent()
        assertEquals(1, closed)
    }
}
