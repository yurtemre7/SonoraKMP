package de.yurtemre.sonora.ui.screens.home.dashboard.shelf

import android.content.res.Resources
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.home.ShelfRecord
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.library.TimeOfDayMix
import de.yurtemre.sonora.shared.model.HomePrefs
import de.yurtemre.sonora.shared.model.HomeShelf
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SpineWidth
import de.yurtemre.sonora.ui.navigation.Album
import de.yurtemre.sonora.ui.navigation.Favorites
import de.yurtemre.sonora.ui.navigation.Playlist
import de.yurtemre.sonora.ui.navigation.Recommended
import de.yurtemre.sonora.ui.navigation.WeeklyMix
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeUi

/** One spine: an album ([record] set), or on the Mixes shelf a list of songs. */
@Immutable
internal class ShelfItem(
    val key: String,
    val title: String,
    /** The artist, or how many songs a list has. */
    val subtitle: String,
    val songs: List<Song>,
    val durationMs: Long,
    val plays: Int,
    val seed: Int?,
    val record: ShelfRecord?,
    /** The screen with all its songs; null when there is none. */
    val opens: NavKey?,
    val playlistId: String? = null,
)

/** The shelves to show in the user's order; one that is switched off or empty is left out. */
internal fun shelvesOf(home: HomeUi, weekly: List<Song>, prefs: HomePrefs, res: Resources): List<Pair<HomeShelf, List<ShelfItem>>> =
    prefs.shelves.filter { it.visible }.mapNotNull { (shelf, _) ->
        val items = if (shelf == HomeShelf.Mixes) mixes(home, weekly, res) else home.shelves[shelf].orEmpty().map { it.toItem(res) }
        if (items.isEmpty()) null else shelf to items
    }

internal fun ShelfRecord.toItem(res: Resources) = ShelfItem(
    key = key,
    title = album.name.takeIf { isKnown } ?: res.getString(R.string.unknown_album),
    subtitle = album.artist.takeUnless { Placeholders.isUnknownArtist(it) } ?: res.getString(R.string.unknown_artist),
    songs = album.songs, durationMs = durationMs, plays = plays, seed = seed, record = this,
    opens = Album(album.name, album.artist),
)

internal fun mixes(home: HomeUi, weekly: List<Song>, res: Resources): List<ShelfItem> = buildList {
    fun mix(key: String, title: String, songs: List<Song>, opens: NavKey?, playlistId: String? = null) {
        if (songs.isEmpty()) return
        add(
            ShelfItem(
                key, title, res.getQuantityString(R.plurals.song_count, songs.size, songs.size), songs,
                songs.sumOf { it.durationMs.coerceAtLeast(0) }, 0, null, null, opens, playlistId,
            ),
        )
    }
    mix("time", res.getString(home.slot.mixName), home.timeMix, null)
    mix("weekly", res.getString(R.string.weekly_mix_title), weekly, WeeklyMix)
    mix("favorites", res.getString(R.string.home_action_favorites), home.favorites, Favorites)
    mix("recommended", res.getString(R.string.home_recommended), home.recommended, Recommended)
    mix("dust_off", res.getString(R.string.home_dust_off), home.dustOff, null)
    home.playlists.forEach { mix("playlist:${it.id}", it.name, it.songs, Playlist(it.id), it.id) }
}

internal val TimeOfDayMix.Slot.mixName: Int get() = when (this) {
    TimeOfDayMix.Slot.Morning -> R.string.home_mix_morning
    TimeOfDayMix.Slot.Afternoon -> R.string.home_mix_afternoon
    TimeOfDayMix.Slot.Evening -> R.string.home_mix_evening
    TimeOfDayMix.Slot.Night -> R.string.home_mix_night
}

private const val MIN_WIDTH = 48f
private const val MAX_WIDTH = 64f
/** A shelf with few records spreads them out, up to this. */
private const val MAX_SPREAD = 88f

/** How wide each spine is; a handful of records fills [room] when it can. */
internal fun spineWidths(items: List<ShelfItem>, by: SpineWidth, room: Dp, gap: Dp): List<Dp> {
    val most = items.maxOf { it.plays }.coerceAtLeast(1)
    val widths = items.map {
        when (by) {
            SpineWidth.Length -> 28f + it.durationMs / 60_000f * 0.5f
            SpineWidth.Plays -> MIN_WIDTH + (MAX_WIDTH - MIN_WIDTH) * it.plays / most
            SpineWidth.Even -> 56f
        }.coerceIn(MIN_WIDTH, MAX_WIDTH)
    }
    // The last place is the way to everything else.
    val free = room.value - gap.value * items.size - MIN_WIDTH
    val spread = (free / widths.sum()).coerceAtLeast(1f)
    return widths.map { (it * spread).coerceAtMost(MAX_SPREAD).dp }
}

/** Titles all in Chinese, Japanese or Korean characters stand upright on the spine, as on real records. */
internal fun standsUpright(title: String): Boolean {
    val text = title.trim()
    return text.length in 1..MAX_UPRIGHT && text.all { c ->
        c == ' ' || c == '　' || c == '・' || c == 'ー' || c == '々' || c in '\u3041'..'\u30FA' || c in '\u3400'..'\u9FFF' || c in '\uAC00'..'\uD7A3'
    }
}

private const val MAX_UPRIGHT = 12
