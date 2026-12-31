package de.yurtemre.sonora.shared.db

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.model.SongEffects
import de.yurtemre.sonora.shared.repo.LibraryHostContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Relink by file path when both the old and the new song id already have a row (for example the user favorited or
 * rated the song under its new id before the relink ran). Nothing the user set may be lost.
 */
class RelinkCollisionTest {
    private fun newDb() = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()

    private fun song(id: Long, path: String) = SongEntity(id, "t$id", "a", "al", 60_000, path)

    private fun withDb(block: suspend (SonoraDatabase) -> Unit) = runBlocking {
        val db = newDb()
        try {
            // The library was re-indexed: /m/a.mp3 is song 9 now (it was 5).
            db.songDao().upsertAll(listOf(song(9, "/m/a.mp3")))
            block(db)
        } finally { db.close() }
    }

    @Test fun favoriteOnBothIdsKeepsTheSongFavorite() = withDb { db ->
        db.favoritesDao().upsertSongs(
            listOf(FavoriteSongEntity(5, "/m/a.mp3", 100), FavoriteSongEntity(9, "/m/a.mp3", 200)),
        )
        db.relinkDao().relinkAll()
        assertEquals(listOf(9L), db.favoritesDao().getSongs().map { it.songId })
    }

    @Test fun favoriteOnlyOnTheOldIdMoves() = withDb { db ->
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(5, "/m/a.mp3", 100)))
        db.relinkDao().relinkAll()
        assertEquals(listOf(9L to 100L), db.favoritesDao().getSongs().map { it.songId to it.favoritedAtMs })
    }

    @Test fun ratingOnBothIdsKeepsTheNewRatingAndDropsTheStaleOne() = withDb { db ->
        db.ratingDao().upsert(SongRatingEntity(5, "/m/a.mp3", 2))
        db.ratingDao().upsert(SongRatingEntity(9, "/m/a.mp3", 5))
        db.relinkDao().relinkAll()
        assertEquals(listOf(SongRatingEntity(9, "/m/a.mp3", 5)), db.ratingDao().getAll())
    }

    @Test fun ratingOnlyOnTheOldIdMoves() = withDb { db ->
        db.ratingDao().upsert(SongRatingEntity(5, "/m/a.mp3", 4))
        db.relinkDao().relinkAll()
        assertEquals(listOf(SongRatingEntity(9, "/m/a.mp3", 4)), db.ratingDao().getAll())
    }

    @Test fun savedEffectsOnBothIdsKeepTheNewOnes() = withDb { db ->
        db.songEffectsDao().upsert(SongEffects(speed = 0.5).toEntity(5, "/m/a.mp3"))
        db.songEffectsDao().upsert(SongEffects(speed = 1.5).toEntity(9, "/m/a.mp3"))
        db.relinkDao().relinkAll()
        assertEquals(listOf(SongEffects(speed = 1.5).toEntity(9, "/m/a.mp3")), db.songEffectsDao().getAll())
    }

    @Test fun savedEffectsOnlyOnTheOldIdMove() = withDb { db ->
        db.songEffectsDao().upsert(SongEffects(speed = 0.5).toEntity(5, "/m/a.mp3"))
        db.relinkDao().relinkAll()
        assertEquals(listOf(SongEffects(speed = 0.5).toEntity(9, "/m/a.mp3")), db.songEffectsDao().getAll())
    }

    @Test fun statsOnBothIdsAreSummed() = withDb { db ->
        db.statsDao().upsertSongStats(
            listOf(
                SongStatsEntity(5, "/m/a.mp3", plays = 10, skips = 2, restarts = 1, lastPlayedAtMs = 900, playsMorning = 4, playsNight = 1),
                SongStatsEntity(9, "/m/a.mp3", plays = 3, skips = 1, restarts = 0, lastPlayedAtMs = 500, playsMorning = 1, playsEvening = 2),
            ),
        )
        db.relinkDao().relinkAll()
        assertEquals(
            listOf(
                SongStatsEntity(
                    9, "/m/a.mp3", plays = 13, skips = 3, restarts = 1, lastPlayedAtMs = 900,
                    playsMorning = 5, playsAfternoon = 0, playsEvening = 2, playsNight = 1,
                ),
            ),
            db.statsDao().getAllSongStats(),
        )
    }

    @Test fun statsOnlyOnTheOldIdMove() = withDb { db ->
        db.statsDao().upsertSongStats(listOf(SongStatsEntity(5, "/m/a.mp3", plays = 7)))
        db.relinkDao().relinkAll()
        assertEquals(listOf(9L to 7), db.statsDao().getAllSongStats().map { it.songId to it.plays })
    }

    @Test fun cueOnBothIdsKeepsTheNewCue() = withDb { db ->
        db.cueDao().upsert(SongCueEntity(5, "/m/a.mp3", 1_000, null, "user"))
        db.cueDao().upsert(SongCueEntity(9, "/m/a.mp3", 2_000, 50_000, "user"))
        db.relinkDao().relinkAll()
        assertEquals(listOf(SongCueEntity(9, "/m/a.mp3", 2_000, 50_000, "user")), db.cueDao().getByIds(listOf(5, 9)))
    }

    @Test fun statsMergePreservesNullLastPlayedAtMs() = withDb { db ->
        db.statsDao().upsertSongStats(
            listOf(
                SongStatsEntity(5, "/m/a.mp3", plays = 2, lastPlayedAtMs = null),
                SongStatsEntity(9, "/m/a.mp3", plays = 3, lastPlayedAtMs = null),
            ),
        )
        db.relinkDao().relinkAll()
        val merged = db.statsDao().getAllSongStats().single()
        assertEquals(9L, merged.songId)
        assertEquals(5, merged.plays)
        assertEquals(null, merged.lastPlayedAtMs)
    }

    @Test fun relinkAllRemapsPlayEventsAndFirstPlayedSongId() = withDb { db ->
        db.statsDao().upsertSongStats(listOf(SongStatsEntity(5, "/m/a.mp3", plays = 1)))
        db.statsDao().upsertSummary(StatsSummaryEntity(firstPlayedSongId = 5))
        db.playEventDao().insert(PlayEventEntity(songId = 5, startedAtMs = 100, endedAtMs = 200, playedMs = 100, endPositionMs = 100, reason = 0))
        db.relinkDao().relinkAll()
        assertEquals(listOf(9L), db.playEventDao().getAll().map { it.songId })
        assertEquals(9L, db.statsDao().getSummary()?.firstPlayedSongId)
    }
}

/** A regenerated thumbnail gets a new path, so the album patch really writes and observers see it. */
class ArtworkPatchTest {
    @Test fun changedPathIsWrittenAndEmittedSamePathIsNot() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        try {
            val dao = db.songDao()
            dao.upsertAll(listOf(
                SongEntity(1, "t1", "a", "al", 60_000, "/m/1.mp3", artworkPath = "/c/art_album_5.old.jpg", albumId = 5),
                SongEntity(2, "t2", "a", "al", 60_000, "/m/2.mp3", artworkPath = "/c/art_album_5.old.jpg", albumId = 5),
            ))
            dao.updateArtworkForAlbum(5, "/c/art_album_5.new.jpg")
            assertEquals(listOf("/c/art_album_5.new.jpg"), dao.observeAll().first().map { it.artworkPath }.distinct())
            dao.updateArtworkForAlbum(5, "/c/art_album_5.new.jpg")
            assertEquals(2, dao.getAll().count { it.artworkPath == "/c/art_album_5.new.jpg" })
        } finally { db.close() }
    }
}
