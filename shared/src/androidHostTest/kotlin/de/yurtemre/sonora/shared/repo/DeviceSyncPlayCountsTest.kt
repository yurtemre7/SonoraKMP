package de.yurtemre.sonora.shared.repo

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.db.LinerNoteEntity
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.devicesync.SongCounters
import de.yurtemre.sonora.shared.devicesync.SyncStats
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.FileStore
import de.yurtemre.sonora.shared.repo.impl.DeviceSyncDataRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.PlayLedgerStore
import de.yurtemre.sonora.shared.repo.impl.StatsRepositoryImpl
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okio.Path.Companion.toOkioPath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** DSYNC-18: every play counts once, whichever way and however often phones sync. */
class DeviceSyncPlayCountsTest {
    private class MemFiles : FileStore {
        val store = mutableMapOf<String, String>()
        override fun filesPath(relative: String) = "/files/$relative"
        override fun cachePath(relative: String) = "/cache/$relative"
        override suspend fun exists(path: String) = path in store
        override suspend fun readText(path: String) = store.getValue(path)
        override suspend fun writeText(path: String, text: String) { store[path] = text }
        override suspend fun writeBytes(path: String, bytes: ByteArray) = error("unused")
        override suspend fun delete(path: String) = store.remove(path) != null
        override suspend fun readUriBytes(uri: String) = error("unused")
        override suspend fun writeUriText(uri: String, text: String) = error("unused")
    }

    private inner class Phone(val dir: String, private val firstId: Long) {
        val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
            .setJournalMode(androidx.room.RoomDatabase.JournalMode.TRUNCATE)
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        val files = MemFiles()
        private val ledger = PlayLedgerStore(files)
        val stats = StatsRepositoryImpl(db) { ledger.statsReset() }
        private val settings = SettingsRepository(PreferenceDataStoreFactory.createWithPath {
            java.io.File.createTempFile("prefs", ".preferences_pb").also { it.delete() }.toOkioPath()
        })
        val repo = DeviceSyncDataRepositoryImpl(db, settings, stats, files, ledger, Clock { NOW }, "1.0+1")

        fun id(title: String) = firstId + TITLES.indexOf(title)
        fun path(title: String) = "$dir/Artist/$title.mp3"

        suspend fun has(vararg titles: String) =
            db.songDao().upsertAll(titles.map { SongEntity(id(it), it, "Artist", "Album", 200_000, path(it)) })

        suspend fun listen(title: String, times: Int) = repeat(times) {
            stats.recordCompleteListen(id(title), NOW + it, 2, "2026-11-01", "pl")
        }

        suspend fun plays(title: String) = stats.snapshot.first().songs[id(title)]?.plays ?: 0
        suspend fun listens() = stats.snapshot.first().completeListens

        /** Every count that can multiply, as one line. */
        suspend fun counts() = stats.snapshot.first().let {
            "plays=${it.songs.values.sumOf { s -> s.plays }} listens=${it.completeListens} weekday=${it.weekdayCounts.values.sum()} " +
                "playlist=${it.playlistPlays.values.sum()} skips=${it.songs.values.sumOf { s -> s.skips }} shuffles=${it.shuffleSessions}"
        }

        suspend fun moveSongFile(title: String, newPath: String) = db.songDao().upsertAll(
            listOf(SongEntity(id(title), title, "Artist", "Album", 200_000, newPath)),
        )

        /** What a version before DSYNC-18 left behind after importing [plays] of [title] from [from]. */
        suspend fun importedByOldVersion(from: Phone, title: String, plays: Int) {
            files.store["/files/device_sync/peers/${from.repo.deviceId()}.json"] = Json.encodeToString(
                SyncStats.serializer(),
                SyncStats(
                    songs = mapOf(from.path(title) to SongCounters(plays)), weekday = mapOf(2 to plays),
                    playlistPlays = mapOf("pl" to plays), completeListens = plays,
                ),
            )
        }
    }

    private val phones = mutableListOf<Phone>()
    private fun phone(dir: String) = Phone(dir, 100L * (phones.size + 1)).also { phones += it }
    private val a = phone("/storage/emulated/0/Music")
    private val b = phone("/storage/1234-5678/Songs")
    private val c = phone("/sdcard/c")

    @AfterTest fun close() = phones.forEach { it.db.close() }

    private suspend fun sync(from: Phone, to: Phone, oldSender: Boolean = false) {
        val bundle = from.repo.bundleFor(from.repo.exportBundle(), to.repo.deviceId())
        to.repo.applyBundle(if (oldSender) bundle.copy(origins = null) else bundle, from.repo.deviceId())
    }

    private fun full(n: Int, skips: Int = 0, shuffles: Int = 0) =
        "plays=$n listens=$n weekday=$n playlist=$n skips=$skips shuffles=$shuffles"

    @Test fun syncingBothWaysAgainAndAgainAddsNothing() = runBlocking {
        a.has("One"); b.has("One")
        a.listen("One", 10); a.stats.recordSkip(a.id("One")); a.stats.recordShuffleSession()
        repeat(3) {
            sync(a, b); sync(b, a)
            assertEquals(full(10, skips = 1, shuffles = 1), a.counts())
            assertEquals(full(10, skips = 1, shuffles = 1), b.counts())
        }
    }

    @Test fun newPlaysOnBothPhonesArriveExactlyOnce() = runBlocking {
        a.has("One", "Two"); b.has("One", "Two")
        a.listen("One", 10); b.listen("One", 4); b.listen("Two", 1)
        sync(a, b); sync(b, a)
        a.listen("One", 3); b.listen("One", 2)
        sync(b, a); sync(a, b); sync(b, a)
        for (p in listOf(a, b)) {
            assertEquals(19, p.plays("One")); assertEquals(1, p.plays("Two")); assertEquals(20, p.listens())
        }
    }

    @Test fun threePhonesInARingCountEveryPlayOnce() = runBlocking {
        for (p in listOf(a, b, c)) p.has("One")
        a.listen("One", 10); b.listen("One", 5); c.listen("One", 1)
        repeat(3) { sync(a, b); sync(b, c); sync(c, a) }
        sync(a, c); sync(c, b)
        for (p in listOf(a, b, c)) assertEquals(full(16), p.counts())
    }

    @Test fun movingMusicOnTheSendingPhoneDoesNotCountItsPlaysAgain() = runBlocking {
        a.has("One"); b.has("One")
        a.listen("One", 5)
        sync(a, b)
        a.moveSongFile("One", "/storage/ABCD-EF01/Elsewhere/renamed.mp3")
        sync(a, b)
        assertEquals(full(5), b.counts())
        a.listen("One", 1); sync(a, b)
        assertEquals(full(6), b.counts())
    }

    @Test fun movingMusicOnTheReceivingPhoneDoesNotCountPlaysAgain() = runBlocking {
        a.has("One"); b.has("One")
        a.listen("One", 5)
        sync(a, b)
        b.moveSongFile("One", "/storage/ABCD-EF01/Elsewhere/renamed.mp3")
        sync(a, b); sync(b, a); sync(a, b)
        assertEquals(full(5), a.counts()); assertEquals(full(5), b.counts())
    }

    @Test fun replacingTheFileOnTheReceiverKeepsItsPlaysCounted() = runBlocking {
        a.has("One"); b.has("One")
        a.listen("One", 5)
        sync(a, b)
        // The deletion was declined: both files stay, the plays belong to the new one.
        val new = 999L
        b.db.songDao().upsertAll(listOf(SongEntity(new, "One", "Artist", "Album", 200_000, a.path("One").replace(".mp3", ".flac"))))
        a.moveSongFile("One", a.path("One").replace(".mp3", ".flac"))
        b.repo.relinkReplaced(mapOf(b.id("One") to new))
        sync(a, b)
        assertEquals(full(5), b.counts())
    }

    @Test fun songThatArrivesLaterStillGetsItsPlaysOnce() = runBlocking {
        a.has("One", "Two"); b.has("One")
        a.listen("One", 2); a.listen("Two", 3)
        sync(a, b)
        assertEquals(5, b.listens())
        b.has("Two")
        repeat(2) { sync(a, b); sync(b, a) }
        assertEquals(3, b.plays("Two")); assertEquals(full(5), b.counts()); assertEquals(full(5), a.counts())
    }

    @Test fun resetOnTheSenderSubtractsNothingAndCountsNewPlays() = runBlocking {
        a.has("One"); b.has("One")
        a.listen("One", 5); sync(a, b)
        a.stats.reset()
        sync(a, b)
        assertEquals(full(5), b.counts())
        a.listen("One", 2); sync(a, b); sync(a, b)
        assertEquals(full(7), b.counts())
        // As many plays as before the reset are new plays too.
        a.listen("One", 5); sync(a, b)
        assertEquals(full(12), b.counts())
    }

    @Test fun resetPhoneDoesNotGetOldPlaysBack() = runBlocking {
        a.has("One"); b.has("One")
        a.listen("One", 5); b.listen("One", 1)
        sync(a, b); sync(b, a)
        b.stats.reset()
        sync(a, b)
        assertEquals(full(0), b.counts())
        b.listen("One", 2); sync(b, a)
        assertEquals(full(8), a.counts())
    }

    // ---- mixed and updated versions ----

    @Test fun olderSenderStillAddsOnlyWhatIsNew() = runBlocking {
        a.has("One"); b.has("One")
        a.listen("One", 5)
        repeat(2) { sync(a, b, oldSender = true) }
        assertEquals(full(5), b.counts())
        a.listen("One", 1); sync(a, b, oldSender = true)
        assertEquals(full(6), b.counts())
        // The other phone is updated in between: nothing counts again.
        sync(a, b)
        assertEquals(full(6), b.counts())
    }

    @Test fun olderSenderThatResetItsStatisticsCountsFromZero() = runBlocking {
        a.has("One"); b.has("One")
        a.listen("One", 5); sync(a, b, oldSender = true)
        a.stats.reset(); a.listen("One", 2)
        repeat(2) { sync(a, b, oldSender = true) }
        assertEquals(full(7), b.counts())
    }

    @Test fun olderReceiverNeverGetsItsOwnPlaysBack() = runBlocking {
        a.has("One"); b.has("One")
        b.listen("One", 4); a.listen("One", 3)
        sync(b, a, oldSender = true)
        // An older receiver only reads `stats`: they must not hold the 4 plays that came from it.
        val stats = a.repo.bundleFor(a.repo.exportBundle(), b.repo.deviceId()).stats
        assertEquals(3, stats.songs.getValue(a.path("One")).plays)
        assertEquals(3, stats.completeListens); assertEquals(mapOf(2 to 3), stats.weekday); assertEquals(mapOf("pl" to 3), stats.playlistPlays)
    }

    @Test fun whatAnOlderVersionImportedIsNotCountedAgainAfterTheUpdate() = runBlocking {
        a.has("One"); b.has("One")
        b.listen("One", 7)
        b.importedByOldVersion(a, "One", 5)
        a.moveSongFile("One", "/storage/ABCD-EF01/Artist/One.mp3") // moved between the last old sync and the first new one
        a.listen("One", 6)
        repeat(2) { sync(a, b) }
        assertEquals(full(8), b.counts())
    }

    @Test fun phonesThatAlreadySyncedBothWaysStopGrowingAfterTheUpdate() = runBlocking {
        a.has("One"); b.has("One")
        // 10 real plays on A, after the old A -> B, B -> A, A -> B, B -> A.
        a.listen("One", 30); a.importedByOldVersion(b, "One", 20)
        b.listen("One", 20); b.importedByOldVersion(a, "One", 20)
        repeat(3) { sync(a, b); sync(b, a) }
        assertEquals(full(30), a.counts()); assertEquals(full(20), b.counts())
        a.listen("One", 1); sync(a, b); sync(b, a)
        assertEquals(full(31), a.counts()); assertEquals(full(21), b.counts())
    }

    @Test fun firstSyncBackAfterTheUpdateBringsTheOtherPhonesOwnPlays() = runBlocking {
        a.has("One"); b.has("One")
        // A had 10 plays and took B's 50 with the old version; B never received from A.
        b.listen("One", 50)
        a.listen("One", 60); a.importedByOldVersion(b, "One", 50)
        repeat(2) { sync(a, b); sync(b, a) }
        assertEquals(full(60), a.counts()); assertEquals(full(60), b.counts())
    }

    // ---- hostile and broken input ----

    @Test fun aSenderCannotSpeakForThisPhoneOrPickFiles() = runBlocking {
        a.has("One"); b.has("One")
        a.listen("One", 5)
        val bundle = a.repo.exportBundle()
        assertEquals(bundle, a.repo.bundleFor(bundle, "../../evil"))
        val own = b.repo.deviceId()
        val forged = bundle.copy(origins = bundle.origins!!.copy(
            self = "../evil",
            relayed = mapOf(own to SyncStats(completeListens = 99), "../x" to SyncStats(completeListens = 99)),
        ))
        b.repo.applyBundle(forged, a.repo.deviceId())
        assertEquals(full(5), b.counts())
        assertTrue(b.files.store.keys.none { ".." in it })
    }

    @Test fun deletedNoteStaysDeletedAfterTheSenderMovedItsMusic() = runBlocking {
        a.has("One"); b.has("One")
        a.db.linerNoteDao().insert(LinerNoteEntity(songId = a.id("One"), filePath = a.path("One"), positionMs = 1, text = "note", createdAt = NOW))
        sync(a, b)
        assertEquals(1, b.db.linerNoteDao().getAll().size)
        b.db.linerNoteDao().getAll().forEach { b.db.linerNoteDao().delete(it.id) }
        a.moveSongFile("One", "/storage/ABCD-EF01/Elsewhere/renamed.mp3")
        sync(a, b)
        assertEquals(0, b.db.linerNoteDao().getAll().size)
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
        val TITLES = listOf("One", "Two", "Three")
    }
}
