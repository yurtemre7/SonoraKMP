package de.yurtemre.sonora.shared.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import de.yurtemre.sonora.shared.audio.GainMath
import de.yurtemre.sonora.shared.audio.TransitionFade
import de.yurtemre.sonora.shared.home.Jukebox
import de.yurtemre.sonora.shared.home.WordMix
import de.yurtemre.sonora.shared.library.GridZoom
import de.yurtemre.sonora.shared.model.*
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.queue.ResumeRule
import de.yurtemre.sonora.shared.settings.SettingsKeys as K
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/** DataStore-backed settings (SPEC §5.3, audit/settings §1). Defaults come from [AppSettings]. */
class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    val settings: Flow<AppSettings> = dataStore.data.map(::read).distinctUntilChanged()

    /** Local-only recent search queries (never backed up or synced). */
    val searchHistory: Flow<List<String>> = dataStore.data
        .map { de.yurtemre.sonora.shared.library.SearchHistory.parse(it[K.SEARCH_HISTORY]) }
        .distinctUntilChanged()

    suspend fun addSearchHistory(query: String) = put { prefs ->
        val cur = de.yurtemre.sonora.shared.library.SearchHistory.parse(prefs[K.SEARCH_HISTORY])
        val next = de.yurtemre.sonora.shared.library.SearchHistory.record(cur, query)
        if (next.isEmpty()) prefs.remove(K.SEARCH_HISTORY)
        else prefs[K.SEARCH_HISTORY] = de.yurtemre.sonora.shared.library.SearchHistory.serialize(next)
    }

    suspend fun removeSearchHistory(query: String) = put { prefs ->
        val cur = de.yurtemre.sonora.shared.library.SearchHistory.parse(prefs[K.SEARCH_HISTORY])
        val next = de.yurtemre.sonora.shared.library.SearchHistory.remove(cur, query)
        if (next.isEmpty()) prefs.remove(K.SEARCH_HISTORY)
        else prefs[K.SEARCH_HISTORY] = de.yurtemre.sonora.shared.library.SearchHistory.serialize(next)
    }

    suspend fun clearSearchHistory() = put { it.remove(K.SEARCH_HISTORY) }

    /** File paths hidden from library browsing and shuffle (per device, never deletes files). */
    val hiddenSongPaths: Flow<Set<String>> = dataStore.data
        .map { it[K.HIDDEN_SONG_PATHS].orEmpty() }
        .distinctUntilChanged()

    suspend fun hideSong(filePath: String) = put { prefs ->
        val cur = prefs[K.HIDDEN_SONG_PATHS].orEmpty()
        prefs[K.HIDDEN_SONG_PATHS] = cur + filePath
    }

    suspend fun unhideSong(filePath: String) = put { prefs ->
        val next = prefs[K.HIDDEN_SONG_PATHS].orEmpty() - filePath
        if (next.isEmpty()) prefs.remove(K.HIDDEN_SONG_PATHS) else prefs[K.HIDDEN_SONG_PATHS] = next
    }

    suspend fun unhideAllSongs() = put { it.remove(K.HIDDEN_SONG_PATHS) }

    /** The length from which a file counts as a podcast by itself, in minutes; 0 = none does (see `PodcastRule`). */
    val podcastMinutes: Flow<Int> get() = settings.map { it.rememberPositionMinutes }.distinctUntilChanged()

    /** Files the podcast reminder was put off for. */
    val podcastsPutOff: Flow<Set<String>> = dataStore.data.map { it[K.PODCASTS_PUT_OFF].orEmpty() }.distinctUntilChanged()

    suspend fun setPodcastsPutOff(paths: Set<String>) = put { it[K.PODCASTS_PUT_OFF] = paths }

    /** Local backup reminder interval and last successful export epoch ms (0 = never). */
    val backupReminderState: Flow<Pair<de.yurtemre.sonora.shared.backup.BackupReminderInterval, Long>> = dataStore.data
        .map { p ->
            de.yurtemre.sonora.shared.backup.BackupReminderInterval.fromStorage(p[K.BACKUP_REMINDER_INTERVAL]) to
                (p[K.LAST_BACKUP_MS] ?: 0L)
        }
        .distinctUntilChanged()

    suspend fun setBackupReminderInterval(v: de.yurtemre.sonora.shared.backup.BackupReminderInterval) =
        put { it[K.BACKUP_REMINDER_INTERVAL] = v.storageName }

    suspend fun recordBackupCompleted(nowMs: Long) =
        put { it[K.LAST_BACKUP_MS] = nowMs }

    /** Per-song lyrics sync offset in ms (0 = default; positive = lyrics appear earlier). */
    fun lyricsOffset(filePath: String): Flow<Long> = dataStore.data
        .map { de.yurtemre.sonora.shared.lyrics.LyricsOffset.parseMap(it[K.LYRICS_OFFSETS])[filePath] ?: 0L }
        .distinctUntilChanged()

    suspend fun setLyricsOffset(filePath: String, offsetMs: Long) = put { prefs ->
        val map = de.yurtemre.sonora.shared.lyrics.LyricsOffset.parseMap(prefs[K.LYRICS_OFFSETS]).toMutableMap()
        val clamped = de.yurtemre.sonora.shared.lyrics.LyricsOffset.clamp(offsetMs)
        if (clamped == 0L) map.remove(filePath) else map[filePath] = clamped
        val encoded = de.yurtemre.sonora.shared.lyrics.LyricsOffset.serializeMap(map)
        if (encoded.isEmpty()) prefs.remove(K.LYRICS_OFFSETS) else prefs[K.LYRICS_OFFSETS] = encoded
    }
    // ---- Appearance ----
    suspend fun setThemeMode(v: ThemeModeSetting) = put { it[K.THEME_MODE] = v.storageName }

    /** Writes `theme_color_source` plus the Flutter legacy mirrors (BAK-05, audit/settings §9). */
    suspend fun setThemeColorSource(v: ThemeColorSource) = put {
        it[K.THEME_COLOR_SOURCE] = v.storageName
        val (materialYou, dynamic) = legacyMirror(v)
        it[K.USE_MATERIAL_YOU] = materialYou
        it[K.USE_DYNAMIC_THEME] = dynamic
    }
    suspend fun setDefaultThemeColor(argb: Long) = put { it[K.DEFAULT_THEME_COLOR] = argb }
    suspend fun setAmoledDark(v: Boolean) = put { it[K.AMOLED_DARK] = v }
    suspend fun setBlurredBackgrounds(v: Boolean) = put { it[K.BLURRED_BACKGROUNDS] = v }
    /** Also mirrors "some image backdrop is on" into the legacy `blurred_backgrounds` flag that backups carry. */
    suspend fun setPlayerBackdrop(v: PlayerBackdrop) = put {
        it[K.PLAYER_BACKDROP] = v.storageName
        it[K.BLURRED_BACKGROUNDS] = v != PlayerBackdrop.Tint
    }
    suspend fun setNowPlayingStyle(v: NowPlayingStyle) = put { it[K.NOW_PLAYING_STYLE] = v.storageName }
    suspend fun setSeekbarStyle(v: SeekbarStyle) = put { it[K.SEEKBAR_STYLE] = v.storageName }
    suspend fun setNowPlayingActions(v: List<NowPlayingAction>) = put { it[K.NP_ACTIONS] = NowPlayingActions.serialize(v) }
    suspend fun setSwipeRightAction(v: SongSwipeAction) = put { it[K.SWIPE_RIGHT_ACTION] = v.storageName }
    suspend fun setSwipeLeftAction(v: SongSwipeAction) = put { it[K.SWIPE_LEFT_ACTION] = v.storageName }
    suspend fun setNotificationAction(v: NotificationAction) = put { it[K.NOTIFICATION_ACTION] = v.storageName }
    suspend fun setPreferLocalArtistImages(v: Boolean) = put { it[K.PREFER_LOCAL_ARTIST_IMAGES] = v }
    suspend fun setShowVisualizer(v: Boolean) = put { it[K.SHOW_VISUALIZER] = v }
    suspend fun setImmersiveMode(v: Boolean) = put { it[K.IMMERSIVE_MODE] = v }
    suspend fun setUseGreetingTitle(v: Boolean) = put { it[K.USE_GREETING_TITLE] = v }
    suspend fun setUserName(v: String) = put { it[K.USER_NAME] = v }
    suspend fun setAppLocale(v: AppLocale) = put { it[K.APP_LOCALE] = v.storageName }
    suspend fun setDefaultStartPage(v: Int) = put { it[K.DEFAULT_START_PAGE] = v.coerceIn(0, 3) }

    /** Atomically sets the start view: Home leaves the tab untouched, otherwise Home is off and [page] (0..3) is stored. */
    suspend fun setStartView(home: Boolean, page: Int) = put {
        if (home) {
            it[K.START_ON_HOME] = true
        } else {
            it[K.START_ON_HOME] = false
            it[K.DEFAULT_START_PAGE] = page.coerceIn(0, 3)
        }
    }

    // ---- Home ----
    suspend fun setHomeStyle(v: HomeStyle) = put {
        it[K.HOME_STYLE] = v.storageName
        it[K.HOME_STYLE_OFFER] = HomeStyle.OFFER
    }
    suspend fun setHomeCards(v: List<HomePartState<HomeCard>>) = put { it[K.HOME_CARDS] = HomeParts.serialize(v) }
    suspend fun setHomeCardsLook(v: CardsLook) = put { it[K.HOME_CARDS_LOOK] = v.storageName }
    suspend fun setHomeCardsDaily(v: Boolean) = put { it[K.HOME_CARDS_DAILY] = v }
    suspend fun setHomeShelves(v: List<HomePartState<HomeShelf>>) = put { it[K.HOME_SHELVES] = HomeParts.serialize(v) }
    suspend fun setHomeSentences(v: List<HomePartState<HomeSentence>>) = put { it[K.HOME_SENTENCES] = HomeParts.serialize(v) }
    suspend fun setHomeShelfName(v: String) = put { it[K.HOME_SHELF_NAME] = v.trim() }
    suspend fun setHomeShelfLying(v: Boolean) = put { it[K.HOME_SHELF_LYING] = v }
    suspend fun setHomeSpineWidth(v: SpineWidth) = put { it[K.HOME_SPINE_WIDTH] = v.storageName }
    suspend fun setHomeSpineCoverColours(v: Boolean) = put { it[K.HOME_SPINE_COVER_COLOURS] = v }
    suspend fun setHomePageLarge(v: Boolean) = put { it[K.HOME_PAGE_LARGE] = v }
    suspend fun setHomeDayLater(v: Boolean) = put { it[K.HOME_DAY_LATER] = v }
    suspend fun setHomeJukebox(v: List<String?>) = put { it[K.HOME_JUKEBOX] = Jukebox.serialize(v) }
    suspend fun setHomeJukeboxTwenty(v: Boolean) = put { it[K.HOME_JUKEBOX_TWENTY] = v }
    suspend fun setHomeJukeboxKeys(v: Boolean) = put { it[K.HOME_JUKEBOX_KEYS] = v }
    suspend fun setHomeJukeboxName(v: String) = put { it[K.HOME_JUKEBOX_NAME] = v.trim() }
    suspend fun setHomeWords(v: WordMix.Choice) = put { it[K.HOME_WORDS] = v.serialize() }
    /** Changes the albums on the user's own shelf in one step, so two quick changes cannot undo each other. */
    suspend fun editHandpicked(edit: (List<AlbumRef>) -> List<AlbumRef>) = put {
        it[K.HOME_HANDPICKED] = AlbumRef.serialize(edit(AlbumRef.parse(it[K.HOME_HANDPICKED])).distinctBy(AlbumRef::key))
    }

    suspend fun setGridColumns(v: Int) = put { it[K.GRID_COLUMNS] = GridZoom.normalize(v) }

    suspend fun setArtistGridColumns(v: Int) = put { it[K.ARTIST_GRID_COLUMNS] = GridZoom.normalizeListOrGrid(v) }

    // ---- Playback ----
    suspend fun setKeepPlayingOnClose(v: Boolean) = put { it[K.KEEP_PLAYING_ON_CLOSE] = v }
    suspend fun setRestoreLastPlayedSong(v: Boolean) = put { it[K.RESTORE_LAST_PLAYED_SONG] = v }
    suspend fun setReplayGainMode(v: ReplayGainMode) = put { it[K.REPLAY_GAIN_MODE] = v.storageName }
    suspend fun setReplayGainPreampDb(v: Double) = put { it[K.REPLAY_GAIN_PREAMP_DB] = GainMath.normalizePreampDb(v) }
    suspend fun setPauseOnDuck(v: Boolean) = put { it[K.PAUSE_ON_DUCK] = v }
    suspend fun setPauseOnDisconnect(v: Boolean) = put { it[K.PAUSE_ON_DISCONNECT] = v }
    suspend fun setResumeOnConnect(v: Boolean) = put { it[K.RESUME_ON_CONNECT] = v }
    suspend fun setBluetoothMfxPatch(v: Boolean) = put { it[K.MFX_BLUETOOTH_PATCH] = v }
    suspend fun setSleepTimerDefaultMinutes(v: Int) = put { it[K.SLEEP_TIMER_DEFAULT_MINUTES] = v }
    suspend fun setSleepTimerFadeOutSeconds(v: Int) = put { it[K.SLEEP_TIMER_FADE_OUT_SECONDS] = v }
    suspend fun setSleepTimerFinishSong(v: Boolean) = put { it[K.SLEEP_TIMER_FINISH_SONG] = v }
    suspend fun setHiResOutput(v: Boolean) = put { it[K.HI_RES_OUTPUT] = v }
    suspend fun setSongEffectsOverride(v: Boolean) = put { it[K.SONG_EFFECTS_OVERRIDE] = v }
    suspend fun setSkipSilence(v: Boolean) = put { it[K.SKIP_SILENCE] = v }
    suspend fun setRecordFlipPause(v: Boolean) = put { it[K.RECORD_FLIP_PAUSE] = v }
    suspend fun setSmartShuffle(v: Boolean) = put { it[K.SMART_SHUFFLE] = v }
    suspend fun setFadeBetweenSongsSeconds(v: Int) = put { it[K.FADE_BETWEEN_SONGS_SECONDS] = v }
    suspend fun setOverlapCrossfade(v: Boolean) = put { it[K.OVERLAP_CROSSFADE] = v }
    suspend fun setJamWarmDiscovery(v: Boolean) = put { it[K.JAM_WARM_DISCOVERY] = v }
    suspend fun setJamSpeakerDelayMs(v: Int) =
        put { it[K.JAM_SPEAKER_DELAY_MS] = v.coerceIn(AppSettings.JAM_SPEAKER_DELAY_RANGE_MS) }
    suspend fun setPlayEventRetentionMonths(v: Int) =
        put { it[K.PLAY_EVENT_RETENTION_MONTHS] = if (v in AppSettings.PLAY_EVENT_RETENTION_OPTIONS) v else 12 }
    suspend fun setRememberPositionMinutes(v: Int) = put {
        it[K.REMEMBER_POSITION_MINUTES] = if (v in ResumeRule.THRESHOLD_OPTIONS) v else ResumeRule.DEFAULT_THRESHOLD_MINUTES
    }
    suspend fun setRepeatMode(v: RepeatMode) = put { it[K.REPEAT_MODE] = v.storageName }
    suspend fun setVolume(v: Double) = put { it[K.VOLUME] = v }
    /**
     * Changes the effects of the queue in one step, on top of every change asked for before, and returns the result.
     * The identity just reads them.
     */
    suspend fun updateEffects(change: (SongEffects) -> SongEffects): SongEffects {
        var after = SongEffects()
        put { p ->
            val before = SongEffects.of(read(p))
            after = change(before)
            if (after == before) return@put
            p[K.SPEED] = after.speed
            p[K.PITCH] = after.pitch
            after.preset.let { if (it == null) p.remove(K.MFX_PRESET_NAME) else p[K.MFX_PRESET_NAME] = it.storageName }
            p[K.MFX_BASS_BOOST_ENABLED] = after.bassBoost
            p[K.MFX_REVERB_ENABLED] = after.warmth
            p[K.MFX_LOFI_ENABLED] = after.loFi
            p[K.MFX_CUSTOM_EQ_ENABLED] = after.customEq
            after.customEqGains.let { if (it == null) p.remove(K.MFX_CUSTOM_EQ_GAINS) else p[K.MFX_CUSTOM_EQ_GAINS] = json.encodeToString(it) }
        }
        return after
    }

    suspend fun setSpeed(v: Double) = put { it[K.SPEED] = v }
    suspend fun setPitch(v: Double) = put { it[K.PITCH] = v }
    suspend fun setMfxPreset(v: MfxPreset?) = put {
        if (v == null) it.remove(K.MFX_PRESET_NAME) else it[K.MFX_PRESET_NAME] = v.storageName
    }
    suspend fun setMfxReverbEnabled(v: Boolean) = put { it[K.MFX_REVERB_ENABLED] = v }
    suspend fun setMfxLofiEnabled(v: Boolean) = put { it[K.MFX_LOFI_ENABLED] = v }
    suspend fun setMfxBassBoostEnabled(v: Boolean) = put { it[K.MFX_BASS_BOOST_ENABLED] = v }
    suspend fun setMfxCustomEqEnabled(v: Boolean) = put { it[K.MFX_CUSTOM_EQ_ENABLED] = v }
    suspend fun setMfxCustomEqGains(v: List<Double>?) = put {
        if (v == null) it.remove(K.MFX_CUSTOM_EQ_GAINS) else it[K.MFX_CUSTOM_EQ_GAINS] = json.encodeToString(v)
    }
    suspend fun setParametricEqEnabled(v: Boolean) = put { it[K.PARAMETRIC_EQ_ENABLED] = v }
    /** Stores the profile as AutoEQ text (null clears it). */
    suspend fun setParametricEqProfile(v: String?) = put {
        if (v == null) it.remove(K.PARAMETRIC_EQ_PROFILE) else it[K.PARAMETRIC_EQ_PROFILE] = v
    }
    suspend fun setCrossfeedStrength(v: CrossfeedStrength) = put { it[K.CROSSFEED_STRENGTH] = v.storageName }
    suspend fun setCrossfeedHeadphonesOnly(v: Boolean) = put { it[K.CROSSFEED_HEADPHONES_ONLY] = v }
    suspend fun setHeadsetDoublePress(v: HeadsetAction) = put { it[K.HEADSET_DOUBLE_PRESS] = v.storageName }
    suspend fun setHeadsetTriplePress(v: HeadsetAction) = put { it[K.HEADSET_TRIPLE_PRESS] = v.storageName }

    // ---- Library / display ----
    suspend fun setFilterTitleFeatures(v: Boolean) = put { it[K.FILTER_TITLE_FEATURES] = v }
    suspend fun setFilterTitleArtist(v: Boolean) = put { it[K.FILTER_TITLE_ARTIST] = v }
    suspend fun setFilterTitleVideoTags(v: Boolean) = put { it[K.FILTER_TITLE_VIDEO_TAGS] = v }
    suspend fun setSongSort(by: SongSort, ascending: Boolean) = put {
        it[K.SONG_SORT_BY] = by.storageName; it[K.SONG_SORT_ASCENDING] = ascending
    }
    suspend fun setAlbumSort(by: AlbumSort, ascending: Boolean) = put {
        it[K.ALBUM_SORT_BY] = by.storageName; it[K.ALBUM_SORT_ASCENDING] = ascending
    }
    suspend fun setArtistSort(by: ArtistSort, ascending: Boolean) = put {
        it[K.ARTIST_SORT_BY] = by.storageName; it[K.ARTIST_SORT_ASCENDING] = ascending
    }
    suspend fun setPlaylistSort(by: PlaylistSort, ascending: Boolean) = put {
        it[K.PLAYLIST_SORT_BY] = by.storageName; it[K.PLAYLIST_SORT_ASCENDING] = ascending
    }
    suspend fun setFavoritesSort(by: FavoritesSort, ascending: Boolean) = put {
        it[K.FAVORITES_SORT_BY] = by.storageName; it[K.FAVORITES_SORT_ASCENDING] = ascending
    }
    suspend fun setSongActivityView(v: SongActivityView) = put { it[K.SONG_ACTIVITY_VIEW] = v.storageName }
    suspend fun addColorlessArtworkPath(path: String) = put {
        it[K.COLORLESS_ARTWORK_PATHS] = (it[K.COLORLESS_ARTWORK_PATHS] ?: emptySet()) + path
    }

    // ---- Sync / onboarding / updates ----
    suspend fun addExcludedFolder(path: String) = put { it[K.EXCLUDED_FOLDERS] = (it[K.EXCLUDED_FOLDERS] ?: emptySet()) + path }
    suspend fun removeExcludedFolder(path: String) = put {
        val left = (it[K.EXCLUDED_FOLDERS] ?: emptySet()) - path
        if (left.isEmpty()) it.remove(K.EXCLUDED_FOLDERS) else it[K.EXCLUDED_FOLDERS] = left
    }
    suspend fun setMinTrackLengthSeconds(v: Int) = put { it[K.MIN_TRACK_LENGTH_SECONDS] = v.coerceAtLeast(0) }
    suspend fun setHonourNomedia(v: Boolean) = put { it[K.HONOUR_NOMEDIA] = v }
    suspend fun setScanLoudness(v: Boolean) = put {
        // Until the loudness has a choice of its own it follows this one: keep it where it is.
        if (it[K.MEASURE_LOUDNESS] == null) it[K.MEASURE_LOUDNESS] = it[K.SCAN_LOUDNESS] ?: true
        it[K.SCAN_LOUDNESS] = v
    }
    suspend fun setMeasureLoudness(v: Boolean) = put { it[K.MEASURE_LOUDNESS] = v }
    suspend fun setM3uRelativePaths(v: Boolean) = put { it[K.M3U_RELATIVE_PATHS] = v }
    suspend fun setCueScan(v: Boolean) = put { it[K.CUE_SCAN] = v }
    suspend fun setCueSingleFile(v: Boolean) = put { it[K.CUE_SINGLE_FILE] = v }

    /** The folder an exported M3U is assumed to be saved in (the music root) when relative paths are on, else null. */
    suspend fun m3uExportBase(): String? = settings.first().let { if (it.m3uRelativePaths) it.scanFolderPath else null }
    suspend fun setArtistDelimiters(v: Set<String>) = put { it[K.ARTIST_DELIMITERS] = v }
    suspend fun setArtistExceptions(v: Set<String>) = put { it[K.ARTIST_EXCEPTIONS] = v }
    suspend fun setGenreSplitEnabled(v: Boolean) = put { it[K.GENRE_SPLIT_ENABLED] = v }
    suspend fun setGenreDelimiters(v: Set<String>) = put { it[K.GENRE_DELIMITERS] = v }
    suspend fun addLedgerIgnored(key: String) = put { it[K.LEDGER_IGNORED] = (it[K.LEDGER_IGNORED] ?: emptySet()) + key }
    suspend fun clearLedgerIgnored() = put { it.remove(K.LEDGER_IGNORED) }
    suspend fun resetArtistSplitting() = put {
        it.remove(K.ARTIST_DELIMITERS)
        it.remove(K.ARTIST_EXCEPTIONS)
    }
    suspend fun setScanFolder(path: String?, uri: String?) = put {
        if (path == null) it.remove(K.SCAN_FOLDER_PATH) else it[K.SCAN_FOLDER_PATH] = path
        if (uri == null) it.remove(K.SCAN_FOLDER_URI) else it[K.SCAN_FOLDER_URI] = uri
    }
    /** LIB-04: records a successful sync and clears `postpone_sync_until`. */
    suspend fun recordSync(timestampMs: Long, durationMs: Long) = put {
        it[K.LAST_SYNC_TIMESTAMP] = timestampMs
        it[K.LAST_SYNC_DURATION_MS] = durationMs
        it[K.POSTPONE_SYNC_UNTIL] = 0L
    }
    suspend fun syncedIndexToken(): String? = dataStore.data.first()[K.SYNCED_INDEX_TOKEN]
    suspend fun setSyncedIndexToken(v: String) = put { it[K.SYNCED_INDEX_TOKEN] = v }
    /** LIB-32: the covers, lyrics marks and artist images of the last scan are through. */
    suspend fun libraryEnriched(): Boolean = dataStore.data.first()[K.LIBRARY_ENRICHED] ?: false
    suspend fun setLibraryEnriched(v: Boolean) = put { it[K.LIBRARY_ENRICHED] = v }
    suspend fun setPostponeSyncUntil(ms: Long) = put { it[K.POSTPONE_SYNC_UNTIL] = ms }
    suspend fun setOnboardingCompleted(v: Boolean) = put { it[K.ONBOARDING_COMPLETED] = v }
    suspend fun setAutoCheckUpdates(v: Boolean) = put { it[K.AUTO_CHECK_UPDATES] = v }
    suspend fun setOnlineFeaturesEnabled(v: Boolean) = put { it[K.ONLINE_FEATURES_ENABLED] = v }
    suspend fun setOnlineFeatureEnabled(feature: OnlineFeature, v: Boolean) = put { it[K.onlineFeature(feature)] = v }
    suspend fun setAlbumLookupMobileData(v: Boolean) = put { it[K.ALBUM_LOOKUP_MOBILE_DATA] = v }
    suspend fun setUpdateChannel(v: UpdateChannel) = put { it[K.UPDATE_CHANNEL] = v.storageName; it.remove(K.INCLUDE_PRERELEASES) }
    suspend fun setLastUpdateCheckMs(v: Long) = put { it[K.LAST_UPDATE_CHECK_MS] = v }
    suspend fun setUpdateRateLimitResetMs(v: Long) = put { it[K.UPDATE_RATE_LIMIT_RESET_MS] = v }

    /** Raw access for backup export/restore (BAK-01/04). */
    suspend fun edit(block: (MutablePreferences) -> Unit) = put(block)

    private suspend fun put(block: (MutablePreferences) -> Unit) {
        dataStore.edit { block(it) }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** (use_material_you, use_dynamic_theme) Flutter mirror; built-in themes have no Flutter equivalent → custom. */
        fun legacyMirror(source: ThemeColorSource): Pair<Boolean, Boolean> = when (source) {
            ThemeColorSource.System -> true to false
            ThemeColorSource.AlbumArt -> false to true
            else -> false to false
        }

        /** Flutter derivation (audit/settings §9): materialYou → System, else dynamic → AlbumArt, else Custom. */
        fun fromLegacy(useMaterialYou: Boolean, useDynamicTheme: Boolean): ThemeColorSource = when {
            useMaterialYou -> ThemeColorSource.System
            useDynamicTheme -> ThemeColorSource.AlbumArt
            else -> ThemeColorSource.Custom
        }

        private fun readHome(p: Preferences): HomePrefs {
            val d = HomePrefs()
            fun <T : HomePart> parts(key: Preferences.Key<String>, all: List<T>) =
                p[key]?.let { HomeParts.parse(it, all) } ?: HomeParts.fromLegacy(p[K.HOME_LAYOUT], all)
            return HomePrefs(
                style = HomeStyle.entries.firstOrNull { it.storageName == p[K.HOME_STYLE] },
                answeredOffer = p[K.HOME_STYLE_OFFER] ?: d.answeredOffer,
                // The first Home had these cards too, so its order and what was hidden there go on as they were.
                cards = HomeParts.parse(p[K.HOME_CARDS] ?: p[K.HOME_LAYOUT], HomeCard.entries),
                cardsLook = CardsLook.fromStorage(p[K.HOME_CARDS_LOOK]),
                cardsDaily = p[K.HOME_CARDS_DAILY] ?: d.cardsDaily,
                shelves = parts(K.HOME_SHELVES, HomeShelf.entries),
                sentences = parts(K.HOME_SENTENCES, HomeSentence.entries),
                shelfName = p[K.HOME_SHELF_NAME] ?: d.shelfName,
                shelfLying = p[K.HOME_SHELF_LYING] ?: d.shelfLying,
                spineWidth = SpineWidth.fromStorage(p[K.HOME_SPINE_WIDTH]),
                spineCoverColours = p[K.HOME_SPINE_COVER_COLOURS] ?: d.spineCoverColours,
                pageLarge = p[K.HOME_PAGE_LARGE] ?: d.pageLarge,
                handpicked = AlbumRef.parse(p[K.HOME_HANDPICKED]),
                words = WordMix.Choice.parse(p[K.HOME_WORDS]),
                dayLater = p[K.HOME_DAY_LATER] ?: d.dayLater,
                jukebox = Jukebox.parse(p[K.HOME_JUKEBOX]),
                jukeboxTwenty = p[K.HOME_JUKEBOX_TWENTY] ?: d.jukeboxTwenty,
                jukeboxKeys = p[K.HOME_JUKEBOX_KEYS] ?: d.jukeboxKeys,
                jukeboxName = p[K.HOME_JUKEBOX_NAME] ?: d.jukeboxName,
            )
        }

        fun read(p: Preferences): AppSettings {
            val d = AppSettings()
            val colorSource = p[K.THEME_COLOR_SOURCE]?.let(ThemeColorSource::fromStorage)
                ?: if (p[K.USE_MATERIAL_YOU] != null || p[K.USE_DYNAMIC_THEME] != null) {
                    fromLegacy(p[K.USE_MATERIAL_YOU] ?: false, p[K.USE_DYNAMIC_THEME] ?: true)
                } else d.themeColorSource
            return AppSettings(
                themeMode = ThemeModeSetting.fromStorage(p[K.THEME_MODE]),
                themeColorSource = colorSource,
                useMaterialYou = p[K.USE_MATERIAL_YOU] ?: d.useMaterialYou,
                useDynamicTheme = p[K.USE_DYNAMIC_THEME] ?: d.useDynamicTheme,
                defaultThemeColor = p[K.DEFAULT_THEME_COLOR] ?: d.defaultThemeColor,
                amoledDark = p[K.AMOLED_DARK] ?: d.amoledDark,
                blurredBackgrounds = p[K.BLURRED_BACKGROUNDS] ?: d.blurredBackgrounds,
                playerBackdrop = PlayerBackdrop.fromStorage(p[K.PLAYER_BACKDROP], p[K.BLURRED_BACKGROUNDS] ?: d.blurredBackgrounds),
                nowPlayingStyle = NowPlayingStyle.fromStorage(p[K.NOW_PLAYING_STYLE]),
                seekbarStyle = SeekbarStyle.fromStorage(p[K.SEEKBAR_STYLE]),
                nowPlayingActions = NowPlayingActions.parse(p[K.NP_ACTIONS]),
                swipeRightAction = SongSwipeAction.fromStorage(p[K.SWIPE_RIGHT_ACTION], d.swipeRightAction),
                swipeLeftAction = SongSwipeAction.fromStorage(p[K.SWIPE_LEFT_ACTION], d.swipeLeftAction),
                notificationAction = NotificationAction.fromStorage(p[K.NOTIFICATION_ACTION]),
                preferLocalArtistImages = p[K.PREFER_LOCAL_ARTIST_IMAGES] ?: d.preferLocalArtistImages,
                showVisualizer = p[K.SHOW_VISUALIZER] ?: d.showVisualizer,
                immersiveMode = p[K.IMMERSIVE_MODE] ?: d.immersiveMode,
                useGreetingTitle = p[K.USE_GREETING_TITLE] ?: d.useGreetingTitle,
                userName = p[K.USER_NAME] ?: d.userName,
                appLocale = AppLocale.fromStorage(p[K.APP_LOCALE]),
                defaultStartPage = (p[K.DEFAULT_START_PAGE] ?: d.defaultStartPage).coerceIn(0, 3),
                startOnHome = p[K.START_ON_HOME] ?: d.startOnHome,
                home = readHome(p),
                gridColumns = GridZoom.normalize(p[K.GRID_COLUMNS]),
                artistGridColumns = GridZoom.normalizeListOrGrid(p[K.ARTIST_GRID_COLUMNS]),
                keepPlayingOnClose = p[K.KEEP_PLAYING_ON_CLOSE] ?: d.keepPlayingOnClose,
                restoreLastPlayedSong = p[K.RESTORE_LAST_PLAYED_SONG] ?: d.restoreLastPlayedSong,
                replayGainMode = ReplayGainMode.fromStorage(p[K.REPLAY_GAIN_MODE]),
                replayGainPreampDb = p[K.REPLAY_GAIN_PREAMP_DB]?.let(GainMath::normalizePreampDb) ?: d.replayGainPreampDb,
                pauseOnDuck = p[K.PAUSE_ON_DUCK] ?: d.pauseOnDuck,
                pauseOnDisconnect = p[K.PAUSE_ON_DISCONNECT] ?: d.pauseOnDisconnect,
                resumeOnConnect = p[K.RESUME_ON_CONNECT] ?: d.resumeOnConnect,
                bluetoothMfxPatch = p[K.MFX_BLUETOOTH_PATCH] ?: d.bluetoothMfxPatch,
                // Snapped to the offered choices: values from older versions or backups (e.g. 25/45 min) stay usable.
                sleepTimerDefaultMinutes = p[K.SLEEP_TIMER_DEFAULT_MINUTES]
                    ?.let { AppSettings.nearestOption(AppSettings.SLEEP_TIMER_MINUTES_OPTIONS, it) } ?: d.sleepTimerDefaultMinutes,
                sleepTimerFadeOutSeconds = p[K.SLEEP_TIMER_FADE_OUT_SECONDS]
                    ?.let { AppSettings.nearestOption(AppSettings.SLEEP_TIMER_FADE_OPTIONS, it) } ?: d.sleepTimerFadeOutSeconds,
                sleepTimerFinishSong = p[K.SLEEP_TIMER_FINISH_SONG] ?: d.sleepTimerFinishSong,
                hiResOutput = p[K.HI_RES_OUTPUT] ?: d.hiResOutput,
                songEffectsOverride = p[K.SONG_EFFECTS_OVERRIDE] ?: d.songEffectsOverride,
                skipSilence = p[K.SKIP_SILENCE] ?: d.skipSilence,
                recordFlipPause = p[K.RECORD_FLIP_PAUSE] ?: d.recordFlipPause,
                smartShuffle = p[K.SMART_SHUFFLE] ?: d.smartShuffle,
                overlapCrossfade = p[K.OVERLAP_CROSSFADE] ?: d.overlapCrossfade,
                fadeBetweenSongsSeconds = p[K.FADE_BETWEEN_SONGS_SECONDS]
                    ?.let { AppSettings.nearestOption(TransitionFade.OPTIONS_SECONDS, it) } ?: d.fadeBetweenSongsSeconds,
                jamWarmDiscovery = p[K.JAM_WARM_DISCOVERY] ?: d.jamWarmDiscovery,
                jamSpeakerDelayMs = (p[K.JAM_SPEAKER_DELAY_MS] ?: d.jamSpeakerDelayMs)
                    .coerceIn(AppSettings.JAM_SPEAKER_DELAY_RANGE_MS),
                playEventRetentionMonths = p[K.PLAY_EVENT_RETENTION_MONTHS]
                    ?.takeIf { it in AppSettings.PLAY_EVENT_RETENTION_OPTIONS } ?: d.playEventRetentionMonths,
                rememberPositionMinutes = p[K.REMEMBER_POSITION_MINUTES]
                    ?.takeIf { it in ResumeRule.THRESHOLD_OPTIONS } ?: d.rememberPositionMinutes,
                repeatMode = RepeatMode.fromStorage(p[K.REPEAT_MODE]),
                filterTitleFeatures = p[K.FILTER_TITLE_FEATURES] ?: d.filterTitleFeatures,
                filterTitleArtist = p[K.FILTER_TITLE_ARTIST] ?: d.filterTitleArtist,
                filterTitleVideoTags = p[K.FILTER_TITLE_VIDEO_TAGS] ?: d.filterTitleVideoTags,
                autoCheckUpdates = p[K.AUTO_CHECK_UPDATES] ?: d.autoCheckUpdates,
                onlineFeaturesEnabled = p[K.ONLINE_FEATURES_ENABLED] ?: d.onlineFeaturesEnabled,
                onlineFeatureFlags = OnlineFeature.entries.associateWith { p[K.onlineFeature(it)] ?: it.defaultEnabled },
                albumLookupMobileData = p[K.ALBUM_LOOKUP_MOBILE_DATA] ?: d.albumLookupMobileData,
                updateChannel = UpdateChannel.fromStored(p[K.UPDATE_CHANNEL], p[K.INCLUDE_PRERELEASES]),
                songSortBy = SongSort.fromStorage(p[K.SONG_SORT_BY]),
                songSortAscending = p[K.SONG_SORT_ASCENDING] ?: d.songSortAscending,
                albumSortBy = AlbumSort.fromStorage(p[K.ALBUM_SORT_BY]),
                albumSortAscending = p[K.ALBUM_SORT_ASCENDING] ?: d.albumSortAscending,
                artistSortBy = ArtistSort.fromStorage(p[K.ARTIST_SORT_BY]),
                artistSortAscending = p[K.ARTIST_SORT_ASCENDING] ?: d.artistSortAscending,
                playlistSortBy = PlaylistSort.fromStorage(p[K.PLAYLIST_SORT_BY]),
                playlistSortAscending = p[K.PLAYLIST_SORT_ASCENDING] ?: d.playlistSortAscending,
                favoritesSortBy = FavoritesSort.fromStorage(p[K.FAVORITES_SORT_BY]),
                favoritesSortAscending = p[K.FAVORITES_SORT_ASCENDING] ?: d.favoritesSortAscending,
                songActivityView = SongActivityView.fromStorage(p[K.SONG_ACTIVITY_VIEW]),
                volume = p[K.VOLUME] ?: d.volume,
                speed = p[K.SPEED] ?: d.speed,
                pitch = p[K.PITCH] ?: d.pitch,
                mfxPreset = MfxPreset.fromStorage(p[K.MFX_PRESET_NAME]),
                mfxReverbEnabled = p[K.MFX_REVERB_ENABLED] ?: d.mfxReverbEnabled,
                mfxLofiEnabled = p[K.MFX_LOFI_ENABLED] ?: d.mfxLofiEnabled,
                mfxBassBoostEnabled = p[K.MFX_BASS_BOOST_ENABLED] ?: d.mfxBassBoostEnabled,
                mfxCustomEqEnabled = p[K.MFX_CUSTOM_EQ_ENABLED] ?: d.mfxCustomEqEnabled,
                mfxCustomEqGains = p[K.MFX_CUSTOM_EQ_GAINS]?.let {
                    runCatching { json.decodeFromString<List<Double>>(it) }.getOrNull()
                },
                parametricEqEnabled = p[K.PARAMETRIC_EQ_ENABLED] ?: d.parametricEqEnabled,
                parametricEqProfile = p[K.PARAMETRIC_EQ_PROFILE],
                crossfeedStrength = CrossfeedStrength.fromStorage(p[K.CROSSFEED_STRENGTH]),
                crossfeedHeadphonesOnly = p[K.CROSSFEED_HEADPHONES_ONLY] ?: d.crossfeedHeadphonesOnly,
                headsetDoublePress = HeadsetAction.fromStorage(p[K.HEADSET_DOUBLE_PRESS]),
                headsetTriplePress = HeadsetAction.fromStorage(p[K.HEADSET_TRIPLE_PRESS]),
                scanFolderPath = p[K.SCAN_FOLDER_PATH],
                scanFolderUri = p[K.SCAN_FOLDER_URI],
                lastSyncTimestampMs = p[K.LAST_SYNC_TIMESTAMP],
                lastSyncDurationMs = p[K.LAST_SYNC_DURATION_MS],
                postponeSyncUntilMs = p[K.POSTPONE_SYNC_UNTIL] ?: d.postponeSyncUntilMs,
                onboardingCompleted = p[K.ONBOARDING_COMPLETED] ?: d.onboardingCompleted,
                colorlessArtworkPaths = p[K.COLORLESS_ARTWORK_PATHS] ?: d.colorlessArtworkPaths,
                excludedFolders = p[K.EXCLUDED_FOLDERS] ?: d.excludedFolders,
                ledgerIgnored = p[K.LEDGER_IGNORED] ?: d.ledgerIgnored,
                minTrackLengthSeconds = (p[K.MIN_TRACK_LENGTH_SECONDS] ?: d.minTrackLengthSeconds).coerceAtLeast(0),
                honourNomedia = p[K.HONOUR_NOMEDIA] ?: d.honourNomedia,
                scanLoudness = p[K.SCAN_LOUDNESS] ?: d.scanLoudness,
                // One switch was for both before (D-175): who had turned it off gets neither.
                measureLoudness = p[K.MEASURE_LOUDNESS] ?: p[K.SCAN_LOUDNESS] ?: d.measureLoudness,
                m3uRelativePaths = p[K.M3U_RELATIVE_PATHS] ?: d.m3uRelativePaths,
                cueScan = p[K.CUE_SCAN] ?: d.cueScan,
                cueSingleFile = p[K.CUE_SINGLE_FILE] ?: d.cueSingleFile,
                artistDelimiters = p[K.ARTIST_DELIMITERS] ?: d.artistDelimiters,
                artistExceptions = p[K.ARTIST_EXCEPTIONS] ?: d.artistExceptions,
                genreSplitEnabled = p[K.GENRE_SPLIT_ENABLED] ?: d.genreSplitEnabled,
                genreDelimiters = p[K.GENRE_DELIMITERS] ?: d.genreDelimiters,
                lastUpdateCheckMs = p[K.LAST_UPDATE_CHECK_MS] ?: d.lastUpdateCheckMs,
                updateRateLimitResetMs = p[K.UPDATE_RATE_LIMIT_RESET_MS] ?: d.updateRateLimitResetMs,
            )
        }
    }
}
