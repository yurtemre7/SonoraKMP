package de.yurtemre.sonora.shared.db

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Builds a v1 database from the exported schema (Room's MigrationTestHelper is instrumentation-only on
 * Android), fills user data, then opens it with Room at the current version: Room runs the migrations
 * and validates the result against the v10 schema.
 */
class MigrationTest {
    @Test
    fun v1UserDataSurvivesMigrationToLatest() = runBlocking {
        val file = File.createTempFile("sonora-migration", ".db").also { it.delete() }
        try {
            createFromSchema(file, 1)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(*SONORA_MIGRATIONS)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals("Road trip", db.playlistDao().getPlaylists().single().name)
                assertEquals(7L, db.playlistDao().getEntries("p1").single().songId)
                assertEquals(7L, db.favoritesDao().getSongs().single().songId)
                assertEquals(12, db.statsDao().getSongStats(7)!!.plays)
                val stats = db.statsDao().getSongStats(7)!! // v4 slot columns default to 0 for migrated rows
                assertEquals(0, stats.playsMorning + stats.playsAfternoon + stats.playsEvening + stats.playsNight)
                val song = db.songDao().getById(7)!!
                assertEquals("Song", song.title)
                assertEquals(null, song.dateAddedMs)
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** Only the 3 to 4 (then 4 to 5, 5 to 6, 6 to 7 and 7 to 8) steps run: v3 song_stats rows keep their data and gain zeroed slot counters. */
    @Test
    fun v3StatsGainSlotColumnsViaMigration3To4() = runBlocking {
        val file = File.createTempFile("sonora-migration-v3", ".db").also { it.delete() }
        try {
            createFromSchema(file, 3)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                val stats = db.statsDao().getSongStats(7)!!
                assertEquals(12, stats.plays)
                assertEquals(1, stats.skips)
                assertEquals(0, stats.playsMorning + stats.playsAfternoon + stats.playsEvening + stats.playsNight)
                assertEquals("Song", db.songDao().getById(7)!!.title)
                assertEquals(7L, db.favoritesDao().getSongs().single().songId)
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** Only the 4 to 5 (then 5 to 6 and 6 to 7) steps run: user data survives and `play_events` is usable (Room validates the table and indices). */
    @Test
    fun v4GainsPlayEventsViaMigration4To5() = runBlocking {
        val file = File.createTempFile("sonora-migration-v4", ".db").also { it.delete() }
        try {
            createFromSchema(file, 4)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals(12, db.statsDao().getSongStats(7)!!.plays)
                assertEquals("Song", db.songDao().getById(7)!!.title)
                val events = db.playEventDao()
                assertEquals(0, events.count())
                events.insert(PlayEventEntity(songId = 7, startedAtMs = 100, endedAtMs = 200, playedMs = 90, endPositionMs = 95, reason = 1))
                val row = events.getAll().single()
                assertEquals(1L, row.id)
                assertEquals(1, row.reason)
                assertEquals(95L, row.endPositionMs)
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** Only the 5 to 6 (then 6 to 7) steps run: user data survives and the new rating and smart playlist tables are usable. */
    @Test
    fun v5GainsRatingsAndSmartPlaylistsViaMigration5To6() = runBlocking {
        val file = File.createTempFile("sonora-migration-v5", ".db").also { it.delete() }
        try {
            createFromSchema(file, 5)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals("Road trip", db.playlistDao().getPlaylists().single().name)
                assertEquals(7L, db.favoritesDao().getSongs().single().songId)
                assertEquals(12, db.statsDao().getSongStats(7)!!.plays)
                assertEquals("Song", db.songDao().getById(7)!!.title)

                val ratings = db.ratingDao()
                assertEquals(0, ratings.getAll().size)
                ratings.upsert(SongRatingEntity(songId = 7, filePath = "/music/song.mp3", rating = 4))
                assertEquals(4, ratings.getAll().single().rating)

                val smart = db.smartPlaylistDao()
                smart.upsert(SmartPlaylistEntity("s1", "Fresh", matchAll = true, rulesJson = "[]", createdAtMs = 5, position = 0))
                val row = smart.get("s1")!!
                assertEquals("Fresh", row.name)
                assertEquals(true, row.matchAll)
                assertEquals(0, smart.maxPosition())
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** Only the 6 to 7 step runs: user data survives and the loudness columns default to "never scanned". */
    @Test
    fun v6GainsLoudnessColumnsViaMigration6To7() = runBlocking {
        val file = File.createTempFile("sonora-migration-v6", ".db").also { it.delete() }
        try {
            createFromSchema(file, 6)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals("Road trip", db.playlistDao().getPlaylists().single().name)
                assertEquals(12, db.statsDao().getSongStats(7)!!.plays)
                val song = db.songDao().getById(7)!!
                assertEquals("Song", song.title)
                assertEquals(null, song.r128TrackLufs)
                assertEquals(null, song.r128Peak)
                assertEquals(0, song.r128Blocks)
                assertEquals(0, song.r128State)
                assertEquals(null, song.r128FileSig)
                db.songDao().writeR128Result(7, "/music/song.mp3", null, null, -14.5, 0.9, 120, 1, null)
                val done = db.songDao().getById(7)!!
                assertEquals(-14.5, done.r128TrackLufs)
                assertEquals(1, done.r128State)
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** Only the 7 to 8 step runs: user data survives and the new `song_cues` table works (upsert, query, relink). */
    @Test
    fun v7GainsCuePointsViaMigration7To8() = runBlocking {
        val file = File.createTempFile("sonora-migration-v7", ".db").also { it.delete() }
        try {
            createFromSchema(file, 7)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals("Road trip", db.playlistDao().getPlaylists().single().name)
                assertEquals(12, db.statsDao().getSongStats(7)!!.plays)
                assertEquals("Song", db.songDao().getById(7)!!.title)
                val cues = db.cueDao()
                assertEquals(null, cues.get(7))
                cues.upsert(SongCueEntity(7, "/music/song.mp3", 12_000, null, "user"))
                cues.upsert(SongCueEntity(7, "/music/song.mp3", 12_000, 150_000, "user"))
                val row = cues.get(7)!!
                assertEquals(12_000L, row.startMs)
                assertEquals(150_000L, row.endMs)
                assertEquals("user", row.source)
                assertEquals(listOf(7L), cues.getByIds(listOf(7, 8)).map { it.songId })
                // The id of the file changed (rescan): the relink by path moves the cue along.
                val old = db.songDao().getById(7)!!
                db.songDao().deleteByIds(listOf(7))
                db.songDao().upsertAll(listOf(old.copy(id = 70)))
                db.relinkDao().relinkAll()
                assertEquals(70L, cues.getByIds(listOf(70)).single().songId)
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** Only the 8 to 9 step runs: user data survives and the new `cue_tracks` table works (replace, query, no relink by path). */
    @Test
    fun v8GainsCueTracksViaMigration8To9() = runBlocking {
        val file = File.createTempFile("sonora-migration-v8", ".db").also { it.delete() }
        try {
            createFromSchema(file, 8)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals("Road trip", db.playlistDao().getPlaylists().single().name)
                assertEquals(12, db.statsDao().getSongStats(7)!!.plays)
                assertEquals("Song", db.songDao().getById(7)!!.title)
                val dao = db.cueTrackDao()
                assertEquals(emptyList(), dao.getAll())
                val a = CueTrackEntity(-5, "/music/album.flac", "/music/album.cue", 1, "One", "Artist", "Album", null, null, 1969, 0, 180_000, "cue")
                val b = a.copy(virtualId = -6, trackNo = 2, title = "Two", startMs = 180_000, endMs = null)
                dao.replaceAll(listOf(a, b))
                dao.replaceAll(listOf(a, b)) // a second identical sync replaces, never duplicates
                assertEquals(listOf(-5L, -6L), dao.getAll().map { it.virtualId }.sortedDescending())
                assertEquals(null, dao.get(-6)!!.endMs)
                assertEquals("Two", dao.get(-6)!!.title)
                // The virtual id is not an id of the songs table: the relink by path leaves it alone.
                db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(-5, "/music/album.flac", 1)))
                db.songDao().upsertAll(listOf(db.songDao().getById(7)!!.copy(id = 70, filePath = "/music/album.flac")))
                db.relinkDao().relinkAll()
                assertEquals(setOf(7L, -5L), db.favoritesDao().getSongs().map { it.songId }.toSet())
                dao.replaceAll(emptyList())
                assertEquals(emptyList(), dao.getAll())
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** Only the 9 to 10 step runs: user data survives and the new `liner_notes` table works (insert, order, update, relink by path). */
    @Test
    fun v9GainsLinerNotesViaMigration9To10() = runBlocking {
        val file = File.createTempFile("sonora-migration-v9", ".db").also { it.delete() }
        try {
            createFromSchema(file, 9)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals("Road trip", db.playlistDao().getPlaylists().single().name)
                assertEquals(12, db.statsDao().getSongStats(7)!!.plays)
                val dao = db.linerNoteDao()
                val late = dao.insert(LinerNoteEntity(songId = 7, filePath = "/music/song.mp3", positionMs = 90_000, text = "late", createdAt = 1))
                val early = dao.insert(LinerNoteEntity(songId = 7, filePath = "/music/song.mp3", positionMs = 5_000, text = "early", createdAt = 2))
                assertEquals(listOf(early, late), dao.observe(7).first().map { it.id })
                dao.update(early, 6_000, "edited")
                assertEquals("edited", dao.get(early)!!.text)
                // The id of the file changed (rescan): the relink by path moves every note along.
                val old = db.songDao().getById(7)!!
                db.songDao().deleteByIds(listOf(7))
                db.songDao().upsertAll(listOf(old.copy(id = 70)))
                db.relinkDao().relinkAll()
                assertEquals(emptyList(), dao.observe(7).first())
                assertEquals(setOf(early, late), dao.observe(70).first().map { it.id }.toSet())
                dao.delete(late)
                assertEquals(1, dao.count(70))
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** Only the 10 to 11 step runs: user data survives and the tempo / energy columns default to "never analysed". */
    @Test
    fun v10GainsAnalysisColumnsViaMigration10To11() = runBlocking {
        val file = File.createTempFile("sonora-migration-v10", ".db").also { it.delete() }
        try {
            createFromSchema(file, 10)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals("Road trip", db.playlistDao().getPlaylists().single().name)
                assertEquals(12, db.statsDao().getSongStats(7)!!.plays)
                val song = db.songDao().getById(7)!!
                assertEquals("Song", song.title)
                assertEquals(null, song.bpm)
                assertEquals(0.0, song.bpmConfidence)
                assertEquals(null, song.energy)
                assertEquals(0, song.analysisState)
                assertEquals(0, db.songDao().countPendingAnalysis()) // rg_scanned = 0: not pending yet
                db.songDao().updateReplayGain(7, "/music/song.mp3", -6.0, null, null, null, true)
                assertEquals(1, db.songDao().countPendingAnalysis())
                db.songDao().writeAnalysisResult(7, "/music/song.mp3", null, null, 128.5, 0.8, 0.6, 1)
                val done = db.songDao().getById(7)!!
                assertEquals(128.5, done.bpm)
                assertEquals(0.6, done.energy)
                assertEquals(1, done.analysisState)
                assertEquals(1, db.songDao().countPendingAnalysis()) // no shape yet (v16)
                db.songShapeDao().upsert(SongShapeEntity("/music/song.mp3", null, "", 0, null))
                assertEquals(0, db.songDao().countPendingAnalysis())
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** Only the 11 to 12 step runs: user data survives and every song counts as "tags not read yet", so genres get filled in. */
    @Test
    fun v11SongsAreMarkedForReadingTheirTagsViaMigration11To12() = runBlocking {
        val file = File.createTempFile("sonora-migration-v11", ".db").also { it.delete() }
        try {
            createFromSchema(file, 11)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals("Road trip", db.playlistDao().getPlaylists().single().name)
                assertEquals(12, db.statsDao().getSongStats(7)!!.plays)
                assertEquals(listOf(7L), db.songDao().getUnreadTags().map { it.id })
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** B-10: saving a cover looks for the songs of one album; without an index it read the whole library each time. */
    @Test
    fun v12GainsTheAlbumIndexViaMigration12To13() = runBlocking {
        val file = File.createTempFile("sonora-migration-v12", ".db").also { it.delete() }
        try {
            createFromSchema(file, 12)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals("Road trip", db.playlistDao().getPlaylists().single().name)
                assertEquals(listOf(7L), db.songDao().getUnreadTags().map { it.id })
            } finally {
                db.close()
            }
            val conn = BundledSQLiteDriver().open(file.path)
            try {
                val plan = conn.prepare("EXPLAIN QUERY PLAN UPDATE songs SET artwork_path = 'x' WHERE album_id = 1").use { st ->
                    buildString { while (st.step()) append(st.getText(3)) }
                }
                assertEquals(true, "index_songs_album_id" in plan, plan)
            } finally {
                conn.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** LIB-34: only the 13 to 14 step runs: user data survives and nothing has been chosen yet. */
    @Test
    fun v13GainsPodcastChoicesViaMigration13To14() = runBlocking {
        val file = File.createTempFile("sonora-migration-v13", ".db").also { it.delete() }
        try {
            createFromSchema(file, 13)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals("Road trip", db.playlistDao().getPlaylists().single().name)
                assertEquals(12, db.statsDao().getSongStats(7)!!.plays)
                assertEquals(emptyList(), db.podcastChoiceDao().getAll())
                val choice = PodcastChoiceEntity("/music/song.mp3", isPodcast = true)
                db.podcastChoiceDao().upsert(choice)
                assertEquals(listOf(choice), db.podcastChoiceDao().getAll())
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** v14 -> v15: `song_effects` for effects saved for single songs (PLAY-33). */
    @Test fun version14GetsAnEmptySongEffectsTable() = runBlocking {
        val file = File.createTempFile("sonora-migration-v14", ".db").also { it.delete() }
        try {
            createFromSchema(file, 14)
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_14_15, MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals("Road trip", db.playlistDao().getPlaylists().single().name)
                assertEquals(emptyList(), db.songEffectsDao().getAll())
                val row = SongEffectsEntity(7, "/music/song.mp3", "slowed", 0.85, 1.0, false, true, false, false, "1.0 -2.5")
                db.songEffectsDao().upsert(row)
                assertEquals(listOf(row), db.songEffectsDao().getAll())
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** v15 -> v16: `song_shapes`; a song that was already analysed is pending again until it has one (D-167). */
    @Test fun version15GetsSongShapesAndHearsAnalysedSongsAgain() = runBlocking {
        val file = File.createTempFile("sonora-migration-v15", ".db").also { it.delete() }
        try {
            createFromSchema(file, 15)
            BundledSQLiteDriver().open(file.path).apply {
                execSQL("UPDATE songs SET rg_scanned = 1, r128_state = 1, analysis_state = 1, bpm = 128.0")
                close()
            }
            val db = Room.databaseBuilder<SonoraDatabase>(HostContext, file.path)
                .addMigrations(MIGRATION_15_16)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            try {
                assertEquals(128.0, db.songDao().getById(7)!!.bpm)
                assertEquals(1, db.songDao().countPendingAnalysis())
                db.songShapeDao().upsert(SongShapeEntity("/music/song.mp3", null, "v2,d61000", 180_000, byteArrayOf(1, 2, 3)))
                assertEquals(0, db.songDao().countPendingAnalysis())
                db.dropMarksDao().change("/music/song.mp3") { it.withDrop(61_000) }
                assertEquals("d61000", db.dropMarksDao().get("/music/song.mp3")!!.marks)
            } finally {
                db.close()
            }
        } finally {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    /** Creates a database at [version] straight from the committed `<version>.json` schema export and fills it. */
    private fun createFromSchema(file: File, version: Int) {
        val schema = Json.parseToJsonElement(File(SCHEMA_DIR, "$version.json").readText())
            .jsonObject.getValue("database").jsonObject
        val conn = BundledSQLiteDriver().open(file.path)
        try {
            for (entity in schema.getValue("entities").jsonArray) {
                val e = entity.jsonObject
                val table = e.getValue("tableName").jsonPrimitive.content
                conn.execSQL(e.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                e["indices"]?.jsonArray?.forEach {
                    conn.execSQL(it.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { conn.execSQL(it.jsonPrimitive.content) }
            conn.execSQL(
                "INSERT INTO songs (id, title, artist, album, duration_ms, file_path, has_lyrics, rg_scanned) " +
                    "VALUES (7, 'Song', 'Artist', 'Album', 180000, '/music/song.mp3', 0, 0)",
            )
            conn.execSQL("INSERT INTO playlists (id, name, created_at_ms, position) VALUES ('p1', 'Road trip', 1, 0)")
            conn.execSQL("INSERT INTO playlist_entries (playlist_id, position, song_id, file_path) VALUES ('p1', 0, 7, '/music/song.mp3')")
            conn.execSQL("INSERT INTO favorite_songs (song_id, file_path, favorited_at_ms) VALUES (7, '/music/song.mp3', 2)")
            conn.execSQL("INSERT INTO song_stats (song_id, file_path, plays, skips, restarts) VALUES (7, '/music/song.mp3', 12, 1, 0)")
            conn.execSQL("PRAGMA user_version = $version")
        } finally {
            conn.close()
        }
    }

    private companion object {
        val SCHEMA_DIR = File("schemas/de.yurtemre.sonora.shared.db.SonoraDatabase").let {
            if (it.exists()) it else File("shared", it.path)
        }
    }
}

/** Room's Android builder needs a Context; host android.jar stubs throw, so answer the few calls it makes. */
private object HostContext : android.content.ContextWrapper(null) {
    override fun getApplicationContext(): android.content.Context = this
    override fun getSystemService(name: String): Any? = null
    override fun getDatabasePath(name: String): File = File(name)
}
