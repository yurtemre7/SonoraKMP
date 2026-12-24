package de.yurtemre.sonora.shared.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RememberedPositionStoreTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test fun flushWritesAndANewStoreLoadsIt() = runBlocking {
        val blob = InMemoryQueueBlobStore()
        val store = RememberedPositionStore(blob, scope, debounceMs = 60_000)
        store.load()
        store.remember("/a.mp3", 120_000)
        assertNull(blob.read(), "debounced: nothing written yet")
        store.flush()
        repeat(50) { if (blob.read() == null) delay(20) }
        val again = RememberedPositionStore(blob, scope)
        again.load()
        assertEquals(120_000L, again.peek("/a.mp3"))
    }

    @Test fun forgetRemovesAndEarlyChangesStayNewerThanStoredOnes() = runBlocking {
        val blob = InMemoryQueueBlobStore()
        val first = RememberedPositionStore(blob, scope, debounceMs = 1)
        first.load(); first.remember("/a", 20_000); first.remember("/b", 30_000)
        // The two may be written one after the other.
        withTimeout(10_000) { while (blob.read()?.contains("/b") != true) delay(10) }
        val second = RememberedPositionStore(blob, scope, capacity = 2, debounceMs = 60_000)
        second.remember("/c", 40_000) // before load
        second.load()
        assertEquals(40_000L, second.peek("/c"))
        assertNull(second.peek("/a"), "capacity 2: the oldest stored entry is dropped")
        second.forget("/c")
        assertNull(second.peek("/c"))
    }
}
