package de.yurtemre.sonora.shared.db

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** v2 adds `songs.date_added_ms` (nullable; filled on the next scan). */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE songs ADD COLUMN date_added_ms INTEGER")
    }
}

/** v3 adds `songs.duration_verified` (exact MP3 duration pass). */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE songs ADD COLUMN duration_verified INTEGER NOT NULL DEFAULT 0")
    }
}

/** v4 adds per-slot play counters on `song_stats` (time-of-day mix). */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(connection: SQLiteConnection) {
        for (c in listOf("plays_morning", "plays_afternoon", "plays_evening", "plays_night")) {
            connection.execSQL("ALTER TABLE song_stats ADD COLUMN $c INTEGER NOT NULL DEFAULT 0")
        }
    }
}

/** v5 adds the `play_events` history table (one row per track end). */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `play_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`song_id` INTEGER NOT NULL, `started_at_ms` INTEGER NOT NULL, `ended_at_ms` INTEGER NOT NULL, " +
                "`played_ms` INTEGER NOT NULL, `end_position_ms` INTEGER NOT NULL, `reason` INTEGER NOT NULL)",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_play_events_song_id` ON `play_events` (`song_id`)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_play_events_started_at_ms` ON `play_events` (`started_at_ms`)")
    }
}

/** v6 adds `song_ratings` (star ratings) and `smart_playlists` (rule-based lists). Both new, so no existing row is touched. */
val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_ratings` (`song_id` INTEGER NOT NULL, `file_path` TEXT NOT NULL, " +
                "`rating` INTEGER NOT NULL, PRIMARY KEY(`song_id`))",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_song_ratings_file_path` ON `song_ratings` (`file_path`)")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `smart_playlists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`match_all` INTEGER NOT NULL, `rules_json` TEXT NOT NULL, `created_at_ms` INTEGER NOT NULL, " +
                "`position` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
    }
}

/** v7 adds the computed-loudness columns on `songs` (EBU R128 scan); existing rows start as "never scanned". */
val MIGRATION_6_7: Migration = object : Migration(6, 7) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE songs ADD COLUMN r128_track_lufs REAL")
        connection.execSQL("ALTER TABLE songs ADD COLUMN r128_peak REAL")
        connection.execSQL("ALTER TABLE songs ADD COLUMN r128_blocks INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE songs ADD COLUMN r128_state INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE songs ADD COLUMN r128_file_sig TEXT")
    }
}

/** v8 adds `song_cues` (user-set start/end cue points). New table, so no existing row is touched. */
val MIGRATION_7_8: Migration = object : Migration(7, 8) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_cues` (`song_id` INTEGER NOT NULL, `file_path` TEXT NOT NULL, " +
                "`start_ms` INTEGER NOT NULL, `end_ms` INTEGER, `source` TEXT NOT NULL, PRIMARY KEY(`song_id`))",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_song_cues_file_path` ON `song_cues` (`file_path`)")
    }
}

/** v9 adds `cue_tracks` (virtual tracks of CUE sheets). New table, so no existing row is touched. */
val MIGRATION_8_9: Migration = object : Migration(8, 9) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `cue_tracks` (`virtual_id` INTEGER NOT NULL, `file_path` TEXT NOT NULL, " +
                "`cue_path` TEXT NOT NULL, `track_no` INTEGER NOT NULL, `title` TEXT, `artist` TEXT, `album` TEXT, " +
                "`album_artist` TEXT, `genre` TEXT, `year` INTEGER, `start_ms` INTEGER NOT NULL, `end_ms` INTEGER, " +
                "`source` TEXT NOT NULL, PRIMARY KEY(`virtual_id`))",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_cue_tracks_file_path` ON `cue_tracks` (`file_path`)")
    }
}

/** v10 adds `liner_notes` (private time-anchored notes). New table, so no existing row is touched. */
val MIGRATION_9_10: Migration = object : Migration(9, 10) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `liner_notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`song_id` INTEGER NOT NULL, `file_path` TEXT NOT NULL, `position_ms` INTEGER NOT NULL, " +
                "`text` TEXT NOT NULL, `created_at` INTEGER NOT NULL)",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_liner_notes_song_id` ON `liner_notes` (`song_id`)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_liner_notes_file_path` ON `liner_notes` (`file_path`)")
    }
}

/** v11 adds the tempo / energy analysis columns on `songs` (D-108); existing rows start as "never analysed". */
val MIGRATION_10_11: Migration = object : Migration(10, 11) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE songs ADD COLUMN bpm REAL")
        connection.execSQL("ALTER TABLE songs ADD COLUMN bpm_confidence REAL NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE songs ADD COLUMN energy REAL")
        connection.execSQL("ALTER TABLE songs ADD COLUMN analysis_state INTEGER NOT NULL DEFAULT 0")
    }
}

/** v12 adds `songs.tags_read`; existing rows start as "not read", so their genre, bitrate and sample rate get filled in. */
val MIGRATION_11_12: Migration = object : Migration(11, 12) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE songs ADD COLUMN tags_read INTEGER NOT NULL DEFAULT 0")
    }
}

/** v13 adds an index on `songs.album_id`: a cover is saved for all songs of an album. */
val MIGRATION_12_13: Migration = object : Migration(12, 13) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_album_id` ON `songs` (`album_id`)")
    }
}

/** v14 adds `podcast_choices` (what the user said is a podcast or a song). New table, so no existing row is touched. */
val MIGRATION_13_14: Migration = object : Migration(13, 14) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `podcast_choices` (`file_path` TEXT NOT NULL, `is_podcast` INTEGER NOT NULL, " +
                "PRIMARY KEY(`file_path`))",
        )
    }
}

/** v15 adds `song_effects` (sound effects saved for single songs). New table, so no existing row is touched. */
val MIGRATION_14_15: Migration = object : Migration(14, 15) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_effects` (`song_id` INTEGER NOT NULL, `file_path` TEXT NOT NULL, " +
                "`preset` TEXT, `speed` REAL NOT NULL, `pitch` REAL NOT NULL, `bass_boost` INTEGER NOT NULL, " +
                "`warmth` INTEGER NOT NULL, `lo_fi` INTEGER NOT NULL, `custom_eq` INTEGER NOT NULL, " +
                "`custom_eq_gains` TEXT, PRIMARY KEY(`song_id`))",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_song_effects_file_path` ON `song_effects` (`file_path`)")
    }
}

/** v16 adds `song_shapes` (level over time and moments, filled by the analysis) and `drop_marks` (what the user said about them, D-167). */
val MIGRATION_15_16: Migration = object : Migration(15, 16) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_shapes` (`file_path` TEXT NOT NULL, `file_sig` TEXT, `moments` TEXT NOT NULL, " +
                "`length_ms` INTEGER NOT NULL, `bands` BLOB, PRIMARY KEY(`file_path`))",
        )
        connection.execSQL("CREATE TABLE IF NOT EXISTS `drop_marks` (`file_path` TEXT NOT NULL, `marks` TEXT NOT NULL, PRIMARY KEY(`file_path`))")
    }
}

/** Every schema step since v1; playlists, favourites and stats are never dropped (D-68). */
val SONORA_MIGRATIONS: Array<Migration> =
    arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)
