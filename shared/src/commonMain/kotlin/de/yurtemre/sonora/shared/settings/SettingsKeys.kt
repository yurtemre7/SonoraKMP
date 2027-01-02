package de.yurtemre.sonora.shared.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import de.yurtemre.sonora.shared.net.OnlineFeature

/** Every DataStore key of SPEC §5.3 (file `sonora_settings`), names identical to Flutter where they exist. */
object SettingsKeys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val THEME_COLOR_SOURCE = stringPreferencesKey("theme_color_source")
    /** Legacy mirror (BAK-05); written on every color-source change. */
    val USE_MATERIAL_YOU = booleanPreferencesKey("use_material_you")
    /** Legacy mirror (BAK-05); written on every color-source change. */
    val USE_DYNAMIC_THEME = booleanPreferencesKey("use_dynamic_theme")
    val DEFAULT_THEME_COLOR = longPreferencesKey("default_theme_color")
    val AMOLED_DARK = booleanPreferencesKey("amoled_dark")
    val BLURRED_BACKGROUNDS = booleanPreferencesKey("blurred_backgrounds")
    val PLAYER_BACKDROP = stringPreferencesKey("player_backdrop")
    val NOW_PLAYING_STYLE = stringPreferencesKey("now_playing_style")
    /** KMP-only, per device (not in backups): `wavy` or `flat`. */
    val SEEKBAR_STYLE = stringPreferencesKey("seekbar_style")
    /** KMP-only, per device (not in backups): comma list of the shown Now Playing actions, see `NowPlayingActions`. */
    val NP_ACTIONS = stringPreferencesKey("np_actions")
    /** KMP-only, per device (not in backups): configurable song-row swipe actions, see `SongSwipeAction`. */
    val SWIPE_RIGHT_ACTION = stringPreferencesKey("swipe_right_action")
    val SWIPE_LEFT_ACTION = stringPreferencesKey("swipe_left_action")
    /** KMP-only, per device (not in backups): extra media notification action, see `NotificationAction`. */
    val NOTIFICATION_ACTION = stringPreferencesKey("notification_action")
    /** KMP-only, per device (not in backups): newline-separated recent search queries. */
    val SEARCH_HISTORY = stringPreferencesKey("search_history")
    /** KMP-only: file paths hidden from library browsing & shuffle. In backups by song (`hiddenSongs`, BAK-07), not as a setting. */
    val HIDDEN_SONG_PATHS = stringSetPreferencesKey("hidden_song_paths")
    /** Paths of the files the podcast reminder was put off for ("Later"). Not in backups. */
    val PODCASTS_PUT_OFF = stringSetPreferencesKey("podcasts_put_off")
    /** KMP-only, per device (not in backups): local backup reminder interval & last export time. */
    val BACKUP_REMINDER_INTERVAL = stringPreferencesKey("backup_reminder_interval")
    val LAST_BACKUP_MS = longPreferencesKey("last_backup_ms")
    /** KMP-only, per device (not in backups): tab-separated `filePath\toffsetMs` per-song lyrics sync offsets. */
    val LYRICS_OFFSETS = stringPreferencesKey("lyrics_offsets")
    val PREFER_LOCAL_ARTIST_IMAGES = booleanPreferencesKey("prefer_local_artist_images")
    val SHOW_VISUALIZER = booleanPreferencesKey("show_visualizer")
    val IMMERSIVE_MODE = booleanPreferencesKey("immersive_mode")
    val USE_GREETING_TITLE = booleanPreferencesKey("use_greeting_title")
    val USER_NAME = stringPreferencesKey("user_name")
    val APP_LOCALE = stringPreferencesKey("app_locale")
    val DEFAULT_START_PAGE = intPreferencesKey("default_start_page")
    val START_ON_HOME = booleanPreferencesKey("start_on_home")
    /** The single Home of earlier versions: read for what was hidden on it, never written (see `HomeParts.fromLegacy`). */
    val HOME_LAYOUT = stringPreferencesKey("home_layout")
    /** KMP-only, per device (not in backups), like every `home_*` key below. */
    val HOME_STYLE = stringPreferencesKey("home_style")
    val HOME_STYLE_OFFER = intPreferencesKey("home_style_offer")
    val HOME_CARDS = stringPreferencesKey("home_cards")
    val HOME_CARDS_LOOK = stringPreferencesKey("home_cards_look")
    val HOME_CARDS_DAILY = booleanPreferencesKey("home_cards_daily")
    val HOME_SHELVES = stringPreferencesKey("home_shelves")
    val HOME_SENTENCES = stringPreferencesKey("home_sentences")
    val HOME_SHELF_NAME = stringPreferencesKey("home_shelf_name")
    val HOME_SHELF_LYING = booleanPreferencesKey("home_shelf_lying")
    val HOME_SPINE_WIDTH = stringPreferencesKey("home_spine_width")
    val HOME_SPINE_COVER_COLOURS = booleanPreferencesKey("home_spine_cover_colours")
    val HOME_PAGE_LARGE = booleanPreferencesKey("home_page_large")
    val HOME_HANDPICKED = stringPreferencesKey("home_handpicked")
    val HOME_WORDS = stringPreferencesKey("home_words")
    val HOME_DAY_LATER = booleanPreferencesKey("home_day_later")
    val HOME_JUKEBOX = stringPreferencesKey("home_jukebox")
    val HOME_JUKEBOX_TWENTY = booleanPreferencesKey("home_jukebox_twenty")
    val HOME_JUKEBOX_KEYS = booleanPreferencesKey("home_jukebox_keys")
    val HOME_JUKEBOX_NAME = stringPreferencesKey("home_jukebox_name")
    /** KMP-only, per device (not in backups): album grid columns 2..5, 0 = automatic. */
    val GRID_COLUMNS = intPreferencesKey("grid_columns")
    val ARTIST_GRID_COLUMNS = intPreferencesKey("artist_grid_columns")
    val KEEP_PLAYING_ON_CLOSE = booleanPreferencesKey("keep_playing_on_close")
    val RESTORE_LAST_PLAYED_SONG = booleanPreferencesKey("restore_last_played_song")
    val REPLAY_GAIN_MODE = stringPreferencesKey("replay_gain_mode")
    /** KMP-only, per device (not in backups): user preamp of the gain stage in dB (-12..+12, 0.5 steps); absent = 0. */
    val REPLAY_GAIN_PREAMP_DB = doublePreferencesKey("replay_gain_preamp_db")
    val HI_RES_OUTPUT = booleanPreferencesKey("hi_res_output")
    val SONG_EFFECTS_OVERRIDE = booleanPreferencesKey("song_effects_override")
    val PAUSE_ON_DUCK = booleanPreferencesKey("pause_on_duck")
    val PAUSE_ON_DISCONNECT = booleanPreferencesKey("pause_on_disconnect")
    val RESUME_ON_CONNECT = booleanPreferencesKey("resume_on_connect")
    val MFX_BLUETOOTH_PATCH = booleanPreferencesKey("mfx_bluetoothMfxPatch")
    val SLEEP_TIMER_DEFAULT_MINUTES = intPreferencesKey("sleep_timer_default_minutes")
    val SLEEP_TIMER_FADE_OUT_SECONDS = intPreferencesKey("sleep_timer_fade_out_seconds")
    val SLEEP_TIMER_FINISH_SONG = booleanPreferencesKey("sleep_timer_finish_song")
    /** Native-only. */
    val SKIP_SILENCE = booleanPreferencesKey("skip_silence")
    /** Native-only and per device: never in backups. */
    val RECORD_FLIP_PAUSE = booleanPreferencesKey("record_flip_pause")
    val SMART_SHUFFLE = booleanPreferencesKey("smart_shuffle")
    /** Native-only and per device (not in backups): minutes a song must last to be resumed where it was left; 0 = never. */
    val REMEMBER_POSITION_MINUTES = intPreferencesKey("remember_position_minutes")
    /** Native-only (in backups; a restore only ever lengthens it): months of `play_events` kept, 0 = forever. */
    val PLAY_EVENT_RETENTION_MONTHS = intPreferencesKey("play_event_retention_months")
    /** Native-only. */
    val FADE_BETWEEN_SONGS_SECONDS = intPreferencesKey("fade_between_songs_seconds")
    val OVERLAP_CROSSFADE = booleanPreferencesKey("overlap_crossfade")
    /** Native-only and per device: never in backups (see `SettingsWhitelist`). */
    val JAM_SPEAKER_DELAY_MS = intPreferencesKey("jam_speaker_delay_ms")
    val JAM_WARM_DISCOVERY = booleanPreferencesKey("jam_warm_discovery")
    /** Native-only: persisted repeat mode (`off`/`all`/`one`). */
    val REPEAT_MODE = stringPreferencesKey("repeat_mode")
    val FILTER_TITLE_FEATURES = booleanPreferencesKey("filter_title_features")
    val FILTER_TITLE_ARTIST = booleanPreferencesKey("filter_title_artist")
    val FILTER_TITLE_VIDEO_TAGS = booleanPreferencesKey("filter_title_video_tags")
    val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
    val UPDATE_CHANNEL = stringPreferencesKey("update_channel")

    /**
     * Global "Online features" switch (ROADMAP §3.2), default off. Per device and deliberately NOT in backups or Device
     * sync (see `SettingsWhitelist`): restoring a backup must never switch network access on.
     */
    val ONLINE_FEATURES_ENABLED = booleanPreferencesKey("online_features_enabled")

    /**
     * A feature's own switch. [OnlineFeature.UpdateCheck] keeps its existing [AUTO_CHECK_UPDATES] key; every other
     * feature gets `online_feature_<name>`. Same backup rule as [ONLINE_FEATURES_ENABLED].
     */
    fun onlineFeature(feature: OnlineFeature) =
        if (feature == OnlineFeature.UpdateCheck) AUTO_CHECK_UPDATES
        else booleanPreferencesKey("online_feature_${feature.storageName}")

    /** Batch album lookup may use mobile data (D-118). An online setting: like [ONLINE_FEATURES_ENABLED], not in backups. */
    val ALBUM_LOOKUP_MOBILE_DATA = booleanPreferencesKey("album_lookup_mobile_data")

    /** Legacy (≤ 1.28) boolean; read only to migrate to [UPDATE_CHANNEL]. */
    val INCLUDE_PRERELEASES = booleanPreferencesKey("include_prereleases")
    val SONG_SORT_BY = stringPreferencesKey("song_sort_by")
    val SONG_SORT_ASCENDING = booleanPreferencesKey("song_sort_ascending")
    val ALBUM_SORT_BY = stringPreferencesKey("album_sort_by")
    val ALBUM_SORT_ASCENDING = booleanPreferencesKey("album_sort_ascending")
    val ARTIST_SORT_BY = stringPreferencesKey("artist_sort_by")
    val ARTIST_SORT_ASCENDING = booleanPreferencesKey("artist_sort_ascending")
    val PLAYLIST_SORT_BY = stringPreferencesKey("playlist_sort_by")
    val PLAYLIST_SORT_ASCENDING = booleanPreferencesKey("playlist_sort_ascending")
    val FAVORITES_SORT_BY = stringPreferencesKey("favorites_sort_by")
    val FAVORITES_SORT_ASCENDING = booleanPreferencesKey("favorites_sort_ascending")
    val SONG_ACTIVITY_VIEW = stringPreferencesKey("song_activity_view")
    val VOLUME = doublePreferencesKey("volume")
    val SPEED = doublePreferencesKey("speed")
    val PITCH = doublePreferencesKey("pitch")
    val MFX_PRESET_NAME = stringPreferencesKey("mfx_preset_name")
    val MFX_REVERB_ENABLED = booleanPreferencesKey("mfx_isReverbEnabled")
    val MFX_LOFI_ENABLED = booleanPreferencesKey("mfx_isLofiEnabled")
    val MFX_BASS_BOOST_ENABLED = booleanPreferencesKey("mfx_isBassBoostEnabled")
    val MFX_CUSTOM_EQ_ENABLED = booleanPreferencesKey("mfx_isCustomEqEnabled")
    /** JSON array of doubles. */
    val MFX_CUSTOM_EQ_GAINS = stringPreferencesKey("mfx_customEqGains")
    /** KMP-only (no Flutter equivalent): parametric EQ switch. */
    val PARAMETRIC_EQ_ENABLED = booleanPreferencesKey("parametric_eq_enabled")
    /** KMP-only: parametric EQ profile as AutoEQ `ParametricEQ.txt` text. */
    val PARAMETRIC_EQ_PROFILE = stringPreferencesKey("parametric_eq_profile")
    /** KMP-only: headphone crossfeed strength (off/low/medium/high). */
    val CROSSFEED_STRENGTH = stringPreferencesKey("crossfeed_strength")
    /** KMP-only: apply crossfeed only while headphones are the audio output. */
    val CROSSFEED_HEADPHONES_ONLY = booleanPreferencesKey("crossfeed_headphones_only")
    /** KMP-only: headset button double and triple press actions. */
    val HEADSET_DOUBLE_PRESS = stringPreferencesKey("headset_double_press")
    val HEADSET_TRIPLE_PRESS = stringPreferencesKey("headset_triple_press")
    /** KMP-only, per device (not in backups): JSON of per-output sound profiles and known outputs. */
    val OUTPUT_PROFILES = stringPreferencesKey("output_profiles")

    // Playback state (PLAY-24, audit/playback §11) — accessed via PlaybackStateStore.
    val LAST_PLAYED_SONG_ID = longPreferencesKey("last_played_song_id")
    /** Comma-separated song ids. */
    val LAST_PLAYED_QUEUE_IDS = stringPreferencesKey("last_played_queue_ids")
    /** Comma-separated song ids. */
    val LAST_PLAYED_ORIGINAL_QUEUE_IDS = stringPreferencesKey("last_played_original_queue_ids")
    val LAST_PLAYED_POSITION_MS = longPreferencesKey("last_played_position_ms")
    val LAST_PLAYED_IS_SHUFFLED = booleanPreferencesKey("last_played_is_shuffled")
    val LAST_PLAYED_INDEX = intPreferencesKey("last_played_index")

    /** JSON `{weekStartMs, songPaths[]}` — accessed via WeeklyMixStore. */
    val WEEKLY_MIX = stringPreferencesKey("weekly_mix")

    val SCAN_FOLDER_PATH = stringPreferencesKey("scan_folder_path")
    val SCAN_FOLDER_URI = stringPreferencesKey("scan_folder_uri")
    val LAST_SYNC_TIMESTAMP = longPreferencesKey("last_sync_timestamp")
    val SYNCED_INDEX_TOKEN = stringPreferencesKey("synced_index_token")
    val LIBRARY_ENRICHED = booleanPreferencesKey("library_enriched")
    val LAST_SYNC_DURATION_MS = longPreferencesKey("last_sync_duration_ms")
    val POSTPONE_SYNC_UNTIL = longPreferencesKey("postpone_sync_until")
    val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    /** Library exclusions (per device, never in backups): folder paths, minimum length in seconds, `.nomedia` switch. */
    val EXCLUDED_FOLDERS = stringSetPreferencesKey("excluded_folders")
    val MIN_TRACK_LENGTH_SECONDS = intPreferencesKey("min_track_length_seconds")
    val HONOUR_NOMEDIA = booleanPreferencesKey("honour_nomedia")
    /** KMP-only, per device (not in backups): the song analysis runs by itself; named when it only measured loudness. Absent = on. */
    val SCAN_LOUDNESS = booleanPreferencesKey("scan_loudness")
    /** KMP-only, per device (not in backups): loudness of untagged songs; absent = as [SCAN_LOUDNESS]. */
    val MEASURE_LOUDNESS = booleanPreferencesKey("measure_loudness")
    /** KMP-only, per device (not in backups): relative paths in M3U export. */
    val M3U_RELATIVE_PATHS = booleanPreferencesKey("m3u_relative_paths")
    /** KMP-only, per device (not in backups): CUE sheet discovery and virtual tracks (off by default). */
    val CUE_SCAN = booleanPreferencesKey("cue_scan")
    val CUE_SINGLE_FILE = booleanPreferencesKey("cue_single_file")
    /** Artist and genre splitting rules (KMP-only, not in backups). An absent key means the built-in defaults. */
    val ARTIST_DELIMITERS = stringSetPreferencesKey("artist_delimiters")
    val ARTIST_EXCEPTIONS = stringSetPreferencesKey("artist_exceptions")
    val GENRE_SPLIT_ENABLED = booleanPreferencesKey("genre_split_enabled")
    val GENRE_DELIMITERS = stringSetPreferencesKey("genre_delimiters")
    /** Collector's ledger: finding keys the user ignored (per device, not synced). */
    val LEDGER_IGNORED = stringSetPreferencesKey("ledger_ignored")
    val COLORLESS_ARTWORK_PATHS = stringSetPreferencesKey("colorless_artwork_paths")
    val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
    val UPDATE_RATE_LIMIT_RESET_MS = longPreferencesKey("update_rate_limit_reset_ms")
}
