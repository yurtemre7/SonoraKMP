package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.db.toEntity
import de.yurtemre.sonora.shared.model.SongEffects
import de.yurtemre.sonora.shared.db.DropMarksEntity
import de.yurtemre.sonora.shared.db.FavoriteSongEntity
import de.yurtemre.sonora.shared.db.LinerNoteEntity
import de.yurtemre.sonora.shared.db.PlayEventEntity
import de.yurtemre.sonora.shared.db.PlaylistEntity
import de.yurtemre.sonora.shared.db.PlaylistEntryEntity
import de.yurtemre.sonora.shared.db.PodcastChoiceEntity
import de.yurtemre.sonora.shared.db.SongCueEntity
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SongRatingEntity
import de.yurtemre.sonora.shared.db.SongStatsEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.db.StatsSummaryEntity
import de.yurtemre.sonora.shared.devicesync.LedgerOrigin
import de.yurtemre.sonora.shared.devicesync.PlayLedger
import de.yurtemre.sonora.shared.devicesync.SongCounters
import de.yurtemre.sonora.shared.devicesync.SyncStats
import de.yurtemre.sonora.shared.repo.api.FileStore
import de.yurtemre.sonora.shared.repo.impl.KeptCopyData
import de.yurtemre.sonora.shared.repo.impl.PlayLedgerStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** Removing a duplicate: the copy that stays takes over what the user attached to the deleted one, and undo gives it back. */
class KeptCopyDataTest {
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

    private val mp3 = "/m/Song.mp3"
    private val flac = "/m/Song.flac"
    private val ledger = PlayLedgerStore(MemFiles())

    private fun withDb(block: suspend (SonoraDatabase, KeptCopyData) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        try {
            db.songDao().upsertAll(listOf(song(1, mp3), song(2, flac), song(3, "/m/Other.mp3")))
            block(db, KeptCopyData(db, ledger))
        } finally { db.close() }
    }

    private fun song(id: Long, path: String) = SongEntity(id, "Song", "a", "al", 60_000, path)

    private suspend fun attach(db: SonoraDatabase, id: Long, path: String, plays: Int, lastPlayed: Long) {
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(id, path, 77)))
        db.ratingDao().upsert(SongRatingEntity(id, path, 4))
        db.songEffectsDao().upsert(SongEffects(speed = 0.85).toEntity(id, path))
        db.cueDao().upsert(SongCueEntity(id, path, 1_000, null, "user"))
        db.podcastChoiceDao().upsert(PodcastChoiceEntity(path, true))
        db.dropMarksDao().upsert(DropMarksEntity(path, "d5000"))
        db.linerNoteDao().insert(LinerNoteEntity(songId = id, filePath = path, positionMs = 5, text = "note$id", createdAt = 1))
        db.playEventDao().insert(PlayEventEntity(songId = id, startedAtMs = lastPlayed, endedAtMs = lastPlayed + 1, playedMs = 1, endPositionMs = 1, reason = 0))
        db.statsDao().upsertSongStats(listOf(SongStatsEntity(id, path, plays = plays, skips = 1, lastPlayedAtMs = lastPlayed, playsNight = plays)))
    }

    private suspend fun playlist(db: SonoraDatabase, id: String, vararg songs: Pair<Long, String>) {
        db.playlistDao().insertPlaylist(PlaylistEntity(id, id, createdAtMs = 1, position = 0))
        db.playlistDao().insertEntries(songs.mapIndexed { i, (s, path) -> PlaylistEntryEntity(id, i, s, path) })
    }

    /** All user data, to compare before and after. */
    private suspend fun everything(db: SonoraDatabase): List<Any?> = listOf(
        db.favoritesDao().getSongs().sortedBy { it.songId }, db.ratingDao().getAll().sortedBy { it.songId },
        db.songEffectsDao().getAll().sortedBy { it.songId }, db.cueDao().getAll().sortedBy { it.songId }, db.podcastChoiceDao().getAll().sortedBy { it.filePath }, db.dropMarksDao().getAll().sortedBy { it.filePath }, db.linerNoteDao().getAll(), db.playEventDao().getAll(),
        db.statsDao().getAllSongStats().sortedBy { it.songId }, db.statsDao().getSummary(),
        db.playlistDao().getPlaylists().map { db.playlistDao().getEntries(it.id) }, ledger.read(),
    )

    /** The mp3 is gone from the library, as after its file was deleted. */
    private suspend fun moveAfterDelete(db: SonoraDatabase, data: KeptCopyData): KeptCopyData.Moved {
        val moved = data.moveToKept(mapOf(mp3 to flac))
        db.songDao().deleteByIds(listOf(1))
        return moved
    }

    @Test fun theKeptCopyTakesOverEverything() = withDb { db, data ->
        attach(db, 1, mp3, plays = 10, lastPlayed = 500)
        db.statsDao().upsertSummary(StatsSummaryEntity(firstPlayedSongId = 1, firstPlayedDate = 1))
        playlist(db, "p", 3L to "/m/Other.mp3", 1L to mp3)
        moveAfterDelete(db, data)
        assertEquals(FavoriteSongEntity(2, flac, 77), db.favoritesDao().getSong(2))
        assertEquals(SongRatingEntity(2, flac, 4), db.ratingDao().getAll().single { it.songId == 2L })
        assertEquals(SongEffects(speed = 0.85).toEntity(2, flac), db.songEffectsDao().get(2))
        assertEquals(SongCueEntity(2, flac, 1_000, null, "user"), db.cueDao().get(2))
        assertEquals(PodcastChoiceEntity(flac, true), db.podcastChoiceDao().get(flac))
        assertEquals(DropMarksEntity(flac, "d5000"), db.dropMarksDao().get(flac))
        assertEquals(listOf(2L to flac), db.linerNoteDao().getAll().map { it.songId to it.filePath })
        assertEquals(listOf(2L), db.playEventDao().getAll().map { it.songId })
        assertEquals(listOf(SongStatsEntity(2, flac, plays = 10, skips = 1, lastPlayedAtMs = 500, playsNight = 10)), db.statsDao().getAllSongStats())
        assertEquals(2L, db.statsDao().getSummary()!!.firstPlayedSongId)
        assertEquals(listOf(3L to "/m/Other.mp3", 2L to flac), db.playlistDao().getEntries("p").map { it.songId to it.filePath })
    }

    @Test fun whatTheKeptCopyHasStaysAndPlaysAddUp() = withDb { db, data ->
        attach(db, 1, mp3, plays = 10, lastPlayed = 500)
        db.ratingDao().upsert(SongRatingEntity(2, flac, 1))
        db.songEffectsDao().upsert(SongEffects(speed = 1.2).toEntity(2, flac))
        db.cueDao().upsert(SongCueEntity(2, flac, 9_000, null, "user"))
        db.statsDao().upsertSongStats(listOf(SongStatsEntity(2, flac, plays = 3, lastPlayedAtMs = 900)))
        moveAfterDelete(db, data)
        assertEquals(1, db.ratingDao().getAll().single { it.songId == 2L }.rating)
        assertEquals(1.2, db.songEffectsDao().get(2)!!.speed)
        assertEquals(9_000, db.cueDao().get(2)!!.startMs)
        val stats = db.statsDao().getSongStats(2)!!
        assertEquals(13 to 900L, stats.plays to stats.lastPlayedAtMs)
    }

    @Test fun aPlaylistWithBothCopiesDoesNotGetTheSongTwice() = withDb { db, data ->
        playlist(db, "both", 1L to mp3, 2L to flac)
        moveAfterDelete(db, data)
        assertEquals(1, db.playlistDao().getEntries("both").count { it.songId == 2L })
    }

    @Test fun twoDeletedCopiesGoToTheSameKeptOne() = withDb { db, data ->
        attach(db, 1, mp3, plays = 10, lastPlayed = 500)
        attach(db, 3, "/m/Other.mp3", plays = 5, lastPlayed = 600)
        playlist(db, "both", 1L to mp3, 3L to "/m/Other.mp3")
        val before = everything(db)
        val moved = data.moveToKept(mapOf(mp3 to flac, "/m/Other.mp3" to flac))
        assertEquals(15 to 600L, db.statsDao().getSongStats(2)!!.let { it.plays to it.lastPlayedAtMs })
        assertEquals(1, db.playlistDao().getEntries("both").count { it.songId == 2L })
        data.moveBack(moved, mapOf(mp3 to mp3, "/m/Other.mp3" to "/m/Other.mp3"))
        assertEquals(before, everything(db))
    }

    @Test fun undoGivesEverythingBack() = withDb { db, data ->
        attach(db, 1, mp3, plays = 10, lastPlayed = 500)
        db.statsDao().upsertSongStats(listOf(SongStatsEntity(2, flac, plays = 3, lastPlayedAtMs = 400)))
        db.statsDao().upsertSummary(StatsSummaryEntity(firstPlayedSongId = 1, firstPlayedDate = 1))
        playlist(db, "p", 3L to "/m/Other.mp3", 1L to mp3)
        playlist(db, "both", 1L to mp3, 2L to flac)
        ledger.update { PlayLedger(origins = mapOf("x" to LedgerOrigin(included = SyncStats(songs = mapOf(mp3 to SongCounters(4), flac to SongCounters(1)))))) }
        val before = everything(db)
        val moved = data.moveToKept(mapOf(mp3 to flac))
        assertEquals(mapOf(flac to SongCounters(5)), ledger.read().origins.getValue("x").included.songs)
        data.moveBack(moved, mapOf(mp3 to mp3))
        assertEquals(before, everything(db))
    }

    @Test fun aPlayBetweenDeleteAndUndoStaysWithTheKeptCopy() = withDb { db, data ->
        attach(db, 1, mp3, plays = 10, lastPlayed = 500)
        val moved = moveAfterDelete(db, data)
        db.statsDao().recordPlay(2, flac, 9_000, 1, null)
        db.songDao().upsertAll(listOf(song(8, mp3))) // Android gives the returned file a new id
        data.moveBack(moved, mapOf(mp3 to mp3))
        db.relinkDao().relinkAll()
        assertEquals(mapOf(2L to 1, 8L to 10), db.statsDao().getAllSongStats().associate { it.songId to it.plays })
        assertEquals(9_000, db.statsDao().getSongStats(2)!!.lastPlayedAtMs)
        assertEquals(listOf(8L), db.playEventDao().getAll().map { it.songId })
    }
}
