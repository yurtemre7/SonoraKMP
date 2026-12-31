package de.yurtemre.sonora.shared.db

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.model.SongEffects
import de.yurtemre.sonora.shared.repo.LibraryHostContext
import de.yurtemre.sonora.shared.repo.impl.PathRemapRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Android rebuilt its media index, so ids that belonged to one song now belong to another (D-49). Everything the user
 * attached to a file stays with that file, in whatever order and overlap the ids changed.
 */
class RenumberTest {
    private fun song(id: Long, path: String) = SongEntity(id, "t$id", "a", "al", 60_000, path)

    private fun withDb(block: suspend (SonoraDatabase) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        try { block(db) } finally { db.close() }
    }

    private fun event(songId: Long, at: Long) =
        PlayEventEntity(songId = songId, startedAtMs = at, endedAtMs = at + 1, playedMs = 1, endPositionMs = 1, reason = 0)

    /** Song at [path] is known as [id]; [n] marks everything stored for it. */
    private suspend fun attach(db: SonoraDatabase, id: Long, path: String, n: Int) {
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(id, path, n.toLong())))
        db.statsDao().upsertSongStats(listOf(SongStatsEntity(id, path, plays = n)))
        db.ratingDao().upsert(SongRatingEntity(id, path, n))
        db.songEffectsDao().upsert(SongEffects(speed = 1.0 + n).toEntity(id, path))
        db.cueDao().upsert(SongCueEntity(id, path, n.toLong(), null, "user"))
        db.linerNoteDao().insert(LinerNoteEntity(songId = id, filePath = path, positionMs = 5, text = "n$n", createdAt = 1))
        db.playEventDao().insert(event(id, n.toLong()))
        if (db.playlistDao().getPlaylist("p") == null) {
            db.playlistDao().insertPlaylist(PlaylistEntity("p", "P", createdAtMs = 1, position = 0))
        }
        db.playlistDao().insertEntries(listOf(PlaylistEntryEntity("p", n, id, path)))
    }

    /** Everything stored under [id], as the marks given to [attach]. */
    private suspend fun marks(db: SonoraDatabase, id: Long): Map<String, List<Int>> = mapOf(
        "favorite" to db.favoritesDao().getSongs().filter { it.songId == id }.map { it.favoritedAtMs.toInt() },
        "plays" to db.statsDao().getAllSongStats().filter { it.songId == id }.map { it.plays },
        "rating" to db.ratingDao().getAll().filter { it.songId == id }.map { it.rating },
        "effects" to db.songEffectsDao().getAll().filter { it.songId == id }.map { it.speed.toInt() - 1 },
        "cue" to db.cueDao().getAll().filter { it.songId == id }.map { it.startMs.toInt() },
        "note" to db.linerNoteDao().getAll().filter { it.songId == id }.map { it.text.drop(1).toInt() },
        "diary" to db.playEventDao().getAll().filter { it.songId == id }.map { it.startedAtMs.toInt() },
        "playlist" to db.playlistDao().getEntries("p").filter { it.songId == id }.map { it.position },
    )

    private fun all(n: Int) = listOf("favorite", "plays", "rating", "effects", "cue", "note", "diary", "playlist").associateWith { listOf(n) }
    private val nothing = all(0).mapValues { emptyList<Int>() }

    @Test fun aChainOfIdsKeepsEverySongsData() = withDb { db ->
        attach(db, 1, "/A", 1); attach(db, 2, "/B", 2); attach(db, 3, "/C", 3)
        db.songDao().upsertAll(listOf(song(2, "/A"), song(3, "/B"), song(4, "/C")))
        db.relinkDao().relinkAll()
        assertEquals(all(1), marks(db, 2))
        assertEquals(all(2), marks(db, 3))
        assertEquals(all(3), marks(db, 4))
        assertEquals(nothing, marks(db, 1))
    }

    @Test fun twoSongsThatSwapIdsKeepTheirOwnData() = withDb { db ->
        attach(db, 1, "/A", 1); attach(db, 2, "/B", 2)
        db.songDao().upsertAll(listOf(song(2, "/A"), song(1, "/B")))
        db.relinkDao().relinkAll()
        assertEquals(all(1), marks(db, 2))
        assertEquals(all(2), marks(db, 1))
    }

    @Test fun anIdGivenToAnotherSongDoesNotHandOverTheAbsentSongsData() = withDb { db ->
        attach(db, 1, "/card/A", 1) // the SD card is out, and Android gave its id away
        db.songDao().upsertAll(listOf(song(1, "/N")))
        db.relinkDao().relinkAll()
        assertEquals(nothing, marks(db, 1))
        db.songDao().upsertAll(listOf(song(7, "/card/A"))) // the card is back
        db.relinkDao().relinkAll()
        assertEquals(all(1), marks(db, 7))
        assertEquals(nothing, marks(db, 1))
    }

    @Test fun anAbsentSongKeepsItsIdWhileNobodyElseHasIt() = withDb { db ->
        attach(db, 1, "/card/A", 1)
        db.songDao().upsertAll(listOf(song(2, "/N")))
        db.relinkDao().relinkAll()
        assertEquals(all(1), marks(db, 1))
    }

    @Test fun theFirstPlayedSongFollowsOnce() = withDb { db ->
        attach(db, 1, "/A", 1); attach(db, 2, "/B", 2)
        db.statsDao().upsertSummary(StatsSummaryEntity(firstPlayedSongId = 1))
        db.songDao().upsertAll(listOf(song(2, "/A"), song(3, "/B")))
        db.relinkDao().relinkAll()
        assertEquals(2, db.statsDao().getSummary()?.firstPlayedSongId)
    }

    @Test fun aMovedSongThatWasAlreadyScannedAsNewGetsItsDataBack() = withDb { db ->
        // The app died after the file moved; the next scan saw a new song before the move could be recorded.
        attach(db, 1, "/a/x.mp3", 1)
        db.songDao().upsertAll(listOf(song(9, "/b/x.mp3")))
        PathRemapRepository(db).remap(mapOf("/a/x.mp3" to "/b/x.mp3"))
        assertEquals(listOf(9L to "/b/x.mp3"), db.songDao().observeAll().first().map { it.id to it.filePath })
        assertEquals(all(1), marks(db, 9))
    }
}
