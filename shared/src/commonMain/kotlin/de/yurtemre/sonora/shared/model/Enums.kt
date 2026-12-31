package de.yurtemre.sonora.shared.model

/** Stats activity view on the songs tab (audit/data §1, `song_activity_view`). */
enum class SongActivityView(override val storageName: String) : StorageEnum {
    All("all"), RecentlyPlayed("recentlyPlayed"), MostPlayed("mostPlayed"), LeastPlayed("leastPlayed");

    companion object {
        fun fromStorage(value: String?): SongActivityView = enumFromStorage(value, All)
    }
}

/** Repeat mode (audit/playback). */
enum class RepeatMode(override val storageName: String) : StorageEnum {
    Off("off"), All("all"), One("one");

    companion object {
        fun fromStorage(value: String?): RepeatMode = enumFromStorage(value, Off)
    }
}

/** Now-playing layout (audit/settings §1, `now_playing_style`). */
enum class NowPlayingStyle(override val storageName: String) : StorageEnum {
    Modern("modern"), Vinyl("vinyl"), Minimalist("minimalist"), Poster("poster"), Cinema("cinema"), Gallery("gallery"),
    Magazine("magazine"), Spotlight("spotlight"), SplitTone("split_tone"), Polaroid("polaroid");

    companion object {
        fun fromStorage(value: String?): NowPlayingStyle = enumFromStorage(value, Modern)
    }
}

/**
 * Now Playing backdrop (KMP-only key `player_backdrop`, per device, not in backups). [fromStorage] maps the legacy
 * `blurred_backgrounds` switch: no stored value and the switch on means [Blur], otherwise [Tint]. The removed `poster`
 * backdrop (the Poster player style does it better) reads as [Blur], the closest look.
 */
enum class PlayerBackdrop(override val storageName: String) : StorageEnum {
    Tint("tint"), Blur("blur"), Mesh("mesh"), Aurora("aurora"), Duotone("duotone");

    companion object {
        fun fromStorage(value: String?, legacyBlur: Boolean): PlayerBackdrop =
            entries.firstOrNull { it.storageName == value } ?: if (legacyBlur || value == "poster") Blur else Tint
    }
}

/** Seek bar look on Now Playing (KMP-only key `seekbar_style`, per device, not in backups). */
enum class SeekbarStyle(override val storageName: String) : StorageEnum {
    /** The animated M3 Expressive wave while playing (flat when paused or dragged). */
    Wavy("wavy"),
    /** Always a straight line; nothing is animated. */
    Flat("flat"),
    /** The loudness and bass of the song itself, from the background analysis (D-167); flat until it was analysed. */
    Waveform("waveform");

    companion object {
        fun fromStorage(value: String?): SeekbarStyle = enumFromStorage(value, Wavy)
    }
}

/** Theme color source (SPEC §5.3 new key `theme_color_source`; legacy mirrors in audit/settings §9). */
enum class ThemeColorSource(override val storageName: String) : StorageEnum {
    Afterglow("afterglow"), Greenery("greenery"), Sakura("sakura"), Lagoon("lagoon"), Ultraviolet("ultraviolet"),
    Cassette("cassette"), Glacier("glacier"), Merlot("merlot"), Mono("mono"), System("system"), AlbumArt("album_art"), Custom("custom");

    companion object {
        fun fromStorage(value: String?): ThemeColorSource = enumFromStorage(value, Afterglow)
    }
}

/** Theme brightness mode (`theme_mode`). */
enum class ThemeModeSetting(override val storageName: String) : StorageEnum {
    System("system"), Light("light"), Dark("dark");

    companion object {
        fun fromStorage(value: String?): ThemeModeSetting = enumFromStorage(value, System)
    }
}

/** App language (`app_locale`). */
enum class AppLocale(override val storageName: String) : StorageEnum {
    System("system"), English("en"), Japanese("ja"), Turkish("tr");

    companion object {
        fun fromStorage(value: String?): AppLocale = enumFromStorage(value, System)
    }
}

/** Songs tab sort (audit/ui sort table). */
enum class SongSort(override val storageName: String) : StorageEnum {
    Title("title"), Artist("artist"), Duration("duration"), Recent("recent"), Plays("plays");

    companion object {
        fun fromStorage(value: String?): SongSort = enumFromStorage(value, Title)
    }
}

enum class AlbumSort(override val storageName: String) : StorageEnum {
    Name("name"), Artist("artist"), Tracks("tracks"), Recent("recent"), Colour("colour");

    companion object {
        fun fromStorage(value: String?): AlbumSort = enumFromStorage(value, Name)
    }
}

enum class ArtistSort(override val storageName: String) : StorageEnum {
    Name("name"), Albums("albums"), Songs("songs");

    companion object {
        fun fromStorage(value: String?): ArtistSort = enumFromStorage(value, Name)
    }
}

enum class PlaylistSort(override val storageName: String) : StorageEnum {
    Name("name"), Songs("songs");

    companion object {
        fun fromStorage(value: String?): PlaylistSort = enumFromStorage(value, Name)
    }
}

enum class FavoritesSort(override val storageName: String) : StorageEnum {
    Name("name"), Duration("duration"), Date("date");

    companion object {
        fun fromStorage(value: String?): FavoritesSort = enumFromStorage(value, Date)
    }
}
