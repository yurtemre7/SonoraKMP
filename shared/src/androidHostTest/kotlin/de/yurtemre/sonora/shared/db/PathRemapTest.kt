package de.yurtemre.sonora.shared.db

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.model.SongEffects
import de.yurtemre.sonora.shared.repo.LibraryHostContext
import de.yurtemre.sonora.shared.repo.impl.PathRemapRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A renamed file keeps its favorites, playlist slots, stats, ratings, cues and notes: they follow the new path. */
class PathRemapTest {
    private fun newDb() = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
        .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()

    private fun song(id: Long, path: String, artwork: String? = null) =
        SongEntity(id, "t$id", "a", "al", 60_000, path, artworkPath = artwork)

    private fun withDb(block: suspend (SonoraDatabase) -> Unit) = runBlocking {
        val db = newDb()
        try { block(db) } finally { db.close() }
    }

    private suspend fun seedAll(db: SonoraDatabase, path: String, id: Long = 5) {
        db.songDao().upsertAll(listOf(song(id, path)))
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(id, path, 100)))
        db.playlistDao().insertPlaylist(PlaylistEntity("p", "P", createdAtMs = 1, position = 0))
        db.playlistDao().insertEntries(listOf(PlaylistEntryEntity("p", 0, id, path)))
        db.statsDao().upsertSongStats(listOf(SongStatsEntity(id, path, plays = 7)))
        db.ratingDao().upsert(SongRatingEntity(id, path, 4))
        db.songEffectsDao().upsert(SongEffects(speed = 0.85, warmth = true).toEntity(id, path))
        db.cueDao().upsert(SongCueEntity(id, path, 1_000, null, "user"))
        db.linerNoteDao().insert(LinerNoteEntity(songId = id, filePath = path, positionMs = 5, text = "n", createdAt = 1))
    }

    @Test fun everyStoredPathFollowsTheRename() = withDb { db ->
        seedAll(db, "/m/a.mp3")
        PathRemapRepository(db).remap(mapOf("/m/a.mp3" to "/m/b.mp3"))
        assertEquals("/m/b.mp3", db.songDao().getById(5)?.filePath)
        assertEquals(listOf("/m/b.mp3"), db.favoritesDao().getSongs().map { it.filePath })
        assertEquals(listOf<String?>("/m/b.mp3"), db.playlistDao().getEntries("p").map { it.filePath })
        assertEquals(listOf<String?>("/m/b.mp3"), db.statsDao().getAllSongStats().map { it.filePath })
        assertEquals(listOf("/m/b.mp3"), db.ratingDao().getAll().map { it.filePath })
        assertEquals(listOf(SongEffects(speed = 0.85, warmth = true).toEntity(5, "/m/b.mp3")), db.songEffectsDao().getAll())
        assertEquals("/m/b.mp3", db.cueDao().get(5)?.filePath)
        assertEquals(listOf("/m/b.mp3"), db.linerNoteDao().observe(5).first().map { it.filePath })
        // The user data stays on the same song id.
        assertEquals(listOf(5L), db.favoritesDao().getSongs().map { it.songId })
        assertEquals(7, db.statsDao().getAllSongStats().single().plays)
    }

    @Test fun aRenamedFileStaysAPodcastAndAStaleChoiceMakesWay() = withDb { db ->
        seedAll(db, "/m/a.mp3")
        db.podcastChoiceDao().upsertAll(listOf(PodcastChoiceEntity("/m/a.mp3", true), PodcastChoiceEntity("/m/b.mp3", false)))
        PathRemapRepository(db).remap(mapOf("/m/a.mp3" to "/m/b.mp3"))
        assertEquals(listOf(PodcastChoiceEntity("/m/b.mp3", true)), db.podcastChoiceDao().getAll())
    }

    @Test fun marksOfDropsFollowTheFile() = withDb { db ->
        db.dropMarksDao().upsertAll(listOf(DropMarksEntity("/m/a.mp3", "d5000"), DropMarksEntity("/m/b.mp3", "x1")))
        db.relinkDao().remapPath("/m/a.mp3", "/m/b.mp3")
        assertEquals(listOf(DropMarksEntity("/m/b.mp3", "d5000")), db.dropMarksDao().getAll())
    }

    @Test fun aNewMediaStoreIdAfterTheRescanStillFindsEverything() = withDb { db ->
        seedAll(db, "/m/a.mp3")
        PathRemapRepository(db).remap(mapOf("/m/a.mp3" to "/m/b.mp3"))
        // The rescan: the library row of the moved file now has another id (what the sync does is delete and upsert).
        db.songDao().deleteByIds(listOf(5))
        db.songDao().upsertAll(listOf(song(9, "/m/b.mp3")))
        db.relinkDao().relinkAll()
        assertEquals(listOf(9L), db.favoritesDao().getSongs().map { it.songId })
        assertEquals(listOf(9L), db.ratingDao().getAll().map { it.songId })
        assertEquals(listOf(9L), db.statsDao().getAllSongStats().map { it.songId })
        assertEquals(listOf(SongEffects(speed = 0.85, warmth = true).toEntity(9, "/m/b.mp3")), db.songEffectsDao().getAll())
        assertEquals(9L, db.cueDao().get(9)?.songId)
        assertEquals(listOf(9L), db.playlistDao().getEntries("p").map { it.songId })
    }

    @Test fun aStaleRowAtTheNewPathMakesWayAndNothingIsLost() = withDb { db ->
        // /m/b.mp3 once existed as song 9 (deleted file, row still there) and was favorited and rated.
        db.songDao().upsertAll(listOf(song(9, "/m/b.mp3")))
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(9, "/m/b.mp3", 50)))
        db.ratingDao().upsert(SongRatingEntity(9, "/m/b.mp3", 2))
        seedAll(db, "/m/a.mp3")
        PathRemapRepository(db).remap(mapOf("/m/a.mp3" to "/m/b.mp3"))
        assertEquals(listOf(5L to "/m/b.mp3"), db.songDao().getAll().map { it.id to it.filePath })
        db.relinkDao().relinkAll() // the next sync
        // Both favorites and ratings collapse onto the moved song (5): it stays a favorite and rated.
        assertEquals(listOf(5L), db.favoritesDao().getSongs().map { it.songId })
        assertEquals(listOf(5L), db.ratingDao().getAll().map { it.songId })
        assertTrue(db.statsDao().getAllSongStats().single().plays == 7)
    }

    @Test fun aSidecarCoverAndCueSheetPathFollow() = withDb { db ->
        db.songDao().upsertAll(listOf(song(5, "/m/a.mp3", artwork = "/m/a.jpg")))
        val track = CueTrackEntity(
            CueVirtualSongs.virtualId("/m/a.mp3", 1), "/m/a.mp3", "/m/a.cue", 1, "T", null, null, null, null, null, 0, null, "cue",
        )
        db.cueTrackDao().insertAll(listOf(track))
        PathRemapRepository(db).remap(
            mapOf("/m/a.mp3" to "/m/b.mp3", "/m/a.cue" to "/m/b.cue", "/m/a.jpg" to "/m/b.jpg"),
        )
        assertEquals("/m/b.jpg", db.songDao().getById(5)?.artworkPath)
        val moved = db.cueTrackDao().getAll().single()
        assertEquals("/m/b.mp3", moved.filePath)
        assertEquals("/m/b.cue", moved.cuePath)
        assertEquals(CueVirtualSongs.virtualId("/m/b.mp3", 1), moved.virtualId)
    }

    @Test fun virtualCueTrackUserDataIsRekeyedToTheNewVirtualId() = withDb { db ->
        val oldId = CueVirtualSongs.virtualId("/m/a.flac", 2)
        val newId = CueVirtualSongs.virtualId("/m/b.flac", 2)
        db.songDao().upsertAll(listOf(song(5, "/m/a.flac")))
        db.cueTrackDao().insertAll(
            listOf(CueTrackEntity(oldId, "/m/a.flac", "/m/a.cue", 2, "T", null, null, null, null, null, 0, null, "cue")),
        )
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(oldId, "/m/a.flac", 100)))
        db.ratingDao().upsert(SongRatingEntity(oldId, "/m/a.flac", 5))
        db.songEffectsDao().upsert(SongEffects(speed = 0.85, warmth = true).toEntity(oldId, "/m/a.flac"))
        db.statsDao().upsertSongStats(listOf(SongStatsEntity(oldId, "/m/a.flac", plays = 3)))
        db.playlistDao().insertPlaylist(PlaylistEntity("p", "P", createdAtMs = 1, position = 0))
        db.playlistDao().insertEntries(listOf(PlaylistEntryEntity("p", 0, oldId, "/m/a.flac")))
        PathRemapRepository(db).remap(mapOf("/m/a.flac" to "/m/b.flac"))
        assertEquals(listOf(newId), db.favoritesDao().getSongs().map { it.songId })
        assertEquals(listOf(newId), db.ratingDao().getAll().map { it.songId })
        assertEquals(listOf(newId), db.songEffectsDao().getAll().map { it.songId })
        assertEquals(listOf(newId), db.statsDao().getAllSongStats().map { it.songId })
        assertEquals(listOf(newId), db.playlistDao().getEntries("p").map { it.songId })
    }

    @Test fun otherFilesAreUntouchedAndAnEmptyMapIsANoOp() = withDb { db ->
        seedAll(db, "/m/a.mp3")
        db.songDao().upsertAll(listOf(song(6, "/m/c.mp3")))
        PathRemapRepository(db).remap(emptyMap())
        PathRemapRepository(db).remap(mapOf("/m/zzz.mp3" to "/m/yyy.mp3"))
        assertEquals(setOf("/m/a.mp3", "/m/c.mp3"), db.songDao().getAll().map { it.filePath }.toSet())
        assertEquals(listOf("/m/a.mp3"), db.favoritesDao().getSongs().map { it.filePath })
    }
}
