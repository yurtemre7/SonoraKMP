package de.yurtemre.sonora.shared.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import de.yurtemre.sonora.shared.platform.FileQueueBlobStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackStateStoreTest {
    private class MemoryDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    /** Counts writes so "only on change" is observable. */
    private class CountingBlob(private val inner: QueueBlobStore) : QueueBlobStore {
        var writes = 0
        override suspend fun read() = inner.read()
        override suspend fun write(text: String) { writes++; inner.write(text) }
        override suspend fun delete() = inner.delete()
    }

    private val dir: File = Files.createTempDirectory("queue-store").toFile()
    private val file = File(dir, "playback/queue.json")

    private fun state(n: Int = 3, song: Long = 2, pos: Long = 42_000) = SavedPlaybackState(
        songId = song,
        queueIds = (1L..n).toList(),
        originalQueueIds = (1L..n).toList().reversed(),
        positionMs = pos,
        isShuffled = true,
    )

    @Test fun saveThenRestoreRoundTripsThroughTheFile() = runBlocking {
        val ds = MemoryDataStore()
        PlaybackStateStore(ds, FileQueueBlobStore(file)).save(state())
        assertTrue(file.exists())
        // a fresh store (new process) reads it back
        assertEquals(state(), PlaybackStateStore(ds, FileQueueBlobStore(file)).load())
        // and the queue is not in the settings DataStore
        assertNull(ds.data.first()[SettingsKeys.LAST_PLAYED_QUEUE_IDS])
        assertNull(ds.data.first()[SettingsKeys.LAST_PLAYED_ORIGINAL_QUEUE_IDS])
    }

    @Test fun thePlaceInTheQueueAndThePlaylistAreKeptUntilTheyChange() = runBlocking {
        val ds = MemoryDataStore()
        val store = PlaybackStateStore(ds, FileQueueBlobStore(file))
        suspend fun reloaded() = PlaybackStateStore(ds, FileQueueBlobStore(file)).load()
        val first = state().copy(currentIndex = 1, playlistContext = "p1")
        store.save(first)
        assertEquals(first, reloaded())
        store.save(first.copy(currentIndex = 2)) // the same song queued twice: only the place changed
        assertEquals(2, reloaded()?.currentIndex)
        store.save(first.copy(playlistContext = null))
        assertNull(reloaded()?.playlistContext)
        store.clear()
        assertNull(ds.data.first()[SettingsKeys.LAST_PLAYED_INDEX])
    }

    @Test fun migratesTheOldPrefsKeysOnceAndClearsThem() = runBlocking {
        val ds = MemoryDataStore()
        ds.edit {
            it[SettingsKeys.LAST_PLAYED_SONG_ID] = 5L
            it[SettingsKeys.LAST_PLAYED_QUEUE_IDS] = "4,5,6"
            it[SettingsKeys.LAST_PLAYED_ORIGINAL_QUEUE_IDS] = "6,5,4"
            it[SettingsKeys.LAST_PLAYED_POSITION_MS] = 1_000L
            it[SettingsKeys.LAST_PLAYED_IS_SHUFFLED] = true
        }
        val loaded = PlaybackStateStore(ds, FileQueueBlobStore(file)).load()
        assertEquals(SavedPlaybackState(5, listOf(4, 5, 6), listOf(6, 5, 4), 1_000, true), loaded)
        assertTrue(file.exists())
        assertNull(ds.data.first()[SettingsKeys.LAST_PLAYED_QUEUE_IDS])
        assertNull(ds.data.first()[SettingsKeys.LAST_PLAYED_ORIGINAL_QUEUE_IDS])
        // second start: still the same state, from the file
        assertEquals(loaded, PlaybackStateStore(ds, FileQueueBlobStore(file)).load())
    }

    @Test fun oldKeysStayWhenTheFileCannotBeWritten() = runBlocking {
        val ds = MemoryDataStore()
        ds.edit {
            it[SettingsKeys.LAST_PLAYED_SONG_ID] = 5L
            it[SettingsKeys.LAST_PLAYED_QUEUE_IDS] = "4,5,6"
        }
        val failing = object : QueueBlobStore {
            override suspend fun read(): String? = null
            override suspend fun write(text: String) = throw java.io.IOException("disk full")
            override suspend fun delete() {}
        }
        PlaybackStateStore(ds, failing).load() // must not throw
        assertEquals("4,5,6", ds.data.first()[SettingsKeys.LAST_PLAYED_QUEUE_IDS])
    }

    @Test fun savingAnUnchangedQueueDoesNotRewriteTheFile() = runBlocking {
        val blob = CountingBlob(FileQueueBlobStore(file))
        val store = PlaybackStateStore(MemoryDataStore(), blob)
        store.save(state())
        store.save(state()) // identical
        store.save(state(pos = 50_000)) // only the position moved
        store.savePosition(60_000)
        assertEquals(1, blob.writes)
        store.save(state(n = 4)) // the queue changed
        assertEquals(2, blob.writes)
        assertEquals(state(n = 4), PlaybackStateStore(MemoryDataStore().also { it.edit { p ->
            p[SettingsKeys.LAST_PLAYED_SONG_ID] = 2L
            p[SettingsKeys.LAST_PLAYED_POSITION_MS] = 42_000L
            p[SettingsKeys.LAST_PLAYED_IS_SHUFFLED] = true
        } }, FileQueueBlobStore(file)).load())
    }

    @Test fun positionOnlySavesLeaveTheQueueFileAlone() = runBlocking {
        val ds = MemoryDataStore()
        val store = PlaybackStateStore(ds, FileQueueBlobStore(file))
        store.save(state())
        val stamp = file.readText()
        store.savePosition(99_000)
        assertEquals(stamp, file.readText())
        assertEquals(99_000L, PlaybackStateStore(ds, FileQueueBlobStore(file)).load()?.positionMs)
    }

    @Test fun aLargeQueueRoundTrips() = runBlocking {
        val ds = MemoryDataStore()
        val big = SavedPlaybackState(
            songId = 7_777,
            queueIds = (1L..10_000L).toList(),
            originalQueueIds = (10_000L downTo 1L).toList(),
            positionMs = 1,
            isShuffled = false,
        )
        PlaybackStateStore(ds, FileQueueBlobStore(file)).save(big)
        assertEquals(big, PlaybackStateStore(ds, FileQueueBlobStore(file)).load())
    }

    @Test fun aCorruptFileYieldsAnEmptyQueueWithoutCrashing() = runBlocking {
        val ds = MemoryDataStore()
        val store = PlaybackStateStore(ds, FileQueueBlobStore(file))
        store.save(state())
        file.writeBytes(ByteArray(64) { 0xFF.toByte() })
        val loaded = PlaybackStateStore(ds, FileQueueBlobStore(file)).load()
        assertNotNull(loaded)
        assertEquals(2L, loaded.songId)
        assertTrue(loaded.queueIds.isEmpty())
        assertTrue(loaded.originalQueueIds.isEmpty())
        // and saving afterwards repairs it
        val repaired = PlaybackStateStore(ds, FileQueueBlobStore(file))
        repaired.save(state(n = 2))
        assertEquals(listOf(1L, 2L), PlaybackStateStore(ds, FileQueueBlobStore(file)).load()?.queueIds)
    }

    @Test fun aMissingFileYieldsAnEmptyQueue() = runBlocking {
        val ds = MemoryDataStore()
        PlaybackStateStore(ds, FileQueueBlobStore(file)).save(state())
        file.delete()
        val loaded = PlaybackStateStore(ds, FileQueueBlobStore(file)).load()
        assertEquals(emptyList(), loaded?.queueIds)
    }

    @Test fun clearRemovesTheFileAndTheState() = runBlocking {
        val ds = MemoryDataStore()
        val store = PlaybackStateStore(ds, FileQueueBlobStore(file))
        store.save(state())
        store.clear()
        assertTrue(!file.exists())
        assertNull(store.load())
    }

    @Test fun theSavedQueueStaysOnItsSongsWhenIdsShift() = runBlocking {
        val ds = MemoryDataStore()
        PlaybackStateStore(ds, FileQueueBlobStore(file)).save(state(n = 3, song = 2))
        PlaybackStateStore(ds, FileQueueBlobStore(file)).remapSongIds(mapOf(1L to 2L, 2L to 3L, 3L to 9L))
        val loaded = PlaybackStateStore(ds, FileQueueBlobStore(file)).load()
        assertEquals(state().copy(songId = 3, queueIds = listOf(2, 3, 9), originalQueueIds = listOf(9, 3, 2)), loaded)
    }
}
