package de.yurtemre.sonora.devicesync

import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceSyncDiscoveryHubTest {
    private val sender = DiscoveredSender("Sonora-aaaa", "Pixel", "192.168.1.5", 4000)
    private val own = DiscoveredSender("Sonora-bbbb", "This phone", "192.168.1.9", 4001)

    private class Fake {
        var started = 0
        var stopped = 0
        val emissions = MutableSharedFlow<List<DiscoveredSender>>(replay = 1)
        val upstream: () -> Flow<List<DiscoveredSender>> = {
            callbackFlow {
                started++
                trySend(emptyList())
                val job = launch { emissions.collect { trySend(it) } }
                awaitClose { stopped++; job.cancel() }
            }
        }
    }

    @Test fun theReceiverScreenSeesWhatTheWarmUpAlreadyFoundWithoutASecondSearch() = runTest {
        val fake = Fake()
        val hub = DeviceSyncDiscoveryHub(backgroundScope, fake.upstream, graceMs = 5_000)
        val warm = hub.warm()
        runCurrent()
        fake.emissions.emit(listOf(sender))
        runCurrent()
        assertEquals(listOf(sender), HubSenderDiscovery(hub).discover().first())
        assertEquals(1, fake.started)
        warm.close()
    }

    @Test fun theSearchOutlivesTheScreenOnlyWhileWarmAndStopsAfterTheGraceTimeOtherwise() = runTest {
        val fake = Fake()
        val hub = DeviceSyncDiscoveryHub(backgroundScope, fake.upstream, graceMs = 5_000)
        val warm = hub.warm()
        HubSenderDiscovery(hub).discover().first() // screen opens and closes
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(0, fake.stopped) // the warm-up still holds it
        warm.close()
        advanceTimeBy(5_100)
        runCurrent()
        assertEquals(1, fake.stopped)
    }

    @Test fun ownAdvertisementIsLeftOut() = runTest {
        val fake = Fake()
        val hub = DeviceSyncDiscoveryHub(backgroundScope, fake.upstream, graceMs = 1_000)
        val ownName = MutableStateFlow<String?>("Sonora-bbbb")
        val warm = hub.warm()
        runCurrent()
        fake.emissions.emit(listOf(sender, own))
        runCurrent()
        assertEquals(listOf(sender), HubSenderDiscovery(hub) { ownName.value }.discover().first())
        ownName.value = null
        assertEquals(listOf(sender, own), HubSenderDiscovery(hub) { ownName.value }.discover().first())
        warm.close()
    }

    @Test fun aFailedSearchReachesTheReceiverScreen() = runTest {
        val hub = DeviceSyncDiscoveryHub(backgroundScope, { flow { throw IOException("discovery_failed:3") } }, graceMs = 1_000)
        assertFailsWith<IOException> { HubSenderDiscovery(hub).discover().first() }
    }
}
