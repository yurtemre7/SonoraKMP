package de.yurtemre.sonora.ui.screens.home.dashboard.cards

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.home.ShelfRecord
import de.yurtemre.sonora.shared.model.HomeCard
import de.yurtemre.sonora.shared.model.HomeShelf
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.displayArtist
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.navigation.Favorites
import de.yurtemre.sonora.ui.navigation.JumpBack
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.Playlist
import de.yurtemre.sonora.ui.navigation.Recommended
import de.yurtemre.sonora.ui.navigation.Stats
import de.yurtemre.sonora.ui.navigation.WeeklyMix
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeActions
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeUi
import de.yurtemre.sonora.ui.screens.home.dashboard.NowLoaded
import de.yurtemre.sonora.ui.screens.home.dashboard.goOn
import de.yurtemre.sonora.ui.screens.home.dashboard.placeIn
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.mixName
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.toItem

/** One cover in a card that holds several albums, songs or playlists. */
internal class CardTile(val key: Any, val title: String, val subtitle: String, val cover: Song?, val seed: Int?, val tap: () -> Unit, val play: () -> Unit)

/** What a card says and does; the three looks only draw it. */
internal class CardInfo(
    /** What kind of card it is; null when the title already says so. */
    val label: String?,
    val title: String,
    val lines: List<String> = emptyList(),
    /** Different covers, at most four. */
    val covers: List<Song> = emptyList(),
    val seed: Int? = null,
    /** Drawn where there are no covers. */
    val icon: ImageVector? = null,
    val open: (() -> Unit)? = null,
    val play: (() -> Unit)? = null,
    /** Whether the player has this very thing loaded and running; [play] pauses it then. Null = it never does. */
    val playing: Boolean? = null,
    val tiles: List<CardTile> = emptyList(),
    /** What [play] starts, by name. */
    val plays: String = title,
) {
    /** What a tap on the card does. */
    val tap: () -> Unit get() = open ?: play ?: {}
}

/** Songs, albums or lists in one card; the rest is behind "See all". */
internal const val MAX_TILES = 9

/** Whether there is anything to put on [card] today. */
internal fun HomeUi.has(card: HomeCard, weekly: List<Song>): Boolean = when (card) {
    HomeCard.LeftOff -> leftOff != null
    HomeCard.JumpBack -> !shelves[HomeShelf.GoOn].isNullOrEmpty()
    HomeCard.Glance, HomeCard.Tiles -> true
    HomeCard.Week -> week != null
    HomeCard.Favorite -> glance.favorite != null
    HomeCard.Today -> today != null
    HomeCard.Favorites -> favorites.isNotEmpty()
    HomeCard.Recommended -> recommended.isNotEmpty()
    HomeCard.TimeMix -> timeMix.isNotEmpty()
    HomeCard.Weekly -> weekly.isNotEmpty()
    HomeCard.NewHere -> !shelves[HomeShelf.NewHere].isNullOrEmpty()
    HomeCard.YearAgo -> yearAgo != null
    HomeCard.OneLeft -> oneLeft != null
    HomeCard.Playlists -> playlists.isNotEmpty()
    HomeCard.DustOff -> dustOff.isNotEmpty()
}

/** Looks only as far as it has to: [songs] can be the whole library. */
@Composable
private fun covers(songs: List<Song>): List<Song> = remember(songs) { songs.asSequence().distinctBy { it.artworkPath ?: it.album }.take(4).toList() }

private fun ShelfRecord.cover(): Song? = album.songs.firstOrNull { it.artworkPath != null } ?: album.songs.firstOrNull()

/** What [card] says; null when it has nothing to say ([has]) and for the library tiles, which are not like the others. */
@Composable
internal fun cardInfo(card: HomeCard, home: HomeUi, weekly: List<Song>, now: NowLoaded, actions: HomeActions): CardInfo? {
    val res = LocalResources.current
    val context = LocalContext.current

    @Composable
    fun count(songs: List<Song>) = pluralStringResource(R.plurals.song_count, songs.size, songs.size)

    /** Goes on where [record] was left, or from its first song; pauses it when the player has it. */
    fun play(record: ShelfRecord): () -> Unit = {
        val mark = record.goOn(now)
        when {
            now.placeIn(record) >= 0 -> actions.togglePlay()
            mark != null -> actions.play(record.album.songs, mark.trackIndex, mark.positionMs)
            else -> actions.play(record.album.songs)
        }
    }
    fun playing(record: ShelfRecord) = now.isPlaying && now.placeIn(record) >= 0

    /** An album: a tap opens it. */
    @Composable
    fun album(label: String, record: ShelfRecord): CardInfo {
        val item = record.toItem(res)
        return CardInfo(
            label, item.title, listOf(item.subtitle), listOfNotNull(record.cover()), record.seed, open = { actions.open(record) }, play = play(record), playing = playing(record),
        )
    }

    fun albums(records: List<ShelfRecord>) = records.take(MAX_TILES).map { r ->
        val item = r.toItem(res)
        CardTile(r.key, item.title, item.subtitle, r.cover(), r.seed, { actions.open(r) }, play(r))
    }

    @Composable
    fun songs(title: String, songs: List<Song>, open: (() -> Unit)?) = CardInfo(
        null, title, listOf(count(songs)), covers(songs), open = open, play = { actions.play(songs) },
        tiles = songs.take(MAX_TILES).mapIndexed { i, s ->
            CardTile(s.id, s.displayTitle(), displayArtist(s.artist), s, s.seedColor, { actions.play(songs, i) }, { actions.play(songs, i) })
        },
    )

    if (!home.has(card, weekly)) return null
    return when (card) {
        HomeCard.LeftOff -> {
            val record = home.leftOff ?: return null
            val place = now.placeIn(record)
            val mark = record.goOn(now)
            val base = album(stringResource(R.string.home_part_left_off), record)
            val count = record.album.songs.size
            val where = when {
                place >= 0 -> stringResource(R.string.home_shelf_song, place + 1, count)
                mark == null -> return base
                mark.positionMs > 0 -> stringResource(R.string.home_shelf_song_from, mark.trackIndex + 1, count, DurationFormat.clockMs(mark.positionMs))
                else -> stringResource(R.string.home_shelf_song, mark.trackIndex + 1, count)
            }
            CardInfo(
                base.label, base.title, base.lines + where, base.covers, base.seed, open = base.open, play = base.play, playing = base.playing,
            )
        }
        HomeCard.JumpBack -> {
            val records = home.shelves[HomeShelf.GoOn].orEmpty()
            CardInfo(
                null, stringResource(R.string.home_jump_back_in), listOf(records.first().toItem(res).title), records.take(4).mapNotNull { it.cover() },
                open = { actions.navigate(JumpBack) }, play = play(records.first()), playing = playing(records.first()),
                tiles = albums(records), plays = records.first().toItem(res).title,
            )
        }
        HomeCard.Glance -> {
            val g = home.glance
            CardInfo(
                stringResource(R.string.home_cards_glance),
                if (g.plays > 0) pluralStringResource(R.plurals.stats_plays, g.plays, g.plays) else pluralStringResource(R.plurals.song_count, g.songCount, g.songCount),
                buildList {
                    if (g.plays > 0) add(pluralStringResource(R.plurals.song_count, g.songCount, g.songCount))
                    if (g.plays > 0) add(stringResource(R.string.home_cards_listened, DurationFormat.compactText(context, g.listenedMs / 1000)))
                    g.topArtist?.let { add(stringResource(R.string.home_cards_top_artist, displayArtist(it))) }
                },
                icon = Icons.Rounded.Insights, open = { actions.navigate(Stats) },
            )
        }
        HomeCard.Week -> CardInfo(
            stringResource(R.string.home_part_week), DurationFormat.compactText(context, (home.week ?: return null).totalMs / 1000),
            icon = Icons.Rounded.BarChart, open = { actions.navigate(Stats) },
        )
        HomeCard.Favorite -> {
            val song = home.glance.favorite ?: return null
            val plays = home.glance.favoritePlays
            val loaded = now.song?.id == song.id
            CardInfo(
                stringResource(R.string.home_cards_favorite), song.displayTitle(),
                listOfNotNull(displayArtist(song.artist), if (plays > 0) pluralStringResource(R.plurals.stats_plays, plays, plays) else null),
                listOf(song), song.seedColor, play = { if (loaded) actions.togglePlay() else actions.play(listOf(song)) }, playing = loaded && now.isPlaying,
            )
        }
        HomeCard.Tiles -> null
        HomeCard.Today -> album(stringResource(R.string.home_cards_today), home.today ?: return null)
        HomeCard.YearAgo -> album(stringResource(R.string.home_page_year_ago_day), home.yearAgo ?: return null)
        HomeCard.OneLeft -> {
            val left = home.oneLeft ?: return null
            CardInfo(
                stringResource(R.string.home_cards_one_left), left.song.displayTitle(), listOf(stringResource(R.string.home_cards_one_left_on, left.record.album.name)),
                listOf(left.song), left.record.seed, open = { actions.open(left.record) }, play = { actions.play(listOf(left.song)) },
            )
        }
        HomeCard.Favorites -> songs(stringResource(R.string.home_action_favorites), home.favorites) { actions.navigate(Favorites) }
        HomeCard.Recommended -> songs(stringResource(R.string.home_recommended), home.recommended) { actions.navigate(Recommended) }
        HomeCard.DustOff -> songs(stringResource(R.string.home_dust_off), home.dustOff, null)
        HomeCard.TimeMix -> songs(stringResource(home.slot.mixName), home.timeMix, null)
        HomeCard.Weekly -> songs(stringResource(R.string.weekly_mix_title), weekly) { actions.navigate(WeeklyMix) }
        HomeCard.NewHere -> {
            val records = home.shelves[HomeShelf.NewHere].orEmpty()
            CardInfo(
                null, stringResource(R.string.home_shelf_new_here), listOf(records.first().toItem(res).title), records.take(4).mapNotNull { it.cover() },
                open = { actions.openTab(LibraryTab.Albums) }, play = play(records.first()), playing = playing(records.first()),
                tiles = albums(records), plays = records.first().toItem(res).title,
            )
        }
        HomeCard.Playlists -> CardInfo(
            null, stringResource(R.string.home_shelf_all_playlists), listOf(home.playlists.first().name), covers(home.playlists.first().songs),
            open = { actions.openTab(LibraryTab.Playlists) }, play = { home.playlists.first().let { actions.play(it.songs, playlistId = it.id) } }, plays = home.playlists.first().name,
            tiles = home.playlists.take(MAX_TILES).map { p ->
                CardTile(p.id, p.name, res.getQuantityString(R.plurals.song_count, p.songs.size, p.songs.size), p.songs.first(), p.songs.firstNotNullOfOrNull { it.seedColor },
                    { actions.navigate(Playlist(p.id)) }, { actions.play(p.songs, playlistId = p.id) })
            },
        )
    }
}
