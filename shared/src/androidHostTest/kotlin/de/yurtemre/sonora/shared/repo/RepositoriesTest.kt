package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.FileStore
import de.yurtemre.sonora.shared.repo.impl.FavoritesRepositoryImpl
import de.yurtemre.sonora.shared.library.RuleField
import de.yurtemre.sonora.shared.playlist.PlaylistCopy
import de.yurtemre.sonora.shared.library.RuleOp
import de.yurtemre.sonora.shared.library.SmartPlaylist
import de.yurtemre.sonora.shared.library.SmartRule
import de.yurtemre.sonora.shared.repo.impl.PlaylistRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.RatingsRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.SmartPlaylistRepositoryImpl
import de.yurtemre.sonora.shared.repo.impl.StatsRepositoryImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertIs
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import de.yurtemre.sonora.shared.backup.FLUTTER_1_28_1_BACKUP
import de.yurtemre.sonora.shared.repo.api.BackupExportResult
import de.yurtemre.sonora.shared.repo.api.BackupRestoreResult
import de.yurtemre.sonora.shared.repo.impl.BackupRepositoryImpl
import de.yurtemre.sonora.shared.settings.SettingsRepository
import okio.Path.Companion.toOkioPath

class RepositoriesTest {
    private val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(HostContext)
        .setJournalMode(androidx.room.RoomDatabase.JournalMode.TRUNCATE)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()
    private var now = 1_000L
    private val clock = Clock { now }
    private val files = object : FileStore {
        val store = mutableMapOf<String, Any>()
        override fun filesPath(relative: String) = "/files/$relative"
        override fun cachePath(relative: String) = "/cache/$relative"
        override suspend fun exists(path: String) = path in store
        override suspend fun readText(path: String) = store.getValue(path) as String
        override suspend fun writeText(path: String, text: String) { store[path] = text }
        override suspend fun writeBytes(path: String, bytes: ByteArray) { store[path] = bytes }
        override suspend fun delete(path: String) = store.remove(path) != null
        override suspend fun readUriBytes(uri: String) = store.getValue(uri).let { it as? ByteArray ?: (it as String).encodeToByteArray() }
        override suspend fun writeUriText(uri: String, text: String) { store[uri] = text }
    }
    private val playlists = PlaylistRepositoryImpl(db, files, clock)
    private val favorites = FavoritesRepositoryImpl(db, clock)
    private val stats = StatsRepositoryImpl(db)

    @AfterTest fun close() = db.close()

    private fun song(id: Long, path: String) = SongEntity(id, "t$id", "a", "al", 60_000, path)

    /** B-12: "Select all" in a large library, then "Remove from favourites". */
    @Test fun aHugeSelectionLeavesTheFavourites() = runBlocking {
        val all = (1L..40_000L).associateWith { "/m/$it.mp3" }
        favorites.setSongsFavorite(all, true)
        assertEquals(40_000, favorites.favoriteSongs.first().size)
        favorites.setSongsFavorite(all - 5L, false)
        assertEquals(setOf(5L), favorites.favoriteSongs.first().keys)
    }

    /** L-8: with full storage the playlist keeps the cover it had. */
    @Test fun aCoverThatCannotBeSavedLeavesTheOldOne() = runBlocking {
        db.songDao().upsertAll(listOf(song(1, "/m/a.mp3")))
        val p = playlists.create("Mix", listOf(1))
        playlists.setCover(p.id, byteArrayOf(1))
        val old = assertNotNull(assertNotNull(db.playlistDao().getPlaylist(p.id)).coverPath)
        val full = object : FileStore by files {
            override suspend fun writeBytes(path: String, bytes: ByteArray) = throw okio.IOException("no space left")
        }
        now++
        runCatching { PlaylistRepositoryImpl(db, full, clock).setCover(p.id, byteArrayOf(2)) }
        assertEquals(old, assertNotNull(db.playlistDao().getPlaylist(p.id)).coverPath)
        assertEquals(true, files.exists(old))
        playlists.setCover(p.id, byteArrayOf(3))
        assertEquals(false, files.exists(old))
    }

    /** LIB-19: the import says how many of the file's songs are in the library. */
    @Test fun importingAnM3uCountsWhatWasFound() = runBlocking {
        db.songDao().upsertAll(listOf(song(1, "/m/a.mp3"), song(2, "/m/b.mp3")))
        files.store["uri"] = "#EXTM3U\n#EXTINF:1,x\n/m/a.mp3\n\n/m/gone.mp3\n/m/b.mp3\n"
        val some = assertNotNull(playlists.importM3u("uri", "Road trip.m3u8", ""))
        assertEquals(2 to 3, some.found to some.total)
        assertEquals("Road trip" to listOf(1L, 2L), assertNotNull(some.playlist).let { it.name to it.songIds })

        files.store["uri"] = "/m/gone.mp3\n/m/away.mp3\n"
        val none = assertNotNull(playlists.importM3u("uri", "Gone.m3u", ""))
        assertEquals(0 to 2, none.found to none.total)
        assertNull(none.playlist, "no empty playlist")
        assertEquals(1, playlists.playlists.first().size)

        assertNull(playlists.importM3u("uri", "notes.txt", ""))
    }

    @Test fun completeListenRecordsTimeOfDaySlot() = runBlocking {
        db.songDao().upsertAll(listOf(song(1, "/m/1.mp3")))
        stats.recordCompleteListen(1, 10, 1, "2026-11-01", null, hour = 8)
        stats.recordCompleteListen(1, 20, 1, "2026-11-01", null, hour = 8)
        stats.recordCompleteListen(1, 30, 1, "2026-11-01", null, hour = 23)
        stats.recordCompleteListen(1, 40, 1, "2026-11-01", null) // hour unknown: no slot
        val s = stats.snapshot.first().songs.getValue(1)
        assertEquals(4, s.plays)
        assertEquals(de.yurtemre.sonora.shared.repo.api.SlotPlays(morning = 2, night = 1), s.slotPlays)
    }

    @Test fun diaryQueriesRangeEarliestPageAndForget() = runBlocking {
        val r = de.yurtemre.sonora.shared.stats.PlayEndReason.Completed
        listOf(100L, 200L, 300L, 400L).forEach { stats.recordPlayEvent(1, it, it + 10, 10, 10, r) }
        assertEquals(listOf(400L, 300L, 200L, 100L), stats.observePlayEventStarts().first())
        assertEquals(listOf(400L, 300L), stats.observePlayEventStarts(limit = 2).first())
        assertEquals(listOf(200L, 300L), stats.playEventsBetween(200, 400).map { it.startedAtMs }, "to is exclusive")
        assertEquals(100L, stats.earliestPlayEventMs())
        val first = stats.playEventsAfter(0, 3)
        assertEquals(3, first.size)
        assertEquals(listOf(400L), stats.playEventsAfter(first.last().id, 3).map { it.startedAtMs })
        assertEquals(2, stats.deletePlayEventsBetween(200, 400))
        assertEquals(listOf(100L, 400L), stats.playEventsBetween(0, 1_000).map { it.startedAtMs })
        stats.reset()
        assertEquals(null, stats.earliestPlayEventMs())
    }

    @Test fun playEventsInsertPruneAndRelink() = runBlocking {
        val reasons = de.yurtemre.sonora.shared.stats.PlayEndReason.entries
        stats.recordPlayEvent(1, 100, 200, 100, 100, reasons[0])
        stats.recordPlayEvent(1, 5_000, 5_100, 50, 60, reasons[1])
        stats.recordPlayEvent(2, 9_000, 9_100, 10, 10, reasons[2])
        assertEquals(listOf(0, 1, 2), db.playEventDao().getAll().map { it.reason })
        assertEquals(2, stats.prunePlayEvents(cutoffMs = 6_000))
        assertEquals(1, db.playEventDao().count())
        assertEquals(0, stats.prunePlayEvents(cutoffMs = 6_000), "nothing left below the cutoff")
        stats.pauseRecording()
        stats.recordPlayEvent(3, 1, 2, 1, 1, reasons[0])
        stats.resumeRecording()
        assertEquals(1, db.playEventDao().count(), "paused recording writes nothing")
        stats.relinkSongIds(mapOf(2L to 9L))
        assertEquals(9L, db.playEventDao().getAll().single().songId)
        stats.reset()
        assertEquals(0, db.playEventDao().count())
    }

    /** STAT-08: a play is written while it goes on and completed at its end, whatever id the song has by then. */
    @Test fun aPlayIsOneRowFromItsFirstNoteToItsEnd() = runBlocking {
        val reasons = de.yurtemre.sonora.shared.stats.PlayEndReason.entries
        stats.recordPlayEvent(1, 100, 200, 90, 95, reasons[2])
        stats.recordPlayEvent(5, 50, 60, 10, 10, reasons[1])
        stats.relinkSongIds(mapOf(1L to 9L))
        stats.recordPlayEvent(9, 100, 300, 180, 200, reasons[0])
        val rows = db.playEventDao().getAll()
        assertEquals(2, rows.size)
        assertEquals(listOf(9L, 100L, 300L, 180L, 200L, 0L), rows.first().run { listOf(songId, startedAtMs, endedAtMs, playedMs, endPositionMs, reason.toLong()) })
    }

    /** LIB-19: an older `.m3u` is not UTF-8. */
    @Test fun importingAnM3uInAnOlderEncodingFindsItsSongs() = runBlocking {
        db.songDao().upsertAll(listOf(song(1, "/m/Şarkı.mp3"), song(2, "/m/夜に駆ける.mp3")))
        files.store["tr"] = "/m/Şarkı.mp3\n".toByteArray(charset("windows-1254"))
        assertEquals(1, assertNotNull(playlists.importM3u("tr", "tr.m3u", "")).found)
        files.store["ja"] = "/m/夜に駆ける.mp3\n".toByteArray(charset("Shift_JIS"))
        assertEquals(1, assertNotNull(playlists.importM3u("ja", "ja.m3u", "")).found)
    }

    @Test fun relinkSumsSlotPlays() = runBlocking {
        db.songDao().upsertAll(listOf(song(1, "/m/1.mp3"), song(2, "/m/2.mp3")))
        stats.recordCompleteListen(1, 10, 1, "2026-11-01", null, hour = 8)
        stats.recordCompleteListen(2, 20, 1, "2026-11-01", null, hour = 8)
        stats.recordCompleteListen(2, 30, 1, "2026-11-01", null, hour = 19)
        stats.relinkSongIds(mapOf(2L to 1L))
        val s = stats.snapshot.first().songs.getValue(1)
        assertEquals(3, s.plays)
        assertEquals(de.yurtemre.sonora.shared.repo.api.SlotPlays(morning = 2, evening = 1), s.slotPlays)
    }

    @Test fun playlistAddDedupesRemoveAllAndReorder() = runBlocking {
        val p = playlists.create("P", listOf(1, 2))
        playlists.addSongs(p.id, listOf(2, 3, 3))
        assertEquals(listOf(1L, 2, 3), playlists.playlist(p.id).first()!!.songIds)
        playlists.createFromQueue("Q", listOf(5, 5)).let { assertEquals(listOf(5L, 5), playlists.playlist(it.id).first()!!.songIds) }
        playlists.reorder(p.id, listOf(3, 1, 2))
        assertEquals(listOf(3L, 1, 2), idsOf(p.id))
        val twice = playlists.createFromQueue("Twice", listOf(3, 1, 2, 1))
        playlists.removeSongs(twice.id, listOf(1))
        assertEquals(listOf(3L, 2), idsOf(twice.id))
    }

    private suspend fun idsOf(id: String) = playlists.playlist(id).first()!!.songIds

    @Test fun reorderKeepsSongsTheCallerCannotSee() = runBlocking {
        val p = playlists.create("P", listOf(1, 9, 2, 3))
        playlists.reorder(p.id, listOf(3, 1, 2)) // 9 is hidden from the screen that reorders
        assertEquals(listOf(3L, 9, 1, 2), idsOf(p.id))
    }

    @Test fun removeEntriesDropsOnlyThatCopyAndRestorePutsItBack() = runBlocking {
        val p = playlists.createFromQueue("Q", listOf(5, 9, 7, 5))
        val removed = playlists.removeEntries(p.id, listOf(PlaylistCopy(5, 2)))
        assertEquals(listOf(5L, 9, 7), idsOf(p.id))
        playlists.addSongs(p.id, listOf(8)) // added while Undo is still on screen
        playlists.restoreEntries(p.id, removed)
        assertEquals(listOf(5L, 9, 7, 5, 8), idsOf(p.id))
    }

    @Test fun restoreEntriesIgnoresADeletedPlaylist() = runBlocking {
        val p = playlists.create("P", listOf(1, 2))
        val removed = playlists.removeEntries(p.id, listOf(PlaylistCopy(1, 1)))
        playlists.delete(p.id)
        playlists.restoreEntries(p.id, removed)
        assertNull(playlists.playlist(p.id).first())
    }

    /** A song on an unmounted card is not in the library; its stored path is what brings it back under a new id. */
    @Test fun editsKeepThePathOfASongThatIsAwaySoItCanReturn() = runBlocking {
        db.songDao().upsertAll(listOf(song(1, "/m/1.mp3"), song(2, "/sd/2.mp3"), song(3, "/m/3.mp3"), song(4, "/m/4.mp3")))
        val p = playlists.create("P", listOf(1, 2, 3))
        db.songDao().replaceAll(listOf(song(1, "/m/1.mp3"), song(3, "/m/3.mp3"), song(4, "/m/4.mp3")))
        playlists.reorder(p.id, listOf(3, 1))
        playlists.addSongs(p.id, listOf(4))
        val removed = playlists.removeEntries(p.id, listOf(PlaylistCopy(1, 1)))
        playlists.restoreEntries(p.id, removed)
        playlists.removeSongs(p.id, listOf(3))
        db.songDao().replaceAll(listOf(song(1, "/m/1.mp3"), song(20, "/sd/2.mp3"), song(4, "/m/4.mp3")))
        db.relinkDao().relinkAll()
        assertEquals(listOf(20L, 1, 4), idsOf(p.id))
    }



    @Test fun ratingsSetClearAndRelinkByPath() = runBlocking {
        val ratings = RatingsRepositoryImpl(db)
        db.songDao().upsertAll(listOf(song(1, "/m/a.mp3"), song(2, "/m/b.mp3")))
        ratings.setRating(1, "/m/a.mp3", 4)
        ratings.setRating(2, "/m/b.mp3", 9) // clamped to 5
        assertEquals(mapOf(1L to 4, 2L to 5), ratings.ratings.first())
        ratings.setRating(1, "/m/a.mp3", 0)
        assertEquals(mapOf(2L to 5), ratings.ratings.first())
        // The library re-indexed: b.mp3 now has id 20.
        db.songDao().replaceAll(listOf(song(1, "/m/a.mp3"), song(20, "/m/b.mp3")))
        db.relinkDao().relinkAll()
        assertEquals(mapOf(20L to 5), ratings.ratings.first())
        ratings.clearAll()
        assertEquals(emptyMap(), ratings.ratings.first())
    }

    @Test fun smartPlaylistsCreateUpdateDelete() = runBlocking {
        val repo = SmartPlaylistRepositoryImpl(db, clock)
        val rules = listOf(SmartRule(RuleField.Genre, RuleOp.Is, "rock"))
        val a = repo.save(SmartPlaylist("", " Rocky ", true, rules))
        now += 1
        val b = repo.save(SmartPlaylist("", "Other", false, rules))
        assertEquals(listOf("Rocky", "Other"), repo.playlists.first().map { it.name })
        assertEquals(rules, repo.playlists.first().first().rules)
        repo.save(a.copy(name = "Renamed", matchAll = false))
        val first = repo.playlists.first().first()
        assertEquals(a.id, first.id)
        assertEquals("Renamed", first.name)
        assertEquals(false, first.matchAll)
        assertEquals(a.createdAtMs, first.createdAtMs)
        repo.delete(b.id)
        assertEquals(listOf(a.id), repo.playlists.first().map { it.id })
        repo.clearAll()
        assertEquals(emptyList(), repo.playlists.first())
    }

    @Test fun favoritesRelinkByPath() = runBlocking {
        favorites.toggleSong(1, "/m/a.mp3")
        favorites.setSongsFavorite(mapOf(2L to "/m/b.mp3"), true)
        favorites.relinkByPath(mapOf("/m/a.mp3" to 10L, "/m/b.mp3" to 2L))
        assertEquals(setOf(10L, 2L), favorites.favoriteSongs.first().keys)
        favorites.toggleAlbum("x|||y"); favorites.toggleAlbum("x|||y"); favorites.toggleArtist("z")
        assertEquals(emptyMap(), favorites.favoriteAlbums.first())
        assertEquals(setOf("z"), favorites.favoriteArtists.first().keys)
    }


    private fun newDb() = Room.inMemoryDatabaseBuilder<SonoraDatabase>(HostContext)
        .setJournalMode(androidx.room.RoomDatabase.JournalMode.TRUNCATE)
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()

    private fun newSettings() = SettingsRepository(PreferenceDataStoreFactory.createWithPath {
        java.io.File.createTempFile("prefs", ".preferences_pb").also { it.delete() }.toOkioPath()
    })


    @Test fun backupRestoresFlutterFixture() = runBlocking {
        db.songDao().upsertAll(listOf(
            SongEntity(1, "One More Time", "Daft Punk", "Discovery", 320_000, "/sdcard/Music/Daft Punk/Discovery/01 One More Time.mp3"),
            SongEntity(2, "First Love", "宇多田ヒカル", "First Love", 259_733, "/storage/emulated/0/Music/宇多田ヒカル/First Love/03 First Love.flac"),
        ))
        files.store["content://flutter"] = FLUTTER_1_28_1_BACKUP
        val settings = newSettings()
        val r = BackupRepositoryImpl(db, settings, stats, files, clock, "1.0+1").restore("content://flutter")
        assertIs<BackupRestoreResult.Success>(r)
        assertEquals(2, r.playlists)
        assertEquals(true, r.localeChanged)
        val all = playlists.playlists.first()
        assertEquals(listOf("Late Night" to listOf(1L, 2L), "Empty" to emptyList()), all.map { it.name to it.songIds })
        assertEquals(setOf(2L), favorites.favoriteSongs.first().keys)
        assertEquals(31, stats.snapshot.first().songs.getValue(1).plays)
        assertEquals("ja", settings.settings.first().appLocale.storageName)
    }
}

/** Room's Android builder needs a Context; host android.jar stubs throw, so answer the few calls it makes. */
private object HostContext : android.content.ContextWrapper(null) {
    override fun getApplicationContext(): android.content.Context = this
    override fun getSystemService(name: String): Any? = null
}
