package de.yurtemre.sonora.shared.model

import de.yurtemre.sonora.shared.library.ArtistSplitRules
import de.yurtemre.sonora.shared.library.GenreSplitRules
import de.yurtemre.sonora.shared.net.OnlineFeature

/**
 * Every DataStore setting of SPEC §5.3 with its default (audit/settings §1).
 * Playback-state keys (`last_played_*`) live in `PlaybackStateStore`, not here.
 */
data class AppSettings(
    val themeMode: ThemeModeSetting = ThemeModeSetting.System,
    val themeColorSource: ThemeColorSource = ThemeColorSource.Afterglow,
    val useMaterialYou: Boolean = false,
    val useDynamicTheme: Boolean = true,
    val defaultThemeColor: Long = 0xFFE5573BL,
    val amoledDark: Boolean = false,
    val blurredBackgrounds: Boolean = false,
    val playerBackdrop: PlayerBackdrop = PlayerBackdrop.Tint,
    val nowPlayingStyle: NowPlayingStyle = NowPlayingStyle.Modern,
    val seekbarStyle: SeekbarStyle = SeekbarStyle.Wavy,
    /** Shown secondary Now Playing buttons in order (KMP-only key `np_actions`, per device, not in backups). */
    val nowPlayingActions: List<NowPlayingAction> = NowPlayingActions.default,
    /** Configurable song-row swipe actions (KMP-only, per device, not in backups). */
    val swipeRightAction: SongSwipeAction = SongSwipeAction.PlayNext,
    val swipeLeftAction: SongSwipeAction = SongSwipeAction.AddToQueue,
    /** Extra media notification / lock-screen button when no sleep timer runs (KMP-only, per device, not in backups). */
    val notificationAction: NotificationAction = NotificationAction.Close,
    val preferLocalArtistImages: Boolean = true,
    val showVisualizer: Boolean = false,
    val immersiveMode: Boolean = false,
    val useGreetingTitle: Boolean = false,
    /** Empty = default; the UI shows the localized default name (legacy "User" is treated the same). */
    val userName: String = "",
    val appLocale: AppLocale = AppLocale.System,
    /** 0..3 */
    val defaultStartPage: Int = 0,
    /** Home dashboard is the start view; [defaultStartPage] keeps meaning the 0..3 tab used otherwise. */
    val startOnHome: Boolean = false,
    /** Style, arrangement and look of Home (KMP-only keys `home_*`, per device, not in backups). */
    val home: HomePrefs = HomePrefs(),
    /** Album grid columns set by pinching (2..5), 0 = automatic (KMP-only key `grid_columns`, per device, not in backups). */
    val gridColumns: Int = 0,
    /** Artists tab: 0 = the plain list (default), 2..5 = pinch grid columns (KMP-only key `artist_grid_columns`, per device, not in backups). */
    val artistGridColumns: Int = 0,
    val keepPlayingOnClose: Boolean = false,
    val restoreLastPlayedSong: Boolean = true,
    /** Songs at least this many minutes long resume where they were left; 0 = never (native-only, not in backups). */
    val rememberPositionMinutes: Int = 20,
    val replayGainMode: ReplayGainMode = ReplayGainMode.Off,
    /** Preamp in dB applied with ReplayGain by the gain stage; an output profile may override it (KMP-only, not in backups). */
    val replayGainPreampDb: Double = 0.0,
    /** Play songs with more than 16 bits as floats (KMP-only key `hi_res_output`, per device, not in backups). */
    val hiResOutput: Boolean = false,
    /**
     * Effects saved for a song also play when the queue has effects of its own (KMP-only key `song_effects_override`,
     * per device, not in backups). Off: the effects set for the queue win.
     */
    val songEffectsOverride: Boolean = false,
    val pauseOnDuck: Boolean = false,
    val pauseOnDisconnect: Boolean = true,
    val resumeOnConnect: Boolean = false,
    val bluetoothMfxPatch: Boolean = false,
    val sleepTimerDefaultMinutes: Int = 5,
    val sleepTimerFadeOutSeconds: Int = 10,
    val sleepTimerFinishSong: Boolean = false,
    /** Skip silent passages in songs (native-only, not in backups). */
    val skipSilence: Boolean = false,
    /**
     * Record mode ("Play as record"): pause for a few seconds when Side A ends and the record flips (per device,
     * not in backups). Off by default; the Flip card shows either way.
     */
    val recordFlipPause: Boolean = false,
    /** Weighted shuffle that favours liked, less-skipped songs and spreads artists (KMP-only key, included in backups). */
    val smartShuffle: Boolean = false,
    /** Fade out and in around song changes, in seconds; 0 = off (native-only, not in backups). */
    val fadeBetweenSongsSeconds: Int = 0,
    /**
     * EXPERIMENTAL overlapping crossfade (docs/AUDIO_DESIGN.md section 2, D-86): the next song starts under the fade-out of
     * the current one, using [fadeBetweenSongsSeconds] as the overlap length (needs it above 0). Off by default; per
     * device, native-only, not in backups.
     */
    val overlapCrossfade: Boolean = false,
    /**
     * Jam guest "speaker delay" in ms ([JAM_SPEAKER_DELAY_RANGE_MS], 0 = none): shifts this phone's start time in a Jam
     * to line up a Bluetooth speaker by hand. Per device (native-only, deliberately not in backups).
     */
    val jamSpeakerDelayMs: Int = 0,
    /**
     * Keeps looking for Jams and Device sync senders on the Wi-Fi while the app is open (and the local network is
     * allowed), so their screens list them at once (one switch for both, D-99; the key kept its Jam-era name). Per device (native-only, deliberately not in backups).
     */
    val jamWarmDiscovery: Boolean = true,
    /** Months of play history (`play_events`) kept, one of [PLAY_EVENT_RETENTION_OPTIONS]; 0 = forever (native-only; a restore only ever lengthens it). */
    val playEventRetentionMonths: Int = 12,
    val repeatMode: RepeatMode = RepeatMode.Off,
    val filterTitleFeatures: Boolean = false,
    val filterTitleArtist: Boolean = false,
    val filterTitleVideoTags: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    /** Global "Online features" switch, off by default (per device, not in backups). */
    val onlineFeaturesEnabled: Boolean = false,
    /** Each online feature's own switch (per device, not in backups); see [onlineFeatureEnabled]. */
    val onlineFeatureFlags: Map<OnlineFeature, Boolean> = OnlineFeature.entries.associateWith { it.defaultEnabled },
    /** Batch album lookup (D-118) may run on mobile data too; off = unmetered (Wi-Fi) only. Per device, not in backups. */
    val albumLookupMobileData: Boolean = false,
    val updateChannel: UpdateChannel = UpdateChannel.Stable,
    val songSortBy: SongSort = SongSort.Title,
    val songSortAscending: Boolean = true,
    val albumSortBy: AlbumSort = AlbumSort.Name,
    val albumSortAscending: Boolean = true,
    val artistSortBy: ArtistSort = ArtistSort.Name,
    val artistSortAscending: Boolean = true,
    val playlistSortBy: PlaylistSort = PlaylistSort.Name,
    val playlistSortAscending: Boolean = true,
    val favoritesSortBy: FavoritesSort = FavoritesSort.Date,
    val favoritesSortAscending: Boolean = false,
    val songActivityView: SongActivityView = SongActivityView.All,
    val volume: Double = 1.0,
    val speed: Double = 1.0,
    val pitch: Double = 1.0,
    val mfxPreset: MfxPreset? = null,
    val mfxReverbEnabled: Boolean = false,
    val mfxLofiEnabled: Boolean = false,
    val mfxBassBoostEnabled: Boolean = false,
    val mfxCustomEqEnabled: Boolean = false,
    /** null = unset (`mfx_customEqGains`). */
    val mfxCustomEqGains: List<Double>? = null,
    /** Parametric EQ on (KMP-only key `parametric_eq_enabled`). */
    val parametricEqEnabled: Boolean = false,
    /** Parametric EQ profile as AutoEQ `ParametricEQ.txt` text (KMP-only key `parametric_eq_profile`); null = unset. */
    val parametricEqProfile: String? = null,
    /** Headphone crossfeed strength (KMP-only key `crossfeed_strength`). */
    val crossfeedStrength: CrossfeedStrength = CrossfeedStrength.Off,
    /** Crossfeed only while headphones are connected (KMP-only key `crossfeed_headphones_only`). */
    val crossfeedHeadphonesOnly: Boolean = true,
    /** Headset button double press (KMP-only key `headset_double_press`); Default = next. */
    val headsetDoublePress: HeadsetAction = HeadsetAction.Default,
    /** Headset button triple press (KMP-only key `headset_triple_press`); Default = previous. */
    val headsetTriplePress: HeadsetAction = HeadsetAction.Default,
    val scanFolderPath: String? = null,
    val scanFolderUri: String? = null,
    val lastSyncTimestampMs: Long? = null,
    val lastSyncDurationMs: Long? = null,
    val postponeSyncUntilMs: Long = 0,
    val onboardingCompleted: Boolean = false,
    val colorlessArtworkPaths: Set<String> = emptySet(),
    /** Folders (absolute paths) left out of the library; their songs vanish on the next rescan. */
    val excludedFolders: Set<String> = emptySet(),
    /** Songs shorter than this many seconds stay out of the library; 0 = off. */
    val minTrackLengthSeconds: Int = 0,
    /** Leave out folders that hold a `.nomedia` file (and everything below them). */
    val honourNomedia: Boolean = true,
    /** Analyse songs (moments, waveform, tempo, energy) while charging and idle (KMP-only `scan_loudness`, per device, not in backups). */
    val scanLoudness: Boolean = true,
    /** Measure the loudness (EBU R128) of songs without a ReplayGain tag while charging and idle (KMP-only `measure_loudness`, per device, not in backups). */
    val measureLoudness: Boolean = true,
    /** Write M3U entries relative to the music root (KMP-only key `m3u_relative_paths`, per device, not in backups). */
    val m3uRelativePaths: Boolean = true,
    /** Read `.cue` sheets in the picked SAF folder at sync; their tracks replace the audio file (KMP-only `cue_scan`, per device, not in backups). */
    val cueScan: Boolean = false,
    /** With [cueScan]: keep a CUE album's audio file as one song instead of its tracks (KMP-only `cue_single_file`, per device, not in backups). */
    val cueSingleFile: Boolean = false,
    /** Literals that cut a combined artist tag into artists, applied when grouping (no rescan). */
    val artistDelimiters: Set<String> = ArtistSplitRules.DEFAULT_DELIMITERS,
    /** Artist names never cut by [artistDelimiters], such as `AC/DC`. */
    val artistExceptions: Set<String> = ArtistSplitRules.DEFAULT_EXCEPTIONS,
    /** Split genre tags such as `Rock; Pop` into several genres. */
    val genreSplitEnabled: Boolean = false,
    val genreDelimiters: Set<String> = GenreSplitRules.DEFAULT_DELIMITERS,
    /** Collector's ledger findings the user chose to ignore (finding keys; per device, never synced). */
    val ledgerIgnored: Set<String> = emptySet(),
    val lastUpdateCheckMs: Long = 0,
    val updateRateLimitResetMs: Long = 0,
) {
    val artistSplitRules: ArtistSplitRules get() = ArtistSplitRules(artistDelimiters, artistExceptions)
    val genreSplitRules: GenreSplitRules get() = GenreSplitRules(genreSplitEnabled, genreDelimiters)

    /** The feature's own switch only; see `allowsOnline` for the full gate including the global switch. */
    fun onlineFeatureEnabled(feature: OnlineFeature): Boolean = onlineFeatureFlags[feature] ?: feature.defaultEnabled

    companion object {
        /** Choices for [minTrackLengthSeconds] (0 = off). */
        val MIN_TRACK_LENGTH_OPTIONS = listOf(0, 15, 30, 60)

        /** Choices for [playEventRetentionMonths] (0 = forever). */
        val PLAY_EVENT_RETENTION_OPTIONS = listOf(3, 12, 36, 0)

        /** Allowed [jamSpeakerDelayMs] values. */
        val JAM_SPEAKER_DELAY_RANGE_MS = -500..500

        /** Sleep timer quick presets; also the choices for the default duration. */
        val SLEEP_TIMER_MINUTES_OPTIONS = listOf(5, 10, 15, 20, 30, 60)
        /** Custom sleep timer duration range in minutes. */
        val SLEEP_TIMER_CUSTOM_MINUTES = 1..60
        /** Fade-out choices, shared by settings and the sleep timer sheet. */
        val SLEEP_TIMER_FADE_OPTIONS = listOf(0, 10, 30, 60)

        /** Nearest entry of [options] to [value] (ties pick the smaller); keeps stored values from older versions valid. */
        fun nearestOption(options: List<Int>, value: Int): Int = options.minBy { kotlin.math.abs(it - value) }
    }
}

/** In-app update channel (SPEC §7, D-65). */
enum class UpdateChannel(override val storageName: String) : StorageEnum {
    Stable("stable"), PreRelease("prerelease"), Main("main");

    companion object {
        /** Legacy `"nightly"` values migrate seamlessly to [Main]. */
        fun fromStorage(value: String?): UpdateChannel =
            if (value == "nightly") Main else enumFromStorage(value, Stable)

        /** Migration: absent [channel] + legacy `include_prereleases` = true → [PreRelease]. */
        fun fromStored(channel: String?, legacyIncludePrereleases: Boolean?): UpdateChannel =
            if (channel == null && legacyIncludePrereleases == true) PreRelease else fromStorage(channel)
    }
}
