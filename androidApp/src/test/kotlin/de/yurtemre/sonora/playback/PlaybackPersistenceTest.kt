package de.yurtemre.sonora.playback

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import de.yurtemre.sonora.shared.settings.InMemoryQueueBlobStore
import de.yurtemre.sonora.shared.settings.PlaybackStateStore
import de.yurtemre.sonora.shared.settings.QueueBlobStore
import de.yurtemre.sonora.shared.settings.SavedPlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The service-side saved-queue hooks: debounce, periodic position, pause save, clear and restore gating. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackPersistenceTest {
    private class MemoryDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    /** Lets a test plant corrupt content and count writes. */
    private class SpyBlob : QueueBlobStore {
        var text: String? = null
        var writes = 0
        override suspend fun read(): String? = text
        override suspend fun write(text: String) { writes++; this.text = text }
        override suspend fun delete() { text = null }
    }

    private fun saved(songId: Long = 2, queue: List<Long> = listOf(1, 2, 3), pos: Long = 0) = SavedPlaybackState(
        songId = songId, queueIds = queue, originalQueueIds = queue, positionMs = pos, isShuffled = false,
    )

    private var current: SavedPlaybackState? = saved()
    private var position = 0L
    private var restoreOn = true
    private var periodicTicks = 0
    private val blob = SpyBlob()
    private val ds = MemoryDataStore()
    private val store = PlaybackStateStore(ds, blob)

    private fun TestScope.persistence() = PlaybackPersistence(
        store, backgroundScope, { current }, { position }, { restoreOn }, { periodicTicks++ },
    )

    @Test fun burstOfQueueEditsSavesOnceAfterTheDebounce() = runTest {
        val p = persistence()
        repeat(5) { p.onTrackChanged(); advanceTimeBy(100) }
        runCurrent()
        assertNull(store.load(), "still inside the debounce window")
        advanceTimeBy(PlaybackPersistence.SAVE_DEBOUNCE_MS)
        runCurrent()
        assertEquals(1, blob.writes)
        assertEquals(saved(), store.load())
    }

    @Test fun savedSnapshotIsTheOneReadWhenTheDebounceFires() = runTest {
        val p = persistence()
        p.onTrackChanged()
        current = saved(songId = 3)
        advanceTimeBy(PlaybackPersistence.SAVE_DEBOUNCE_MS + 1)
        runCurrent()
        assertEquals(3L, store.load()?.songId)
    }

    @Test fun nothingLoadedMeansNothingSaved() = runTest {
        current = null
        val p = persistence()
        p.saveNow()
        p.onIsPlayingChanged(false)
        runCurrent()
        assertNull(store.load())
        assertEquals(0, blob.writes)
    }

    @Test fun saveNowCancelsAPendingDebouncedSave() = runTest {
        val p = persistence()
        p.onTrackChanged()
        p.saveNow()
        runCurrent()
        assertEquals(1, blob.writes)
        advanceTimeBy(PlaybackPersistence.SAVE_DEBOUNCE_MS * 2)
        runCurrent()
        assertEquals(1, blob.writes, "no second save from the debounce")
    }

    @Test fun playingSavesThePositionEveryPeriodAndPausingSavesTheWholeState() = runTest {
        val p = persistence()
        p.saveNow()
        runCurrent()
        p.onIsPlayingChanged(true)
        position = 15_000
        advanceTimeBy(PlaybackPersistence.PERIODIC_MS - 1)
        runCurrent()
        assertEquals(0L, store.load()?.positionMs, "not yet")
        advanceTimeBy(1)
        runCurrent()
        assertEquals(15_000L, store.load()?.positionMs)
        assertEquals(1, periodicTicks)

        position = 31_000
        advanceTimeBy(PlaybackPersistence.PERIODIC_MS)
        runCurrent()
        assertEquals(31_000L, store.load()?.positionMs)
        assertEquals(2, periodicTicks)

        // pause: the position the snapshot carries is stored and the periodic job stops
        current = saved(pos = 40_000)
        p.onIsPlayingChanged(false)
        runCurrent()
        assertEquals(40_000L, store.load()?.positionMs)
        advanceTimeBy(PlaybackPersistence.PERIODIC_MS * 3)
        runCurrent()
        assertEquals(2, periodicTicks)
    }

    @Test fun repeatedPlayingCallbacksStartOnlyOnePeriodicJob() = runTest {
        val p = persistence()
        p.onIsPlayingChanged(true)
        p.onIsPlayingChanged(true)
        advanceTimeBy(PlaybackPersistence.PERIODIC_MS)
        runCurrent()
        assertEquals(1, periodicTicks)
    }

    @Test fun clearRemovesTheSavedSessionAndStopsSaving() = runTest {
        val p = persistence()
        p.saveNow()
        runCurrent()
        p.onIsPlayingChanged(true)
        p.onTrackChanged()
        p.clear()
        runCurrent()
        assertNull(store.load())
        assertNull(blob.text)
        advanceTimeBy(PlaybackPersistence.PERIODIC_MS * 2)
        runCurrent()
        assertNull(store.load())
        assertEquals(0, periodicTicks)
    }

    @Test fun restoreReturnsTheSavedQueuePositionAndShuffle() = runTest {
        current = saved(pos = 12_345).copy(isShuffled = true, originalQueueIds = listOf(3, 2, 1))
        val p = persistence()
        p.saveNow()
        runCurrent()
        // a fresh store on the same files, as after a process restart
        val restarted = PlaybackPersistence(PlaybackStateStore(ds, blob), backgroundScope, { null }, { 0L }, { true })
        val restored = restarted.loadForRestore()
        assertEquals(current, restored)
        assertEquals(listOf(1L, 2L, 3L), restored?.queueIds, "queue order is kept")
    }

    @Test fun restoreIsSkippedWhenTheSettingIsOffButTheSavedStateStays() = runTest {
        val p = persistence()
        p.saveNow()
        runCurrent()
        restoreOn = false
        assertNull(p.loadForRestore())
        restoreOn = true
        assertNotNull(p.loadForRestore())
    }

    @Test fun nothingSavedMeansNothingToRestore() = runTest {
        assertNull(persistence().loadForRestore())
    }

    @Test fun aCorruptQueueFileStillRestoresTheSongButWithAnEmptyQueue() = runTest {
        val p = persistence()
        p.saveNow()
        runCurrent()
        blob.text = "{ this is not json"
        val restored = PlaybackPersistence(PlaybackStateStore(ds, blob), backgroundScope, { null }, { 0L }, { true }).loadForRestore()
        assertNotNull(restored)
        assertEquals(2L, restored.songId)
        assertEquals(emptyList(), restored.queueIds)
    }

    @Test fun aCorruptFileWithoutAUsableSongIsNotRestored() = runTest {
        current = saved(songId = -4) // a virtual cue track as the current item
        val p = persistence()
        p.saveNow()
        runCurrent()
        blob.text = "garbage"
        val restored = PlaybackPersistence(PlaybackStateStore(ds, blob), backgroundScope, { null }, { 0L }, { true }).loadForRestore()
        assertNull(restored)
    }

    @Test fun aVirtualCueSongWithAQueueIsRestored() = runTest {
        current = saved(songId = -4, queue = listOf(-4, -3, 9))
        val p = persistence()
        p.saveNow()
        runCurrent()
        assertEquals(listOf(-4L, -3L, 9L), p.loadForRestore()?.queueIds)
    }

    @Test fun aTenThousandSongQueueRoundTripsInOrder() = runTest {
        val big = (1L..10_000L).toList()
        current = saved(songId = 5_000, queue = big, pos = 99)
        val p = persistence()
        p.saveNow()
        runCurrent()
        val restored = PlaybackPersistence(PlaybackStateStore(ds, blob), backgroundScope, { null }, { 0L }, { true }).loadForRestore()
        assertEquals(big, restored?.queueIds)
        assertEquals(big, restored?.originalQueueIds)
        assertEquals(99L, restored?.positionMs)
    }

    @Test fun mirroringKeepsTheGuestsOwnQueueAndIgnoresEveryHook() = runTest {
        val p = persistence()
        p.beginMirror() // saves the own queue one last time
        runCurrent()
        assertEquals(saved(), store.load())

        current = saved(songId = 9, queue = listOf(9, 8))
        p.onTrackChanged()
        p.onIsPlayingChanged(true)
        p.saveNow()
        p.clear()
        advanceTimeBy(PlaybackPersistence.PERIODIC_MS * 2)
        runCurrent()
        assertEquals(saved(), store.load())
        assertEquals(0, periodicTicks)

        p.endMirror()
        current = saved(songId = 3)
        p.saveNow()
        runCurrent()
        assertEquals(3L, store.load()?.songId)
    }

    @Test fun beginMirrorTwiceSavesOnlyTheFirstTime() = runTest {
        val p = persistence()
        p.beginMirror()
        runCurrent()
        val writes = blob.writes
        current = saved(songId = 9)
        p.beginMirror()
        runCurrent()
        assertEquals(writes, blob.writes)
        assertEquals(2L, store.load()?.songId)
    }

    @Test fun inMemoryDefaultStoreAlsoWorks() = runTest {
        val s = PlaybackStateStore(MemoryDataStore(), InMemoryQueueBlobStore())
        s.save(saved())
        assertEquals(saved(), s.load())
    }

    @Test fun saveNowAndClearOutliveCancelledServiceScope() = runTest {
        val serviceScope = CoroutineScope(Job() + StandardTestDispatcher(testScheduler))
        val p = PlaybackPersistence(
            store, serviceScope, { current }, { position }, { restoreOn }, { periodicTicks++ },
            writeScope = backgroundScope,
        )
        p.saveNow()
        serviceScope.cancel()
        runCurrent()
        assertEquals(saved(), store.load())

        val serviceScope2 = CoroutineScope(Job() + StandardTestDispatcher(testScheduler))
        val p2 = PlaybackPersistence(
            store, serviceScope2, { current }, { position }, { restoreOn }, { periodicTicks++ },
            writeScope = backgroundScope,
        )
        p2.clear()
        serviceScope2.cancel()
        runCurrent()
        assertNull(store.load())
    }
}
