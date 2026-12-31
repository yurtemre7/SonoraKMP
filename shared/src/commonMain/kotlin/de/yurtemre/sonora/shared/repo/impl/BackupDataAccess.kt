package de.yurtemre.sonora.shared.repo.impl

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import de.yurtemre.sonora.shared.backup.BackupCue
import de.yurtemre.sonora.shared.backup.BackupNote
import de.yurtemre.sonora.shared.backup.BackupPlay
import de.yurtemre.sonora.shared.backup.BackupSmartPlaylist
import de.yurtemre.sonora.shared.backup.BackupUserData
import de.yurtemre.sonora.shared.backup.NoteKey
import de.yurtemre.sonora.shared.backup.PlayKey
import de.yurtemre.sonora.shared.backup.RestorePlan
import de.yurtemre.sonora.shared.backup.RestoreState
import de.yurtemre.sonora.shared.backup.SettingValue
import de.yurtemre.sonora.shared.db.FavoriteAlbumEntity
import de.yurtemre.sonora.shared.db.FavoriteArtistEntity
import de.yurtemre.sonora.shared.db.FavoriteSongEntity
import de.yurtemre.sonora.shared.db.LinerNoteEntity
import de.yurtemre.sonora.shared.db.PlayEventEntity
import de.yurtemre.sonora.shared.db.PlaylistStatsEntity
import de.yurtemre.sonora.shared.db.DropMarksEntity
import de.yurtemre.sonora.shared.db.PodcastChoiceEntity
import de.yurtemre.sonora.shared.model.DropMarks
import de.yurtemre.sonora.shared.db.SmartPlaylistEntity
import de.yurtemre.sonora.shared.db.SongCueEntity
import de.yurtemre.sonora.shared.db.SongRatingEntity
import de.yurtemre.sonora.shared.db.SongStatsEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.db.StatsSummaryEntity
import de.yurtemre.sonora.shared.db.WeekdayStatsEntity
import de.yurtemre.sonora.shared.db.buildPlaylists
import de.yurtemre.sonora.shared.db.toEntity
import de.yurtemre.sonora.shared.db.toEntryEntities
import de.yurtemre.sonora.shared.db.toModel
import de.yurtemre.sonora.shared.library.cue.CueSource
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.lyrics.LyricsOffset
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.settings.SettingsKeys
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.flow.first

/**
 * Reads and writes shared by backup restore (BAK-04) and device sync (DSYNC-05): the current library,
 * playlists, favorites and DataStore settings, and applying a [RestorePlan].
 */
internal class BackupDataAccess(
    private val db: SonoraDatabase,
    private val settings: SettingsRepository,
    private val clock: Clock,
) {
    private val songDao = db.songDao()
    private val playlistDao = db.playlistDao()
    private val favDao = db.favoritesDao()
    private val statsDao = db.statsDao()

    // ── Reads ───────────────────────────────────────────────────────────────

    /** Every file plus every CUE track (shown or not), hidden songs included. CUE tracks carry [CueVirtualSongs.backupPath]. */
    suspend fun library(): List<Song> {
        val favs = favDao.getSongs().associateBy { it.songId }
        val files = songDao.getAll().map { it.toModel(favs[it.id]) }
        val byPath = files.associateBy { it.filePath }
        val tracks = db.cueTrackDao().getAll().mapNotNull { row ->
            val track = byPath[row.filePath]?.let { CueVirtualSongs.toSong(it, row) } ?: return@mapNotNull null
            val fav = favs[track.id]
            track.copy(
                filePath = CueVirtualSongs.backupPath(row.filePath, row.trackNo),
                isFavorite = fav != null, favoriteDateMs = fav?.favoritedAtMs,
            )
        }
        return files + tracks
    }

    /** BAK-07, keyed by library song ids; suggested cues are left out (they are computed again from the diary). */
    suspend fun userData(prefs: Preferences): BackupUserData {
        val idByPath = songDao.getAll().associate { it.filePath to it.id }
        return BackupUserData(
            ratings = db.ratingDao().getAll().associate { it.songId to it.rating },
            smartPlaylists = db.smartPlaylistDao().getAll()
                .associate { it.id to BackupSmartPlaylist(it.name, it.matchAll, it.rulesJson, it.createdAtMs) },
            effects = db.songEffectsDao().getAll().associate { it.songId to it.toModel() },
            cues = db.cueDao().getAll().mapNotNull { c ->
                when (CueSource.fromStorage(c.source)) {
                    CueSource.User -> c.songId to BackupCue(c.startMs, c.endMs)
                    CueSource.Dismissed -> c.songId to BackupCue(c.startMs, c.endMs, dismissed = true)
                    CueSource.Suggested -> null
                }
            }.toMap(),
            notes = db.linerNoteDao().getAll().associate { NoteKey(it.songId, it.createdAt) to BackupNote(it.positionMs, it.text) },
            lyricsOffsets = LyricsOffset.parseMap(prefs[SettingsKeys.LYRICS_OFFSETS])
                .mapNotNull { (path, ms) -> idByPath[path]?.let { it to ms } }.toMap(),
            hiddenSongs = prefs[SettingsKeys.HIDDEN_SONG_PATHS].orEmpty().mapNotNullTo(LinkedHashSet()) { idByPath[it] },
            podcasts = db.podcastChoiceDao().getAll().mapNotNull { c -> idByPath[c.filePath]?.let { it to c.isPodcast } }.toMap(),
            dropMarks = db.dropMarksDao().getAll().mapNotNull { m -> idByPath[m.filePath]?.let { it to DropMarks.decode(m.marks) } }.toMap(),
            plays = db.playEventDao().getAll().associate {
                PlayKey(it.songId, it.startedAtMs) to BackupPlay(it.endedAtMs, it.playedMs, it.endPositionMs, it.reason)
            },
        )
    }

    suspend fun playlists(): List<Playlist> =
        buildPlaylists(playlistDao.getPlaylists(), playlistDao.observeEntries().first())

    suspend fun favoriteAlbums(): Map<String, Long> = favDao.observeAlbums().first().associate { it.key to it.favoritedAtMs }

    suspend fun favoriteArtists(): Map<String, Long> = favDao.observeArtists().first().associate { it.key to it.favoritedAtMs }

    /** Songs that are in a playlist but not in the library now: path to the id the playlist knows them by. */
    private suspend fun awaySongs(library: List<Song>): Map<String, Long> {
        val here = library.mapTo(HashSet()) { it.filePath }
        return playlistDao.storedPaths().filter { it.filePath !in here }.associate { it.filePath to it.id }
    }

    suspend fun restoreState(prefs: Preferences): RestoreState = restoreState(prefs, library())

    private suspend fun restoreState(prefs: Preferences, library: List<Song>) = RestoreState(
        library = library, playlists = playlists(), awaySongs = awaySongs(library),
        favoriteAlbums = favoriteAlbums(), favoriteArtists = favoriteArtists(),
        settings = storedSettings(prefs), userData = userData(prefs),
    )

    suspend fun readPrefs(): Preferences {
        var snap: Preferences? = null
        settings.edit { snap = it.toPreferences() }
        return snap!!
    }

    /** DataStore values → backup-typed [SettingValue]s (Long/Int → Int, Double → Decimal, gains JSON stays Str). */
    fun storedSettings(p: Preferences): Map<String, SettingValue> {
        val out = LinkedHashMap<String, SettingValue>()
        for ((key, value) in p.asMap()) {
            out[key.name] = when (value) {
                is Boolean -> SettingValue.Bool(value)
                is Int -> SettingValue.Int(value.toLong())
                is Long -> SettingValue.Int(value)
                is Double -> SettingValue.Decimal(value)
                is Float -> SettingValue.Decimal(value.toDouble())
                is String -> SettingValue.Str(value)
                else -> continue
            }
        }
        return out
    }

    // ── Writes ──────────────────────────────────────────────────────────────

    suspend fun writePrefs(snapshot: Preferences) = settings.edit { m ->
        m.clear()
        @Suppress("UNCHECKED_CAST")
        for ((k, v) in snapshot.asMap()) m[k as Preferences.Key<Any>] = v
    }

    suspend fun applySettings(plan: RestorePlan) {
        val offsets = plan.userData.lyricsOffsets
        val hidden = plan.userData.hiddenSongs
        if (plan.settingWrites.isEmpty() && plan.settingRemovals.isEmpty() && offsets.isEmpty() && hidden.isEmpty()) return
        val pathById = if (offsets.isEmpty() && hidden.isEmpty()) emptyMap() else songDao.getAll().associate { it.id to it.filePath }
        settings.edit { m ->
            if (offsets.isNotEmpty()) {
                val current = LyricsOffset.parseMap(m[SettingsKeys.LYRICS_OFFSETS])
                val added = offsets.mapNotNull { (id, ms) -> pathById[id]?.let { it to ms } }.toMap()
                // The store keeps the newest entries when it is full, so this device's own go last.
                m[SettingsKeys.LYRICS_OFFSETS] = LyricsOffset.serializeMap(added + (current - added.keys))
            }
            if (hidden.isNotEmpty()) {
                m[SettingsKeys.HIDDEN_SONG_PATHS] = m[SettingsKeys.HIDDEN_SONG_PATHS].orEmpty() + hidden.mapNotNull { pathById[it] }
            }
            for (k in plan.settingRemovals) {
                m.asMap().keys.filter { it.name == k }.forEach { m.remove(it) }
            }
            for ((k, v) in plan.settingWrites) {
                // Drop any same-named key of another type first.
                m.asMap().keys.filter { it.name == k }.forEach { m.remove(it) }
                when (v) {
                    is SettingValue.Bool -> m[booleanPreferencesKey(k)] = v.value
                    is SettingValue.Int ->
                        if (k in longKeys) m[longPreferencesKey(k)] = v.value else m[intPreferencesKey(k)] = v.value.toInt()
                    is SettingValue.Decimal -> m[doublePreferencesKey(k)] = v.value
                    is SettingValue.Str -> m[stringPreferencesKey(k)] = v.value
                    is SettingValue.StrList -> Unit // never produced for stored keys
                }
            }
        }
    }

    suspend fun applyDb(plan: RestorePlan) = db.useWriterConnection { c ->
        c.immediateTransaction {
            val pathById = songDao.getAll().associate { it.id to it.filePath }
            // Favorites, ratings, cues and notes of a CUE track store the path of its file, as the app does.
            val ownerPath = pathById + db.cueTrackDao().getAll().associate { it.virtualId to it.filePath }
            plan.favoriteAlbums?.let { m -> favDao.upsertAlbums(m.map { FavoriteAlbumEntity(it.key, it.value) }) }
            plan.favoriteArtists?.let { m -> favDao.upsertArtists(m.map { FavoriteArtistEntity(it.key, it.value) }) }
            if (plan.newFavoriteSongs.isNotEmpty()) {
                favDao.upsertSongs(plan.newFavoriteSongs.mapNotNull { (id, date) ->
                    ownerPath[id]?.let { FavoriteSongEntity(id, it, date) }
                })
            }
            plan.playlists?.let { list ->
                // A song that is away keeps the path it had: that links it again when it returns (D-49).
                val entryPath = playlistDao.storedPaths().associate { it.id to it.filePath } + pathById
                var pos = playlistDao.maxPosition()
                for (p in list) {
                    val existing = playlistDao.getPlaylist(p.id)
                    val entity = p.toEntity(existing?.createdAtMs ?: (p.id.toLongOrNull() ?: clock.nowMs()), existing?.position ?: ++pos)
                    playlistDao.upsertWithEntries(entity, p.toEntryEntities { entryPath[it] })
                }
            }
            plan.stats?.let { s ->
                statsDao.clearAll()
                statsDao.upsertSongStats(s.songs.map { (id, st) ->
                    SongStatsEntity(
                        id, pathById[id], st.plays, st.skips, st.restarts, st.lastPlayedAtMs,
                        playsMorning = st.slotPlays.morning, playsAfternoon = st.slotPlays.afternoon,
                        playsEvening = st.slotPlays.evening, playsNight = st.slotPlays.night,
                    )
                })
                statsDao.upsertWeekdayStats(s.weekdayCounts.map { WeekdayStatsEntity(it.key, it.value) })
                statsDao.upsertPlaylistStats(s.playlistPlays.map { PlaylistStatsEntity(it.key, it.value) })
                statsDao.upsertSummary(StatsSummaryEntity(
                    completeSongListens = s.completeListens,
                    firstPlayedSongId = s.firstPlayedSongId ?: -1,
                    firstPlayedDate = s.firstPlayedDate?.replace("-", "")?.toLongOrNull(), // yyyyMMdd
                    shuffleSessionStarts = s.shuffleSessions,
                ))
            }
            applyUserData(plan.userData, ownerPath)
        }
    }

    /** Inside the caller's transaction. */
    private suspend fun applyUserData(u: BackupUserData, pathById: Map<Long, String>) {
        db.ratingDao().upsertAll(u.ratings.mapNotNull { (id, r) -> pathById[id]?.let { SongRatingEntity(id, it, r) } })
        db.songEffectsDao().upsertAll(u.effects.mapNotNull { (id, e) -> pathById[id]?.let { e.toEntity(id, it) } })
        db.cueDao().upsertAll(u.cues.mapNotNull { (id, c) ->
            pathById[id]?.let { SongCueEntity(id, it, c.startMs, c.endMs, BackupUserData.cueSource(c).storage) }
        })
        db.podcastChoiceDao().upsertAll(u.podcasts.mapNotNull { (id, isPodcast) -> pathById[id]?.let { PodcastChoiceEntity(it, isPodcast) } })
        db.dropMarksDao().upsertAll(u.dropMarks.mapNotNull { (id, m) -> pathById[id]?.let { DropMarksEntity(it, m.encode()) } })
        if (u.notes.isNotEmpty()) {
            val rowIds = db.linerNoteDao().getAll().associate { NoteKey(it.songId, it.createdAt) to it.id }
            db.linerNoteDao().upsertAll(u.notes.mapNotNull { (k, n) ->
                pathById[k.songId]?.let { LinerNoteEntity(rowIds[k] ?: 0, k.songId, it, n.positionMs, n.text, k.createdAtMs) }
            })
        }
        val smartDao = db.smartPlaylistDao()
        for ((id, p) in u.smartPlaylists) {
            val position = smartDao.get(id)?.position ?: (smartDao.maxPosition() + 1)
            smartDao.upsert(SmartPlaylistEntity(id, p.name, p.matchAll, p.rulesJson, p.createdAtMs, position))
        }
        if (u.plays.isNotEmpty()) {
            // A play is a fact: one already in the diary is left as it is, never doubled.
            val known = db.playEventDao().getAll().mapTo(HashSet()) { PlayKey(it.songId, it.startedAtMs) }
            db.playEventDao().insertAll(u.plays.entries.filter { it.key !in known }.sortedBy { it.key.startedAtMs }.map { (k, p) ->
                PlayEventEntity(0, k.songId, k.startedAtMs, p.endedAtMs, p.playedMs, p.endPositionMs, p.reason)
            })
        }
    }

    private companion object {
        /** Integer settings stored as DataStore Long keys. */
        val longKeys = setOf(SettingsKeys.DEFAULT_THEME_COLOR.name)
    }
}
