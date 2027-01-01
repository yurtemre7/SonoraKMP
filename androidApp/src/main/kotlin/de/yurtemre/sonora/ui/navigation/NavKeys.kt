package de.yurtemre.sonora.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Library tabs; index matches the `default_start_page` setting (0..3). */
@Serializable
enum class LibraryTab { Songs, Albums, Artists, Playlists;
    companion object {
        fun fromStartPage(index: Int): LibraryTab = entries.getOrElse(index) { Songs }
    }
}

/** Navigation 3 destinations (SPEC §6). Now Playing is an overlay, not a key; the gate is outside the back stack. */
/** The library root: one destination; the selected tab is state inside it, not navigation. */
@Serializable data object Library : NavKey
@Serializable data class Album(val name: String, val artist: String) : NavKey
@Serializable data class Artist(val name: String) : NavKey
@Serializable data class Playlist(val id: String) : NavKey
@Serializable data object Favorites : NavKey
/** Library > Folders: [path] is a folder of the song tree; empty means the folder that holds all the music. */
@Serializable data class Folders(val path: String = "") : NavKey
@Serializable data object GenresAndDecades : NavKey
@Serializable data object RecentlyPlayed : NavKey
/** The long files the library leaves out. */
@Serializable data object Podcasts : NavKey
/** Recommended for you: the full list behind the Home row. */
@Serializable data object Recommended : NavKey
/** Jump back in: every recently played album. */
@Serializable data object JumpBack : NavKey
/** A built-in smart list; [kind] is a `SmartListKind.key`. */
@Serializable data class SmartList(val kind: String) : NavKey
/** A user-defined rule-based playlist; [id] is `SmartPlaylist.id`. */
@Serializable data class SmartRuleList(val id: String) : NavKey
/** The weekly mix: an auto-generated, weekly-refreshing song list. */
@Serializable data object WeeklyMix : NavKey
@Serializable data object Stats : NavKey
@Serializable data object Diary : NavKey
@Serializable data object YearInReview : NavKey
/** Collector's ledger: read-only library health report. */
@Serializable data object Ledger : NavKey
/** Collector's ledger opened directly to the Duplicates section. */
@Serializable data object LedgerDuplicates : NavKey
@Serializable data object Settings : NavKey
@Serializable data object SettingsAppearance : NavKey
@Serializable data object SettingsNowPlaying : NavKey
@Serializable data object SettingsHomeLayout : NavKey
@Serializable data object SettingsPlayback : NavKey
@Serializable data object SettingsPrivacy : NavKey
@Serializable data object SettingsBackup : NavKey
@Serializable data object SettingsDeviceSync : NavKey
/** Device sync opened for sending one playlist as a mixtape (D-102); the sleeve texts travel in the key. */
@Serializable data class DeviceSyncMixtape(val playlistId: String, val title: String, val note: String, val from: String) : NavKey
@Serializable data object SettingsInfo : NavKey
/** Settings topics (SET-01, DESIGN §6c): each is one tap from the Settings root. */
@Serializable data object SettingsLibrary : NavKey
/** Titles, artists and genres. */
@Serializable data object SettingsNames : NavKey
@Serializable data object SettingsLyrics : NavKey
/** Cleanup and files. */
@Serializable data object SettingsCleanup : NavKey
/** Cleanup and files > Recently deleted: the app trash of songs deleted from Folders (30 days). */
@Serializable data object SettingsTrash : NavKey
@Serializable data object SettingsFileAccess : NavKey
/** Cleanup and files > Look up albums online: the batch album lookup (D-118). */
@Serializable data object SettingsAlbumLookup : NavKey
/** Cleanup and files > Suggested cue points: review skip-based start suggestions with a before/after preview (D-122). */
@Serializable data object SettingsCueSuggestions : NavKey
/** The batch album lookup's review list: one row per album, Apply / Skip / Other release. */
@Serializable data object AlbumLookupReview : NavKey
@Serializable data object SettingsSound : NavKey
/** Song analysis: progress, go on, try again, start over (D-171). */
@Serializable data object SettingsAnalysis : NavKey
@Serializable data object SettingsOutputProfiles : NavKey
@Serializable data object SettingsEqualizer : NavKey
@Serializable data object SettingsHeadphones : NavKey
/** Sleep timer and alarm. */
@Serializable data object SettingsTimers : NavKey
@Serializable data object SettingsBattery : NavKey
/** Sleep timer and alarm > Wake-up alarm: the alarm list and editor. */
@Serializable data object SettingsAlarm : NavKey
@Serializable data object SettingsGeneral : NavKey
@Serializable data object SettingsConnect : NavKey
@Serializable data object SettingsData : NavKey
@Serializable data object SettingsUpdates : NavKey
@Serializable data object SettingsOnline : NavKey
/**
 * The Jam screens. [join] opens the join form; [host] starts hosting once with these guest permissions (the caller
 * already played the queue to share).
 */
@Serializable data class Jam(
    val join: Boolean = false,
    val host: Boolean = false,
    val guestsCanAdd: Boolean = true,
    val guestsCanControl: Boolean = false,
    val allowGuestFetch: Boolean = false,
    val songEffects: Boolean = true,
) : NavKey {
    companion object {
        fun hosting(settings: de.yurtemre.sonora.shared.jam.JamSettings) =
            Jam(
                host = true,
                guestsCanAdd = settings.guestsCanAdd,
                guestsCanControl = settings.guestsCanControl,
                allowGuestFetch = settings.allowGuestFetch,
                songEffects = settings.songEffects,
            )
    }
}
@Serializable data object Changelog : NavKey
@Serializable data object Licenses : NavKey
@Serializable data object Diagnostics : NavKey
@Serializable data object DebugCaches : NavKey
@Serializable data object DrivingMode : NavKey

/** Album key for [song], matching what `AlbumGrouper.find` resolves (album artist, else first parsed artist). */
fun albumKeyOf(song: de.yurtemre.sonora.shared.model.Song): Album =
    Album(de.yurtemre.sonora.shared.library.Placeholders.albumKey(song.album), de.yurtemre.sonora.shared.library.AlbumGrouper.albumArtistOf(song))

/** Artist key for [song]: its primary parsed artist, as `ArtistGrouper.find` expects. */
fun artistKeyOf(song: de.yurtemre.sonora.shared.model.Song): Artist =
    Artist(de.yurtemre.sonora.shared.library.ArtistParser.parse(song.artist).first())

/** Opens [key] on top; a quick second tap on the way there opens nothing more. */
internal fun MutableList<NavKey>.open(key: NavKey) {
    if (lastOrNull() != key) add(key)
}
