package de.yurtemre.sonora.shared.backup

import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot

/** Current device state the planner reads (nothing is written while planning). */
data class RestoreState(
    val library: List<Song>,
    val playlists: List<Playlist>,
    val favoriteAlbums: Map<String, Long>,
    val favoriteArtists: Map<String, Long>,
    /** Stored KMP settings (see [SettingsWhitelist]); only consulted for keys the plan touches. */
    val settings: Map<String, SettingValue>,
    /** Keyed by library song ids. */
    val userData: BackupUserData = BackupUserData(),
    /** Songs of this device's playlists whose files are not there now (path to id): deleted for the moment, or on a card that is out. */
    val awaySongs: Map<String, Long> = emptyMap(),
)

/** Summary counts of a restore (BAK-06). */
data class RestoreCounts(
    val playlistsRestored: Int,
    /** Backup favorite songs that matched the library. */
    val favoriteSongsRestored: Int,
    /** Favorite album + artist entries in the backup. */
    val favoriteAlbumsAndArtistsRestored: Int,
    val unmatchedSongs: Int,
    val settingsRestored: Int,
    val statsRestored: Boolean,
    val localeChanged: Boolean,
)

/** Everything a restore writes; null / empty fields mean "leave as is" (BAK-04). */
data class RestorePlan(
    val idMap: Map<Long, Long>,
    /** Stored KMP key → value to write. */
    val settingWrites: Map<String, SettingValue>,
    /** Stored KMP keys to remove. */
    val settingRemovals: Set<String>,
    val favoriteAlbums: Map<String, Long>?,
    val favoriteArtists: Map<String, Long>?,
    /** Full new playlist list, or null when playlists are untouched. */
    val playlists: List<Playlist>?,
    /** Library songs to newly mark favorite: id → favorite date. Never un-favorites. */
    val newFavoriteSongs: Map<Long, Long>,
    /** Replaces the stats entirely when non-null. */
    val stats: StatsSnapshot?,
    val counts: RestoreCounts,
    /** Ratings, smart playlists, cues, notes, offsets, hidden songs and diary rows to add or update (library ids). */
    val userData: BackupUserData = BackupUserData(),
) {
    val isNoOp: Boolean
        get() = settingWrites.isEmpty() && settingRemovals.isEmpty() && favoriteAlbums == null &&
            favoriteArtists == null && playlists == null && newFavoriteSongs.isEmpty() && stats == null && userData.isEmpty
}

/** Pure restore planner (BAK-04, Flutter `BackupService._restore` plan phase, audit/data §12.5). */
object RestorePlanner {
    /**
     * @param requireMatches when false (device sync, DSYNC-05) an empty library or a backup none of whose songs
     *   match is planned like any partial match instead of throwing [BackupError.LibraryEmpty] /
     *   [BackupError.NoMatchingSongs].
     * @param lastReceived for device sync, see [BackupUserData.changesFor]; keyed by library song ids. Null = a restore.
     * @param samePhone see [SongMatcher.match].
     */
    fun plan(doc: BackupDocument, state: RestoreState, nowMs: Long, requireMatches: Boolean = true, lastReceived: BackupUserData? = null, samePhone: Boolean = true): RestorePlan {
        val library = state.library
        if (requireMatches && library.isEmpty()) throw BackupError.LibraryEmpty()
        val idMap = SongMatcher.match(doc.songs.values, library, samePhone)
        val referenced = doc.referencedSongIds
        if (requireMatches && referenced.isNotEmpty() && referenced.none { it in idMap }) throw BackupError.NoMatchingSongs()
        val unmatched = referenced.count { it !in idMap }

        // Settings: overwrite; drop effect keys absent from a present settings section.
        val writes = SettingsWhitelist.fromBackup(doc.settings)
            .filter { (key, value) -> key != SettingsWhitelist.PLAY_EVENT_RETENTION || keepsDiaryLonger(value, state.settings[key]) }
        val removals = if (doc.hasSettings) {
            SettingsWhitelist.removedWhenAbsent.filter { it !in writes && it in state.settings }.toSet()
        } else emptySet()
        val localeChanged = writes[SettingsWhitelist.APP_LOCALE]
            ?.let { it != (state.settings[SettingsWhitelist.APP_LOCALE] ?: SettingValue.Str("system")) } ?: false

        // Favorite albums / artists: {...backup, ...current}; existing entries keep their dates.
        fun mergeGroups(backup: Map<String, Long>?, current: Map<String, Long>): Map<String, Long>? {
            if (backup == null) return null
            val merged = LinkedHashMap(backup).apply { putAll(current) }
            return merged.takeIf { it != current }
        }
        val groupsRestored = (doc.favoriteAlbums?.size ?: 0) + (doc.favoriteArtists?.size ?: 0)

        // Playlists: merge by id, backup wins, existing cover kept, new ones appended.
        var playlistsAfter: List<Playlist>? = null
        var playlistsRestored = 0
        val backupPlaylists = doc.playlists
        if (!backupPlaylists.isNullOrEmpty()) {
            val after = state.playlists.toMutableList()
            // A song that is only away keeps its place, so it is back in the playlist when its file returns.
            val awayMap = doc.songs.values.filter { it.id !in idMap }.mapNotNull { s -> state.awaySongs[s.path]?.let { s.id to it } }.toMap()
            val indexById = HashMap<String, Int>().apply { after.forEachIndexed { i, p -> put(p.id, i) } }
            for (b in backupPlaylists) {
                val existing = indexById[b.id]
                val restored = Playlist(
                    id = b.id, name = b.name, songIds = remapIds(b.songIds, idMap + awayMap),
                    coverPath = existing?.let { after[it].coverPath }, description = b.description,
                )
                if (existing == null) { indexById[b.id] = after.size; after.add(restored) } else after[existing] = restored
                playlistsRestored++
            }
            playlistsAfter = after.takeIf { it != state.playlists }
        }

        // Favorite songs: union, backup date (or now) for newly favorited songs.
        val favoriteDates = LinkedHashMap<Long, Long?>()
        doc.favoriteSongs?.forEach { (id, date) -> idMap[id]?.let { favoriteDates[it] = date } }
        val newFavorites = library.filter { !it.isFavorite && it.id in favoriteDates }
            .associate { it.id to (favoriteDates[it.id] ?: nowMs) }

        val stats = doc.stats?.remap(idMap)?.toSnapshot()

        return RestorePlan(
            idMap = idMap,
            settingWrites = writes,
            settingRemovals = removals,
            favoriteAlbums = mergeGroups(doc.favoriteAlbums, state.favoriteAlbums),
            favoriteArtists = mergeGroups(doc.favoriteArtists, state.favoriteArtists),
            playlists = playlistsAfter,
            newFavoriteSongs = newFavorites,
            stats = stats,
            counts = RestoreCounts(
                playlistsRestored = playlistsRestored,
                favoriteSongsRestored = favoriteDates.size,
                favoriteAlbumsAndArtistsRestored = groupsRestored,
                unmatchedSongs = unmatched,
                settingsRestored = doc.settings.size,
                statsRestored = stats != null,
                localeChanged = localeChanged,
            ),
            userData = doc.userData.remap(idMap::get).changesFor(state.userData, lastReceived),
        )
    }

    /** A shorter diary retention is never taken over: the next start would delete plays this device still has. */
    private fun keepsDiaryLonger(new: SettingValue, current: SettingValue?): Boolean {
        fun months(v: SettingValue?) = (v as? SettingValue.Int)?.value?.toInt()?.takeIf { it in AppSettings.PLAY_EVENT_RETENTION_OPTIONS }
        fun length(months: Int) = if (months == 0) Int.MAX_VALUE else months
        val offered = months(new) ?: return false
        return length(offered) > length(months(current) ?: AppSettings().playEventRetentionMonths)
    }

    /** Remaps in order, dropping unmatched ids. A song the user put in twice stays in twice (matches are one-to-one). */
    internal fun remapIds(ids: List<Long>, idMap: Map<Long, Long>): List<Long> = ids.mapNotNull { idMap[it] }
}
