package de.yurtemre.sonora.shared.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Library cache row (SPEC §5.2 `songs`). */
@Entity(tableName = "songs", indices = [Index(value = ["file_path"], unique = true), Index(value = ["album_id"])])
data class SongEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "artwork_path") val artworkPath: String? = null,
    val format: String? = null,
    val bitrate: Int? = null,
    @ColumnInfo(name = "sample_rate") val sampleRate: Int? = null,
    @ColumnInfo(name = "last_modified_ms") val lastModifiedMs: Long? = null,
    @ColumnInfo(name = "date_added_ms") val dateAddedMs: Long? = null,
    @ColumnInfo(name = "file_size") val fileSize: Long? = null,
    @ColumnInfo(name = "has_lyrics") val hasLyrics: Boolean = false,
    @ColumnInfo(name = "seed_color") val seedColor: Int? = null,
    @ColumnInfo(name = "track_number") val trackNumber: Int? = null,
    @ColumnInfo(name = "disc_number") val discNumber: Int? = null,
    @ColumnInfo(name = "album_artist") val albumArtist: String? = null,
    val genre: String? = null,
    val year: Int? = null,
    @ColumnInfo(name = "album_id") val albumId: Long? = null,
    @ColumnInfo(name = "rg_track_gain") val rgTrackGain: Double? = null,
    @ColumnInfo(name = "rg_album_gain") val rgAlbumGain: Double? = null,
    @ColumnInfo(name = "rg_track_peak") val rgTrackPeak: Double? = null,
    @ColumnInfo(name = "rg_album_peak") val rgAlbumPeak: Double? = null,
    @ColumnInfo(name = "rg_scanned") val rgScanned: Boolean = false,
    /** Duration re-measured from the file (MP3 frame walk); reset when path/size/mtime change. */
    @ColumnInfo(name = "duration_verified", defaultValue = "0") val durationVerified: Boolean = false,
    /** Computed EBU R128 integrated loudness (LUFS) of the file; null until [r128State] is 1. Never written to the file. */
    @ColumnInfo(name = "r128_track_lufs") val r128TrackLufs: Double? = null,
    /** Linear sample peak measured by the same scan. */
    @ColumnInfo(name = "r128_peak") val r128Peak: Double? = null,
    /** Gated 400 ms blocks behind [r128TrackLufs]; the weight for album energy-mean. */
    @ColumnInfo(name = "r128_blocks", defaultValue = "0") val r128Blocks: Int = 0,
    /** 0 never scanned, 1 done, 2 failed (retried only after the file changes). */
    @ColumnInfo(name = "r128_state", defaultValue = "0") val r128State: Int = 0,
    /** `size:mtime` of the file the values were computed from; a different signature invalidates them. */
    @ColumnInfo(name = "r128_file_sig") val r128FileSig: String? = null,
    /** Estimated tempo (beats per minute); null until [analysisState] is 1, and when the song has no clear pulse. Never written to the file. */
    @ColumnInfo(name = "bpm") val bpm: Double? = null,
    /** 0..1 strength of the pulse behind [bpm]. */
    @ColumnInfo(name = "bpm_confidence", defaultValue = "0") val bpmConfidence: Double = 0.0,
    /** Estimated energy 0..1 (loudness, spectral flux and brightness); null until [analysisState] is 1. */
    @ColumnInfo(name = "energy") val energy: Double? = null,
    /** 0 never analysed, 1 done, 2 failed (retried only after the file changes: a changed row is rebuilt without these values). */
    @ColumnInfo(name = "analysis_state", defaultValue = "0") val analysisState: Int = 0,
    /** Genre, bitrate and sample rate were read from the file itself (Android's index does not give them); a changed row starts over. */
    @ColumnInfo(name = "tags_read", defaultValue = "0") val tagsRead: Boolean = false,
)

/** Song favorite; [filePath] enables relink when MediaStore ids change (D-26/D-49). */
@Entity(tableName = "favorite_songs", indices = [Index("file_path")])
data class FavoriteSongEntity(
    @PrimaryKey @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "favorited_at_ms") val favoritedAtMs: Long,
)

@Entity(tableName = "favorite_albums")
data class FavoriteAlbumEntity(
    @PrimaryKey val key: String,
    @ColumnInfo(name = "favorited_at_ms") val favoritedAtMs: Long,
)

@Entity(tableName = "favorite_artists")
data class FavoriteArtistEntity(
    @PrimaryKey val key: String,
    @ColumnInfo(name = "favorited_at_ms") val favoritedAtMs: Long,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String? = null,
    @ColumnInfo(name = "cover_path") val coverPath: String? = null,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
    val position: Int,
)

/** Ordered playlist slot; [filePath] (nullable: unknown for ids missing from library) enables D-49 relink. */
@Entity(
    tableName = "playlist_entries",
    primaryKeys = ["playlist_id", "position"],
    foreignKeys = [ForeignKey(
        entity = PlaylistEntity::class,
        parentColumns = ["id"],
        childColumns = ["playlist_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("song_id"), Index("file_path")],
)
data class PlaylistEntryEntity(
    @ColumnInfo(name = "playlist_id") val playlistId: String,
    val position: Int,
    @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "file_path") val filePath: String? = null,
)

@Entity(tableName = "artist_images")
data class ArtistImageEntity(
    @PrimaryKey @ColumnInfo(name = "artist_key") val artistKey: String,
    val path: String,
)

@Entity(tableName = "song_stats", indices = [Index("file_path")])
data class SongStatsEntity(
    @PrimaryKey @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "file_path") val filePath: String? = null,
    val plays: Int = 0,
    val skips: Int = 0,
    val restarts: Int = 0,
    @ColumnInfo(name = "last_played_at_ms") val lastPlayedAtMs: Long? = null,
    /** Complete listens per time-of-day slot (TimeOfDayMix.slotFor); plays recorded before v4 are in none. */
    @ColumnInfo(name = "plays_morning", defaultValue = "0") val playsMorning: Int = 0,
    @ColumnInfo(name = "plays_afternoon", defaultValue = "0") val playsAfternoon: Int = 0,
    @ColumnInfo(name = "plays_evening", defaultValue = "0") val playsEvening: Int = 0,
    @ColumnInfo(name = "plays_night", defaultValue = "0") val playsNight: Int = 0,
)

@Entity(tableName = "playlist_stats")
data class PlaylistStatsEntity(
    @PrimaryKey @ColumnInfo(name = "playlist_id") val playlistId: String,
    val plays: Int = 0,
)

/** [day] 0 = Sunday .. 6 = Saturday. */
@Entity(tableName = "weekday_stats")
data class WeekdayStatsEntity(
    @PrimaryKey val day: Int,
    val plays: Int = 0,
)

/** Single row, [id] = 0. */
@Entity(tableName = "stats_summary")
data class StatsSummaryEntity(
    @PrimaryKey val id: Int = 0,
    @ColumnInfo(name = "complete_song_listens") val completeSongListens: Int = 0,
    @ColumnInfo(name = "first_played_song_id") val firstPlayedSongId: Long = -1,
    @ColumnInfo(name = "first_played_date") val firstPlayedDate: Long? = null,
    @ColumnInfo(name = "shuffle_session_starts") val shuffleSessionStarts: Int = 0,
)

/**
 * One row per track end (roadmap rank 35; shared by the listening diary, cue points and smart shuffle).
 * [playedMs] is the listened media time, [endPositionMs] where playback stood when the track ended,
 * [reason] one of the PlayEndReason codes. No foreign key: rows outlive a song's re-scan.
 * In backups and device sync as the optional `diary` section (BAK-07); pruned by the retention setting.
 */
@Entity(tableName = "play_events", indices = [Index("song_id"), Index("started_at_ms")])
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "started_at_ms") val startedAtMs: Long,
    @ColumnInfo(name = "ended_at_ms") val endedAtMs: Long,
    @ColumnInfo(name = "played_ms") val playedMs: Long,
    @ColumnInfo(name = "end_position_ms") val endPositionMs: Long,
    val reason: Int,
)

/** Query projection of `play_events` for the bulk cue suggestions (not an entity). */
data class SongEndPositionRow(
    @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "end_position_ms") val endPositionMs: Long,
)

/** Query projection of `play_events` for the albums-heard-start-to-finish stat (not an entity). */
data class PlayTraceRow(
    @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "started_at_ms") val startedAtMs: Long,
    @ColumnInfo(name = "ended_at_ms") val endedAtMs: Long,
    val reason: Int,
)

/** One play of an album's song with the song played right before it, null for the very first play (not an entity). */
data class AlbumPlayRow(
    val id: Long,
    @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "started_at_ms") val startedAtMs: Long,
    @ColumnInfo(name = "ended_at_ms") val endedAtMs: Long,
    val reason: Int,
    @ColumnInfo(name = "previous_song_id") val previousSongId: Long?,
)

/**
 * Star rating (1..5) of a song; unrated songs have no row. Keyed like favourites: by song id plus file path so the
 * rating survives a MediaStore id change (D-26/D-49 relink). In backups and device sync (BAK-07).
 */
@Entity(tableName = "song_ratings", indices = [Index("file_path")])
data class SongRatingEntity(
    @PrimaryKey @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
    val rating: Int,
)

/**
 * Sound effects saved for one song (PLAY-33); songs without a row play with the effects of the queue. Keyed like ratings:
 * song id plus file path for the D-49 relink. In backups and device sync (BAK-07).
 */
@Entity(tableName = "song_effects", indices = [Index("file_path")])
data class SongEffectsEntity(
    @PrimaryKey @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
    /** Storage name of the speed preset; null = none. */
    val preset: String?,
    val speed: Double,
    val pitch: Double,
    @ColumnInfo(name = "bass_boost") val bassBoost: Boolean,
    val warmth: Boolean,
    @ColumnInfo(name = "lo_fi") val loFi: Boolean,
    @ColumnInfo(name = "custom_eq") val customEq: Boolean,
    /** Gains in dB per band, separated by spaces; null = never set. */
    @ColumnInfo(name = "custom_eq_gains") val customEqGains: String?,
)

/**
 * What the user said a file is: a podcast or a song. No row = nobody said, so its length decides (`PodcastRule`). Keyed
 * by the file alone, because that is what the choice is about; a rename or move takes it along
 * ([RelinkDao.remapPath]). In backups and device sync (BAK-07).
 */
@Entity(tableName = "podcast_choices")
data class PodcastChoiceEntity(
    @PrimaryKey @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "is_podcast") val isPodcast: Boolean,
)

/** What the user said about the drops of a file (`DropMarks`, D-167), keyed and carried along like [PodcastChoiceEntity]. */
@Entity(tableName = "drop_marks")
data class DropMarksEntity(
    @PrimaryKey @ColumnInfo(name = "file_path") val filePath: String,
    val marks: String,
)

/**
 * Level over time and moments of a file (`SongShape`, D-167). A table of its own because only the song that plays needs it: in
 * `songs` it would be read with every reload of the library. Keyed by the file, so new song ids do not matter; a rename or
 * move takes it along ([RelinkDao.remapPath]). [fileSig] (`size:mtime`) tells whether the file is still the one that was
 * heard. [bands] is null when it could not be read. Computed again when missing, so never in backups.
 */
@Entity(tableName = "song_shapes")
class SongShapeEntity(
    @PrimaryKey @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "file_sig") val fileSig: String?,
    /** See `SongMoment.encode`. */
    val moments: String,
    @ColumnInfo(name = "length_ms") val lengthMs: Long,
    val bands: ByteArray?,
)

/**
 * Cue points of a song (roadmap rank 42): playback starts at [startMs] and ends at [endMs] (null = the end of the
 * file). [source] is `user` (set by hand) or `suggested` (from skip history, later PR); only `user` cues clip
 * playback. Keyed like ratings: song id plus file path for the D-49 relink. `user` and `dismissed` rows are in backups (BAK-07).
 */
@Entity(tableName = "song_cues", indices = [Index("file_path")])
data class SongCueEntity(
    @PrimaryKey @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long?,
    val source: String,
)

/**
 * A private note anchored to [positionMs] (file time) of a song (roadmap rank 43, liner notes). Keyed like ratings and
 * cues: [songId] plus [filePath] for the D-49 relink after a rescan. Up to 500 characters of [text].
 * Leaves the device only in the user's own backups and device sync (BAK-07).
 */
@Entity(tableName = "liner_notes", indices = [Index("song_id"), Index("file_path")])
data class LinerNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "position_ms") val positionMs: Long,
    val text: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/**
 * One virtual track of a CUE sheet (roadmap rank 46): a slice [startMs]..[endMs] (null = end of file) of the audio
 * file [filePath]. [virtualId] is negative (own id space, see `CueVirtualSongs.virtualId`) and the row replaces the
 * parent file in the library while the CUE sheets setting is on. [source] is `cue` (chapters may reuse the table).
 * Rebuilt from the sheets on every sync; not part of backup v1.
 */
@Entity(tableName = "cue_tracks", indices = [Index("file_path")])
data class CueTrackEntity(
    @PrimaryKey @ColumnInfo(name = "virtual_id") val virtualId: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "cue_path") val cuePath: String,
    @ColumnInfo(name = "track_no") val trackNo: Int,
    val title: String?,
    val artist: String?,
    val album: String?,
    @ColumnInfo(name = "album_artist") val albumArtist: String?,
    val genre: String?,
    val year: Int?,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long?,
    val source: String,
)

/** A user-defined rule-based playlist; [rulesJson] is `SmartRulesJson`. In backups and device sync (BAK-07). */
@Entity(tableName = "smart_playlists")
data class SmartPlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "match_all") val matchAll: Boolean,
    @ColumnInfo(name = "rules_json") val rulesJson: String,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
    val position: Int,
)

/** Relink projection: the id a song is stored under and the file it means. */
data class SongPathRow(
    val id: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
)
