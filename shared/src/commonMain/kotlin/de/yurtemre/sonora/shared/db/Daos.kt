package de.yurtemre.sonora.shared.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import kotlinx.coroutines.flow.Flow

@Dao
interface SongDao {
    @Query("SELECT * FROM songs")
    fun observeAll(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs")
    suspend fun getAll(): List<SongEntity>

    @Query("SELECT * FROM songs WHERE id = :id")
    suspend fun getById(id: Long): SongEntity?

    @Query("SELECT * FROM songs WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<SongEntity>

    @Query("SELECT COUNT(*) FROM songs")
    suspend fun count(): Int

    @Query("SELECT * FROM songs WHERE file_path = :path")
    suspend fun getByPath(path: String): SongEntity?

    @Upsert
    suspend fun upsertAll(songs: List<SongEntity>)

    @Query("DELETE FROM songs WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE songs SET seed_color = :color WHERE id = :id")
    suspend fun updateSeedColor(id: Long, color: Int?)

    /** Only while the row still has the artwork the colour was computed from and no colour yet. */
    @Query("UPDATE songs SET seed_color = :color WHERE id = :id AND artwork_path = :artworkPath AND seed_color IS NULL")
    suspend fun updateSeedColorFor(id: Long, color: Int, artworkPath: String)

    @Query(
        "UPDATE songs SET rg_track_gain = :trackGain, rg_album_gain = :albumGain, rg_track_peak = :trackPeak, " +
            "rg_album_peak = :albumPeak, rg_scanned = :scanned WHERE id = :id AND file_path = :filePath",
    )
    /** Guarded by path: if a sync gave this id to another file meanwhile, the stale result is dropped. */
    suspend fun updateReplayGain(id: Long, filePath: String, trackGain: Double?, albumGain: Double?, trackPeak: Double?, albumPeak: Double?, scanned: Boolean)

    /**
     * Songs the background scan still has to decode (one pass computes whatever is missing): ReplayGain already looked
     * at the file (rg_scanned) and either the tempo / energy analysis never ran, or the file is untagged and its
     * loudness was never measured. Failed rows (state 2) stay out until the file changes; a changed file is rebuilt by
     * the sync without these values. Short files first: one too long for a single run must not hold up all the others.
     */
    @Query(
        "SELECT * FROM songs WHERE rg_scanned = 1 AND (analysis_state = 0 OR " +
            "(r128_state = 0 AND rg_track_gain IS NULL AND rg_album_gain IS NULL)) ORDER BY duration_ms, id LIMIT :limit",
    )
    suspend fun getPendingScan(limit: Int): List<SongEntity>

    @Query(
        "SELECT COUNT(*) FROM songs WHERE rg_scanned = 1 AND (analysis_state = 0 OR " +
            "(r128_state = 0 AND rg_track_gain IS NULL AND rg_album_gain IS NULL))",
    )
    suspend fun countPendingScan(): Int

    @Query(
        "SELECT COUNT(*) FROM songs WHERE rg_scanned = 1 AND (analysis_state = 0 OR " +
            "(r128_state = 0 AND rg_track_gain IS NULL AND rg_album_gain IS NULL))",
    )
    fun observePendingScanCount(): Flow<Int>

    /** Same guard as [writeR128Result]: only while the row still describes the file the decode began on. */
    @Query(
        "UPDATE songs SET bpm = :bpm, bpm_confidence = :confidence, energy = :energy, analysis_state = :state " +
            "WHERE id = :id AND file_path = :filePath AND file_size IS :fileSize AND last_modified_ms IS :modifiedMs",
    )
    suspend fun writeAnalysisResult(
        id: Long, filePath: String, fileSize: Long?, modifiedMs: Long?,
        bpm: Double?, confidence: Double, energy: Double?, state: Int,
    ): Int

    /** Guarded by path (a sync may have given this id to another file) and by signature (the file changed since the decode began). */
    @Query(
        "UPDATE songs SET r128_track_lufs = :lufs, r128_peak = :peak, r128_blocks = :blocks, r128_state = :state, " +
            "r128_file_sig = :sig WHERE id = :id AND file_path = :filePath AND file_size IS :fileSize AND last_modified_ms IS :modifiedMs",
    )
    suspend fun writeR128Result(
        id: Long, filePath: String, fileSize: Long?, modifiedMs: Long?,
        lufs: Double?, peak: Double?, blocks: Int, state: Int, sig: String?,
    ): Int

    /** Drops a stored result whose signature no longer matches the file (size or mtime changed). */
    @Query(
        "UPDATE songs SET r128_track_lufs = NULL, r128_peak = NULL, r128_blocks = 0, r128_state = 0, r128_file_sig = NULL " +
            "WHERE id = :id AND r128_state != 0 AND r128_file_sig IS NOT :sig",
    )
    suspend fun resetR128IfFileChanged(id: Long, sig: String?): Int

    /** Songs whose genre, bitrate and sample rate were not read from the file yet. */
    @Query("SELECT * FROM songs WHERE tags_read = 0 ORDER BY id")
    suspend fun getUnreadTags(): List<SongEntity>

    /** Only while the row still waits for this very file: a sync or a tag edit made meanwhile wins. */
    @Query(
        "UPDATE songs SET genre = :genre, bitrate = :bitrate, sample_rate = :sampleRate, tags_read = 1 WHERE id = :id AND tags_read = 0 " +
            "AND file_path = :filePath AND file_size IS :fileSize AND last_modified_ms IS :modifiedMs",
    )
    suspend fun writeFileDetails(id: Long, filePath: String, fileSize: Long?, modifiedMs: Long?, genre: String?, bitrate: Int?, sampleRate: Int?)

    @Query("UPDATE songs SET duration_ms = :durationMs, duration_verified = 1 WHERE id = :id")
    suspend fun updateVerifiedDuration(id: Long, durationMs: Long)

    @Query("UPDATE songs SET duration_verified = 1 WHERE id IN (:ids)")
    suspend fun markDurationVerified(ids: List<Long>)

    /** The caller has just written these tags to the file, so a background read that began before must not undo them. */
    @Query(
        "UPDATE songs SET title = :title, artist = :artist, album = :album, album_artist = :albumArtist, genre = :genre, " +
            "year = :year, track_number = :track, disc_number = :disc, tags_read = 1 WHERE id = :id",
    )
    suspend fun updateTags(
        id: Long, title: String, artist: String, album: String, albumArtist: String?, genre: String?,
        year: Int?, track: Int?, disc: Int?,
    )

    @Query("UPDATE songs SET has_lyrics = :has WHERE id IN (:ids)")
    suspend fun updateHasLyrics(ids: List<Long>, has: Boolean)

    /** Rows already holding [path] are skipped, so a repeat write neither touches nor re-emits the table. */
    @Query("UPDATE songs SET artwork_path = :path WHERE album_id = :albumId AND artwork_path IS NOT :path")
    suspend fun updateArtworkForAlbum(albumId: Long, path: String?)

    @Query("DELETE FROM songs")
    suspend fun clearAll()

    /** Replaces the whole cache atomically (LIB-04). */
    @Transaction
    suspend fun replaceAll(songs: List<SongEntity>) {
        clearAll()
        upsertAll(songs)
    }
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY position, created_at_ms")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist_entries ORDER BY playlist_id, position")
    fun observeEntries(): Flow<List<PlaylistEntryEntity>>

    @Query("SELECT * FROM playlists ORDER BY position, created_at_ms")
    suspend fun getPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun getPlaylist(id: String): PlaylistEntity?

    @Query("SELECT * FROM playlist_entries WHERE playlist_id = :playlistId ORDER BY position")
    suspend fun getEntries(playlistId: String): List<PlaylistEntryEntity>

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlists")
    suspend fun maxPosition(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPlaylist(playlist: PlaylistEntity)

    @Upsert
    suspend fun upsertPlaylist(playlist: PlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntries(entries: List<PlaylistEntryEntity>)

    @Query("DELETE FROM playlist_entries WHERE playlist_id = :playlistId")
    suspend fun deleteEntries(playlistId: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: String)

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("UPDATE playlists SET description = :description WHERE id = :id")
    suspend fun updateDescription(id: String, description: String?)

    @Query("UPDATE playlists SET cover_path = :coverPath WHERE id = :id")
    suspend fun updateCover(id: String, coverPath: String?)

    @Query("UPDATE playlist_entries SET song_id = :newId WHERE song_id = :oldId")
    suspend fun relinkSongId(oldId: Long, newId: Long)

    /** Replaces the entries of a playlist; positions follow the list order (0..n-1). */
    @Transaction
    suspend fun setEntries(playlistId: String, entries: List<PlaylistEntryEntity>) {
        deleteEntries(playlistId)
        insertEntries(entries.mapIndexed { i, e -> e.copy(playlistId = playlistId, position = i) })
    }

    @Transaction
    suspend fun upsertWithEntries(playlist: PlaylistEntity, entries: List<PlaylistEntryEntity>) {
        upsertPlaylist(playlist)
        deleteEntries(playlist.id)
        insertEntries(entries)
    }

    @Query("DELETE FROM playlists")
    suspend fun clearPlaylists()

    @Query("DELETE FROM playlist_entries")
    suspend fun clearEntries()

    @Transaction
    suspend fun clearAll() {
        clearEntries()
        clearPlaylists()
    }
}

@Dao
interface FavoritesDao {
    @Query("SELECT * FROM favorite_songs")
    fun observeSongs(): Flow<List<FavoriteSongEntity>>

    @Query("SELECT * FROM favorite_albums")
    fun observeAlbums(): Flow<List<FavoriteAlbumEntity>>

    @Query("SELECT * FROM favorite_artists")
    fun observeArtists(): Flow<List<FavoriteArtistEntity>>

    @Query("SELECT * FROM favorite_songs")
    suspend fun getSongs(): List<FavoriteSongEntity>

    @Query("SELECT * FROM favorite_songs WHERE song_id = :songId")
    suspend fun getSong(songId: Long): FavoriteSongEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM favorite_songs WHERE song_id = :songId)")
    suspend fun isFavorite(songId: Long): Boolean

    @Upsert suspend fun upsertSongs(items: List<FavoriteSongEntity>)
    @Upsert suspend fun upsertAlbum(item: FavoriteAlbumEntity)
    @Upsert suspend fun upsertArtist(item: FavoriteArtistEntity)
    @Upsert suspend fun upsertAlbums(items: List<FavoriteAlbumEntity>)
    @Upsert suspend fun upsertArtists(items: List<FavoriteArtistEntity>)

    @Query("DELETE FROM favorite_songs WHERE song_id IN (:ids)")
    suspend fun deleteSongs(ids: List<Long>)

    @Query("DELETE FROM favorite_albums WHERE `key` = :key")
    suspend fun deleteAlbum(key: String)

    @Query("DELETE FROM favorite_artists WHERE `key` = :key")
    suspend fun deleteArtist(key: String)

    /** Bulk favorite/unfavorite with one timestamp (LIB-20). */
    @Transaction
    suspend fun setSongsFavorite(items: List<Pair<Long, String>>, favorite: Boolean, nowMs: Long) {
        if (favorite) upsertSongs(items.map { FavoriteSongEntity(it.first, it.second, nowMs) })
        else deleteSongs(items.map { it.first })
    }

    @Query("DELETE FROM favorite_songs") suspend fun clearSongs()
    @Query("DELETE FROM favorite_albums") suspend fun clearAlbums()
    @Query("DELETE FROM favorite_artists") suspend fun clearArtists()

    @Transaction
    suspend fun clearAll() {
        clearSongs(); clearAlbums(); clearArtists()
    }
}

@Dao
interface ArtistImageDao {
    @Query("SELECT * FROM artist_images")
    fun observeAll(): Flow<List<ArtistImageEntity>>

    @Query("SELECT * FROM artist_images")
    suspend fun getAll(): List<ArtistImageEntity>

    @Upsert suspend fun upsertAll(items: List<ArtistImageEntity>)

    @Query("DELETE FROM artist_images")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAll(items: List<ArtistImageEntity>) {
        clearAll(); upsertAll(items)
    }
}

@Dao
interface StatsDao {
    @Query("SELECT * FROM song_stats") fun observeSongStats(): Flow<List<SongStatsEntity>>
    @Query("SELECT * FROM playlist_stats") fun observePlaylistStats(): Flow<List<PlaylistStatsEntity>>
    @Query("SELECT * FROM weekday_stats ORDER BY day") fun observeWeekdayStats(): Flow<List<WeekdayStatsEntity>>
    @Query("SELECT * FROM stats_summary WHERE id = 0") fun observeSummary(): Flow<StatsSummaryEntity?>

    @Query("SELECT * FROM song_stats WHERE song_id = :songId") suspend fun getSongStats(songId: Long): SongStatsEntity?
    @Query("SELECT * FROM song_stats") suspend fun getAllSongStats(): List<SongStatsEntity>
    @Query("SELECT * FROM playlist_stats WHERE playlist_id = :id") suspend fun getPlaylistStats(id: String): PlaylistStatsEntity?
    @Query("SELECT * FROM weekday_stats WHERE day = :day") suspend fun getWeekday(day: Int): WeekdayStatsEntity?
    @Query("SELECT * FROM weekday_stats ORDER BY day") suspend fun getAllWeekdayStats(): List<WeekdayStatsEntity>
    @Query("SELECT * FROM playlist_stats") suspend fun getAllPlaylistStats(): List<PlaylistStatsEntity>
    @Query("SELECT * FROM stats_summary WHERE id = 0") suspend fun getSummary(): StatsSummaryEntity?

    @Upsert suspend fun upsertSongStats(items: List<SongStatsEntity>)
    @Upsert suspend fun upsertPlaylistStats(items: List<PlaylistStatsEntity>)
    @Upsert suspend fun upsertWeekdayStats(items: List<WeekdayStatsEntity>)
    @Upsert suspend fun upsertSummary(item: StatsSummaryEntity)

    @Query("DELETE FROM song_stats WHERE song_id IN (:ids)") suspend fun deleteSongStats(ids: List<Long>)

    /** Records one play (song + weekday + optional playlist) atomically. */
    @Transaction
    suspend fun recordPlay(songId: Long, filePath: String?, nowMs: Long, weekday: Int, playlistId: String?) {
        val s = getSongStats(songId) ?: SongStatsEntity(songId, filePath)
        upsertSongStats(listOf(s.copy(plays = s.plays + 1, lastPlayedAtMs = nowMs, filePath = filePath ?: s.filePath)))
        val w = getWeekday(weekday) ?: WeekdayStatsEntity(weekday)
        upsertWeekdayStats(listOf(w.copy(plays = w.plays + 1)))
        if (playlistId != null) {
            val p = getPlaylistStats(playlistId) ?: PlaylistStatsEntity(playlistId)
            upsertPlaylistStats(listOf(p.copy(plays = p.plays + 1)))
        }
        val sum = getSummary() ?: StatsSummaryEntity()
        if (sum.firstPlayedSongId == -1L) upsertSummary(sum.copy(firstPlayedSongId = songId, firstPlayedDate = nowMs))
    }

    @Transaction
    suspend fun recordSkip(songId: Long, filePath: String?) {
        val s = getSongStats(songId) ?: SongStatsEntity(songId, filePath)
        upsertSongStats(listOf(s.copy(skips = s.skips + 1)))
    }

    @Transaction
    suspend fun recordRestart(songId: Long, filePath: String?) {
        val s = getSongStats(songId) ?: SongStatsEntity(songId, filePath)
        upsertSongStats(listOf(s.copy(restarts = s.restarts + 1)))
    }

    @Transaction
    suspend fun updateSummary(transform: (StatsSummaryEntity) -> StatsSummaryEntity) {
        upsertSummary(transform(getSummary() ?: StatsSummaryEntity()))
    }

    @Query("DELETE FROM song_stats") suspend fun clearSongStats()
    @Query("DELETE FROM playlist_stats") suspend fun clearPlaylistStats()
    @Query("DELETE FROM weekday_stats") suspend fun clearWeekdayStats()
    @Query("DELETE FROM stats_summary") suspend fun clearSummary()

    @Transaction
    suspend fun clearAll() {
        clearSongStats(); clearPlaylistStats(); clearWeekdayStats(); clearSummary()
    }
}

@Dao
interface PlayEventDao {
    @Insert suspend fun insert(event: PlayEventEntity)
    @Insert suspend fun insertAll(events: List<PlayEventEntity>)

    @Query("SELECT * FROM play_events ORDER BY id") suspend fun getAll(): List<PlayEventEntity>
    @Query("SELECT COUNT(*) FROM play_events") suspend fun count(): Int

    /** Where the song was left through "next" (cue suggestions), newest first, bounded by [limit]. */
    @Query("SELECT end_position_ms FROM play_events WHERE song_id = :songId AND reason = :reason ORDER BY started_at_ms DESC, id DESC LIMIT :limit")
    suspend fun endPositions(songId: Long, reason: Int, limit: Int): List<Long>

    /**
     * Bulk form of [endPositions] for the cue suggestions review (D-122): every [reason] event of [songIds] that have no
     * `song_cues` row at all (a user cue, a dismissal or a stored suggestion), grouped by song, newest first within a
     * song. Callers pass at most 900 ids per call (SQLite's bound-variable limit); the caller caps each song at its
     * newest events.
     */
    @Query(
        "SELECT song_id, end_position_ms FROM play_events WHERE reason = :reason AND song_id IN (:songIds) " +
            "AND song_id NOT IN (SELECT song_id FROM song_cues) ORDER BY song_id, started_at_ms DESC, id DESC",
    )
    suspend fun endPositionsWithoutCue(reason: Int, songIds: List<Long>): List<SongEndPositionRow>

    /** Bounded delete (index on `started_at_ms`): at most [limit] rows older than [cutoffMs]; returns the rows removed. */
    @Query("DELETE FROM play_events WHERE id IN (SELECT id FROM play_events WHERE started_at_ms < :cutoffMs LIMIT :limit)")
    suspend fun deleteOlderThan(cutoffMs: Long, limit: Int): Int

    /** Listening diary (all bounded): start instants, newest first, capped at [limit]. Emits on every table change. */
    @Query("SELECT started_at_ms FROM play_events ORDER BY started_at_ms DESC LIMIT :limit")
    fun observeStartTimes(limit: Int): Flow<List<Long>>

    /** Events with `fromMs <= started_at_ms < toMs`, oldest first, capped at [limit]. */
    @Query("SELECT * FROM play_events WHERE started_at_ms >= :fromMs AND started_at_ms < :toMs ORDER BY started_at_ms ASC, id ASC LIMIT :limit")
    suspend fun between(fromMs: Long, toMs: Long, limit: Int): List<PlayEventEntity>

    @Query("SELECT MIN(started_at_ms) FROM play_events") suspend fun earliestStartMs(): Long?

    /** Albums heard start to finish: every event reduced to four columns, oldest first. Emits on every table change. */
    @Query("SELECT song_id, started_at_ms, ended_at_ms, reason FROM play_events ORDER BY started_at_ms ASC, id ASC")
    fun observeTraces(): Flow<List<PlayTraceRow>>

    /** Keyset page for export: rows with `id > afterId`, at most [limit]. */
    @Query("SELECT * FROM play_events WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageAfter(afterId: Long, limit: Int): List<PlayEventEntity>

    /** Bounded delete of one range (forget a day); returns the rows removed. */
    @Query("DELETE FROM play_events WHERE id IN (SELECT id FROM play_events WHERE started_at_ms >= :fromMs AND started_at_ms < :toMs LIMIT :limit)")
    suspend fun deleteBetween(fromMs: Long, toMs: Long, limit: Int): Int

    @Query("UPDATE play_events SET song_id = :newId WHERE song_id = :oldId") suspend fun remapSong(oldId: Long, newId: Long)
    @Query("DELETE FROM play_events") suspend fun clearAll()
}

@Dao
interface RatingDao {
    @Query("SELECT * FROM song_ratings") fun observeAll(): Flow<List<SongRatingEntity>>
    @Query("SELECT * FROM song_ratings") suspend fun getAll(): List<SongRatingEntity>
    @Upsert suspend fun upsert(item: SongRatingEntity)
    @Upsert suspend fun upsertAll(items: List<SongRatingEntity>)
    @Query("DELETE FROM song_ratings WHERE song_id = :songId") suspend fun delete(songId: Long)
    @Query("DELETE FROM song_ratings WHERE song_id IN (:ids)") suspend fun deleteAll(ids: List<Long>)
    @Query("DELETE FROM song_ratings") suspend fun clearAll()
}

@Dao
interface CueDao {
    @Query("SELECT * FROM song_cues") suspend fun getAll(): List<SongCueEntity>
    @Query("SELECT * FROM song_cues") fun observeAll(): Flow<List<SongCueEntity>>
    @Query("SELECT * FROM song_cues WHERE song_id IN (:ids)") suspend fun getByIds(ids: List<Long>): List<SongCueEntity>
    @Query("SELECT * FROM song_cues WHERE song_id = :songId") suspend fun get(songId: Long): SongCueEntity?
    @Query("SELECT * FROM song_cues WHERE source = :source") suspend fun getBySource(source: String): List<SongCueEntity>
    @Upsert suspend fun upsert(item: SongCueEntity)
    @Upsert suspend fun upsertAll(items: List<SongCueEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAllIgnoring(items: List<SongCueEntity>)
    @Query("DELETE FROM song_cues WHERE song_id = :songId") suspend fun delete(songId: Long)
    @Query("DELETE FROM song_cues") suspend fun clearAll()
}

@Dao
interface LinerNoteDao {
    @Query("SELECT * FROM liner_notes WHERE song_id = :songId ORDER BY position_ms, id")
    fun observe(songId: Long): Flow<List<LinerNoteEntity>>

    @Query("SELECT * FROM liner_notes ORDER BY id") suspend fun getAll(): List<LinerNoteEntity>
    @Query("SELECT * FROM liner_notes WHERE id = :id") suspend fun get(id: Long): LinerNoteEntity?
    @Query("SELECT COUNT(*) FROM liner_notes WHERE song_id = :songId") suspend fun count(songId: Long): Int
    @Insert suspend fun insert(item: LinerNoteEntity): Long
    @Upsert suspend fun upsertAll(items: List<LinerNoteEntity>)
    @Query("UPDATE liner_notes SET position_ms = :positionMs, text = :text WHERE id = :id")
    suspend fun update(id: Long, positionMs: Long, text: String)
    @Query("DELETE FROM liner_notes WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM liner_notes") suspend fun clearAll()
}

@Dao
interface CueTrackDao {
    @Query("SELECT * FROM cue_tracks") fun observeAll(): Flow<List<CueTrackEntity>>
    @Query("SELECT * FROM cue_tracks") suspend fun getAll(): List<CueTrackEntity>
    @Query("SELECT * FROM cue_tracks WHERE virtual_id = :id") suspend fun get(id: Long): CueTrackEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAll(rows: List<CueTrackEntity>)
    @Query("DELETE FROM cue_tracks") suspend fun clearAll()

    /** Swaps the whole table for [rows] in one transaction. */
    @Transaction
    suspend fun replaceAll(rows: List<CueTrackEntity>) {
        clearAll()
        if (rows.isNotEmpty()) insertAll(rows)
    }
}

@Dao
interface SmartPlaylistDao {
    @Query("SELECT * FROM smart_playlists ORDER BY position, created_at_ms")
    fun observeAll(): Flow<List<SmartPlaylistEntity>>

    @Query("SELECT * FROM smart_playlists ORDER BY position, created_at_ms") suspend fun getAll(): List<SmartPlaylistEntity>
    @Query("SELECT * FROM smart_playlists WHERE id = :id") suspend fun get(id: String): SmartPlaylistEntity?
    @Query("SELECT COALESCE(MAX(position), -1) FROM smart_playlists") suspend fun maxPosition(): Int
    @Upsert suspend fun upsert(item: SmartPlaylistEntity)
    @Query("DELETE FROM smart_playlists WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM smart_playlists") suspend fun clearAll()
}

/** D-26/D-49: re-points favorites, playlist entries and stats to new song ids by file path. */
@Dao
interface RelinkDao {
    @Query("SELECT f.song_id AS old_id, s.id AS new_id FROM favorite_songs f JOIN songs s ON s.file_path = f.file_path WHERE f.song_id != s.id AND f.song_id > 0")
    suspend fun favoriteRelinks(): List<IdRelink>

    @Query("SELECT DISTINCT e.song_id AS old_id, s.id AS new_id FROM playlist_entries e JOIN songs s ON s.file_path = e.file_path WHERE e.song_id != s.id AND e.song_id > 0")
    suspend fun playlistRelinks(): List<IdRelink>

    @Query("SELECT t.song_id AS old_id, s.id AS new_id FROM song_stats t JOIN songs s ON s.file_path = t.file_path WHERE t.song_id != s.id AND t.song_id > 0")
    suspend fun statsRelinks(): List<IdRelink>

    /**
     * Collision rule (both ids already have a row): the row of [newId] stays and the stale [oldId] row is dropped, so a
     * favorite is never lost (the song stays a favorite either way). Without a collision the row moves to [newId].
     */
    @Transaction
    suspend fun relinkFavorite(oldId: Long, newId: Long) {
        moveFavoriteIfFree(oldId, newId)
        deleteFavorite(oldId)
    }

    @Query("UPDATE OR IGNORE favorite_songs SET song_id = :newId WHERE song_id = :oldId")
    suspend fun moveFavoriteIfFree(oldId: Long, newId: Long)

    @Query("DELETE FROM favorite_songs WHERE song_id = :id")
    suspend fun deleteFavorite(id: Long)

    @Query("UPDATE playlist_entries SET song_id = :newId WHERE song_id = :oldId AND file_path IN (SELECT file_path FROM songs WHERE id = :newId)")
    suspend fun relinkPlaylistEntry(oldId: Long, newId: Long)

    /**
     * Collision rule (both ids already have a row): the counters of both rows are added up into the [newId] row (plays
     * made under either id count), the later last-played time wins, then the [oldId] row is dropped. Without a collision
     * the row moves to [newId]. Nothing is silently overwritten.
     */
    @Transaction
    suspend fun relinkStats(oldId: Long, newId: Long) {
        mergeStatsInto(oldId, newId)
        moveStatsIfFree(oldId, newId)
        deleteStats(oldId)
    }

    @Query(
        "UPDATE song_stats SET " +
            "plays = plays + (SELECT o.plays FROM song_stats o WHERE o.song_id = :oldId), " +
            "skips = skips + (SELECT o.skips FROM song_stats o WHERE o.song_id = :oldId), " +
            "restarts = restarts + (SELECT o.restarts FROM song_stats o WHERE o.song_id = :oldId), " +
            "plays_morning = plays_morning + (SELECT o.plays_morning FROM song_stats o WHERE o.song_id = :oldId), " +
            "plays_afternoon = plays_afternoon + (SELECT o.plays_afternoon FROM song_stats o WHERE o.song_id = :oldId), " +
            "plays_evening = plays_evening + (SELECT o.plays_evening FROM song_stats o WHERE o.song_id = :oldId), " +
            "plays_night = plays_night + (SELECT o.plays_night FROM song_stats o WHERE o.song_id = :oldId), " +
            "last_played_at_ms = NULLIF(MAX(COALESCE(last_played_at_ms, 0), " +
            "COALESCE((SELECT o.last_played_at_ms FROM song_stats o WHERE o.song_id = :oldId), 0)), 0) " +
            "WHERE song_id = :newId AND :oldId != :newId AND EXISTS (SELECT 1 FROM song_stats o WHERE o.song_id = :oldId)",
    )
    suspend fun mergeStatsInto(oldId: Long, newId: Long)

    @Query("UPDATE OR IGNORE song_stats SET song_id = :newId WHERE song_id = :oldId")
    suspend fun moveStatsIfFree(oldId: Long, newId: Long)

    @Query("DELETE FROM song_stats WHERE song_id = :id")
    suspend fun deleteStats(id: Long)

    @Query("SELECT r.song_id AS old_id, s.id AS new_id FROM song_ratings r JOIN songs s ON s.file_path = r.file_path WHERE r.song_id != s.id AND r.song_id > 0")
    suspend fun ratingRelinks(): List<IdRelink>

    /**
     * Collision rule (both ids already have a row): the [newId] rating stays (it was given after the rescan, so it is
     * the more recent one) and the stale [oldId] rating is dropped. A song that has a rating keeps a rating.
     */
    @Transaction
    suspend fun relinkRating(oldId: Long, newId: Long) {
        moveRatingIfFree(oldId, newId)
        deleteRating(oldId)
    }

    @Query("UPDATE OR IGNORE song_ratings SET song_id = :newId WHERE song_id = :oldId")
    suspend fun moveRatingIfFree(oldId: Long, newId: Long)

    @Query("DELETE FROM song_ratings WHERE song_id = :id")
    suspend fun deleteRating(id: Long)

    @Query("SELECT c.song_id AS old_id, s.id AS new_id FROM song_cues c JOIN songs s ON s.file_path = c.file_path WHERE c.song_id != s.id AND c.song_id > 0")
    suspend fun cueRelinks(): List<IdRelink>

    /** Collision rule as for ratings: the [newId] cue stays, the stale [oldId] cue is dropped. */
    @Transaction
    suspend fun relinkCue(oldId: Long, newId: Long) {
        moveCueIfFree(oldId, newId)
        deleteCue(oldId)
    }

    @Query("UPDATE OR IGNORE song_cues SET song_id = :newId WHERE song_id = :oldId")
    suspend fun moveCueIfFree(oldId: Long, newId: Long)

    @Query("DELETE FROM song_cues WHERE song_id = :id")
    suspend fun deleteCue(id: Long)

    @Query("SELECT DISTINCT n.song_id AS old_id, s.id AS new_id FROM liner_notes n JOIN songs s ON s.file_path = n.file_path WHERE n.song_id != s.id AND n.song_id > 0")
    suspend fun linerNoteRelinks(): List<IdRelink>

    /** Notes have their own primary key, so moving them to the new song id never collides. */
    @Query("UPDATE liner_notes SET song_id = :newId WHERE song_id = :oldId")
    suspend fun relinkLinerNotes(oldId: Long, newId: Long)

    @Query("UPDATE play_events SET song_id = :newId WHERE song_id = :oldId")
    suspend fun relinkPlayEvents(oldId: Long, newId: Long)

    @Query("UPDATE stats_summary SET first_played_song_id = :newId WHERE id = 0 AND first_played_song_id = :oldId")
    suspend fun relinkFirstPlayedSong(oldId: Long, newId: Long)

    /** Sets the stored path of [ids]' favorites / playlist entries / stats / ratings / cues / liner notes to their library song's path (D-72). */
    @Query("UPDATE favorite_songs SET file_path = (SELECT file_path FROM songs WHERE songs.id = favorite_songs.song_id) WHERE song_id IN (:ids) AND song_id IN (SELECT id FROM songs)")
    suspend fun refreshFavoritePaths(ids: List<Long>)

    @Query("UPDATE playlist_entries SET file_path = (SELECT file_path FROM songs WHERE songs.id = playlist_entries.song_id) WHERE song_id IN (:ids) AND song_id IN (SELECT id FROM songs)")
    suspend fun refreshPlaylistPaths(ids: List<Long>)

    @Query("UPDATE song_stats SET file_path = (SELECT file_path FROM songs WHERE songs.id = song_stats.song_id) WHERE song_id IN (:ids) AND song_id IN (SELECT id FROM songs)")
    suspend fun refreshStatsPaths(ids: List<Long>)

    @Query("UPDATE song_ratings SET file_path = (SELECT file_path FROM songs WHERE songs.id = song_ratings.song_id) WHERE song_id IN (:ids) AND song_id IN (SELECT id FROM songs)")
    suspend fun refreshRatingPaths(ids: List<Long>)

    @Query("UPDATE song_cues SET file_path = (SELECT file_path FROM songs WHERE songs.id = song_cues.song_id) WHERE song_id IN (:ids) AND song_id IN (SELECT id FROM songs)")
    suspend fun refreshCuePaths(ids: List<Long>)

    @Query("UPDATE liner_notes SET file_path = (SELECT file_path FROM songs WHERE songs.id = liner_notes.song_id) WHERE song_id IN (:ids) AND song_id IN (SELECT id FROM songs)")
    suspend fun refreshLinerNotePaths(ids: List<Long>)

    /** Fills missing paths of playlist entries / stats from the current library. */
    @Query("UPDATE playlist_entries SET file_path = (SELECT file_path FROM songs WHERE songs.id = playlist_entries.song_id) WHERE file_path IS NULL")
    suspend fun backfillPlaylistPaths()

    @Query("UPDATE song_stats SET file_path = (SELECT file_path FROM songs WHERE songs.id = song_stats.song_id) WHERE file_path IS NULL")
    suspend fun backfillStatsPaths()

    /**
     * File actions (rename, restore): every stored reference to the file at [old] follows it to [new], in the caller's
     * transaction. Virtual CUE track ids derive from the path, so the user data of those ids is re-keyed with the same
     * collision rules as the D-49 relink (a row already under the new id stays, the stale one is dropped).
     * A stale library row sitting on [new] (a file that is gone) makes way for the moved one: the unique `file_path`
     * index allows one row per path. The rescan that follows relinks by path, so a new MediaStore id loses nothing.
     */
    @Transaction
    suspend fun remapPath(oldPath: String, newPath: String) {
        if (oldPath == newPath) return
        for (row in cueTracksOf(oldPath)) {
            val oldId = row.virtualId
            val newId = CueVirtualSongs.virtualId(newPath, row.trackNo)
            if (oldId == newId) continue
            relinkFavorite(oldId, newId)
            relinkStats(oldId, newId)
            relinkRating(oldId, newId)
            relinkCue(oldId, newId)
            relinkLinerNotes(oldId, newId)
            moveVirtualPlaylistEntries(oldId, newId)
            relinkPlayEvents(oldId, newId)
            relinkFirstPlayedSong(oldId, newId)
        }
        val moved = cueTracksOf(oldPath)
        if (moved.isNotEmpty()) {
            deleteCueTracksOf(oldPath)
            insertCueTracks(moved.map { it.copy(virtualId = CueVirtualSongs.virtualId(newPath, it.trackNo), filePath = newPath) })
        }
        repointCueSheet(oldPath, newPath)
        repointFavorites(oldPath, newPath)
        repointPlaylistEntries(oldPath, newPath)
        repointStats(oldPath, newPath)
        repointRatings(oldPath, newPath)
        repointSongCues(oldPath, newPath)
        repointLinerNotes(oldPath, newPath)
        repointArtwork(oldPath, newPath)
        deleteSongRowAt(newPath, oldPath)
        repointSong(oldPath, newPath)
    }

    @Transaction
    suspend fun remapPaths(oldToNew: Map<String, String>) {
        oldToNew.forEach { (old, new) -> remapPath(old, new) }
    }

    @Query("SELECT * FROM cue_tracks WHERE file_path = :path")
    suspend fun cueTracksOf(path: String): List<CueTrackEntity>

    @Query("DELETE FROM cue_tracks WHERE file_path = :path")
    suspend fun deleteCueTracksOf(path: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCueTracks(rows: List<CueTrackEntity>)

    @Query("UPDATE cue_tracks SET cue_path = :newPath WHERE cue_path = :oldPath")
    suspend fun repointCueSheet(oldPath: String, newPath: String)

    /** Playlist slots keep their position; only the id changes (a virtual id has no library row to check). */
    @Query("UPDATE playlist_entries SET song_id = :newId WHERE song_id = :oldId")
    suspend fun moveVirtualPlaylistEntries(oldId: Long, newId: Long)

    @Query("UPDATE favorite_songs SET file_path = :newPath WHERE file_path = :oldPath")
    suspend fun repointFavorites(oldPath: String, newPath: String)

    @Query("UPDATE playlist_entries SET file_path = :newPath WHERE file_path = :oldPath")
    suspend fun repointPlaylistEntries(oldPath: String, newPath: String)

    @Query("UPDATE song_stats SET file_path = :newPath WHERE file_path = :oldPath")
    suspend fun repointStats(oldPath: String, newPath: String)

    @Query("UPDATE song_ratings SET file_path = :newPath WHERE file_path = :oldPath")
    suspend fun repointRatings(oldPath: String, newPath: String)

    @Query("UPDATE song_cues SET file_path = :newPath WHERE file_path = :oldPath")
    suspend fun repointSongCues(oldPath: String, newPath: String)

    @Query("UPDATE liner_notes SET file_path = :newPath WHERE file_path = :oldPath")
    suspend fun repointLinerNotes(oldPath: String, newPath: String)

    /** A sidecar cover that moved or was renamed with the song. */
    @Query("UPDATE songs SET artwork_path = :newPath WHERE artwork_path = :oldPath")
    suspend fun repointArtwork(oldPath: String, newPath: String)

    @Query("DELETE FROM songs WHERE file_path = :newPath AND id NOT IN (SELECT id FROM songs WHERE file_path = :oldPath)")
    suspend fun deleteSongRowAt(newPath: String, oldPath: String)

    @Query("UPDATE songs SET file_path = :newPath WHERE file_path = :oldPath")
    suspend fun repointSong(oldPath: String, newPath: String)

    @Transaction
    suspend fun relinkAll() {
        val remapped = LinkedHashSet<IdRelink>()
        favoriteRelinks().forEach { remapped += it; relinkFavorite(it.oldId, it.newId) }
        playlistRelinks().forEach { remapped += it; relinkPlaylistEntry(it.oldId, it.newId) }
        statsRelinks().forEach { remapped += it; relinkStats(it.oldId, it.newId) }
        ratingRelinks().forEach { remapped += it; relinkRating(it.oldId, it.newId) }
        cueRelinks().forEach { remapped += it; relinkCue(it.oldId, it.newId) }
        linerNoteRelinks().forEach { remapped += it; relinkLinerNotes(it.oldId, it.newId) }
        remapped.forEach {
            relinkPlayEvents(it.oldId, it.newId)
            relinkFirstPlayedSong(it.oldId, it.newId)
        }
        backfillPlaylistPaths()
        backfillStatsPaths()
    }
}
