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

/** v5 adds the `play_events` history table (one row per track end). Not part of backup v1. */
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

/** Every schema step since v1; playlists, favourites and stats are never dropped (D-68). */
val SONORA_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
