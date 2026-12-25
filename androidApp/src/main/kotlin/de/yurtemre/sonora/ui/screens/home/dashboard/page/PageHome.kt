package de.yurtemre.sonora.ui.screens.home.dashboard.page

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.home.PageFacts
import de.yurtemre.sonora.shared.home.ShelfRecord
import de.yurtemre.sonora.shared.home.WordMix
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.library.TimeOfDayMix
import de.yurtemre.sonora.shared.model.HomePrefs
import de.yurtemre.sonora.shared.model.HomeSentence
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.ui.components.DevBadge
import de.yurtemre.sonora.ui.components.PulseButton
import de.yurtemre.sonora.ui.components.SonoraInsets
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.format.DateFormats
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.format.currentLocale
import de.yurtemre.sonora.ui.navigation.Album
import de.yurtemre.sonora.ui.navigation.Diary
import de.yurtemre.sonora.ui.navigation.Favorites
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.RecentlyPlayed
import de.yurtemre.sonora.ui.navigation.Recommended
import de.yurtemre.sonora.ui.navigation.Stats
import de.yurtemre.sonora.ui.navigation.WeeklyMix
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeActions
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeDock
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeIcons
import de.yurtemre.sonora.ui.screens.home.dashboard.HomeUi
import de.yurtemre.sonora.ui.screens.home.dashboard.LowHeight
import de.yurtemre.sonora.ui.screens.home.dashboard.NowLoaded
import de.yurtemre.sonora.ui.screens.home.dashboard.goOn
import de.yurtemre.sonora.ui.screens.home.dashboard.placeIn
import de.yurtemre.sonora.ui.screens.home.dashboard.shelf.mixName
import de.yurtemre.sonora.ui.screens.home.greetingRes
import de.yurtemre.sonora.ui.theme.sleeveStyle
import de.yurtemre.sonora.ui.theme.tabular
import kotlinx.datetime.toJavaLocalDate

private val Lead: TextStyle = sleeveStyle(44, 47, 800, 75f)
private val LeadLow: TextStyle = sleeveStyle(38, 41, 800, 75f)
private val LeadLarge: TextStyle = sleeveStyle(56, 59, 800, 75f)
private val Body: TextStyle = sleeveStyle(28, 36, 700, 80f)
private val BodyLarge: TextStyle = sleeveStyle(36, 45, 700, 80f)
private val ActionText: TextStyle = sleeveStyle(16, 22, 600)

/** From this width on the first sentence stands beside the others instead of above them. */
private val TwoColumns = 600.dp

/**
 * The Page: a few sentences about the user's own music, set like a printed page. Names open what they name, words on a
 * coloured ground can be changed, and a sentence that is about music has a play button under it.
 */
@Composable
internal fun PageHome(
    home: HomeUi, words: WordMix.Result?, weekly: List<Song>, userName: String, prefs: HomePrefs, now: NowLoaded, actions: HomeActions,
    modifier: Modifier = Modifier,
) {
    val shown = remember(prefs.sentences, home, words, weekly) {
        prefs.sentences.filter { it.visible && has(it.part, home, words, weekly) }.map { it.part }
    }
    val scroll = rememberScrollState()
    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(SonoraInsets.top)) {
        val low = maxHeight < LowHeight
        val columns = maxWidth >= TwoColumns && shown.size > 1
        val lead = if (prefs.pageLarge) LeadLarge else if (columns && low) LeadLow else Lead
        val body = if (prefs.pageLarge) BodyLarge else Body
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(
                        stringResource(greetingRes(), userName),
                        Modifier.weight(1f, fill = false).clickable(onClickLabel = stringResource(R.string.settings_name_dialog_title), onClick = actions.rename)
                            .heightIn(min = 48.dp).padding(vertical = 4.dp).wrapContentHeight(),
                        style = ActionText, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    DevBadge()
                }
                if (low) HomeDock(actions, compact = true)
                HomeIcons(actions)
            }
            val part = @Composable { p: HomeSentence, first: Boolean ->
                Part(p, home, words, weekly, now, actions, if (first) lead else body, first)
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp)) {
                when {
                    shown.isEmpty() -> Text(stringResource(R.string.home_page_everything_off), style = body)
                    columns -> Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                        Box(Modifier.weight(1f)) { part(shown.first(), true) }
                        Column(Modifier.weight(1f), Arrangement.spacedBy(30.dp)) { shown.drop(1).forEach { part(it, false) } }
                    }
                    else -> Column(verticalArrangement = Arrangement.spacedBy(30.dp)) { shown.forEachIndexed { i, p -> part(p, i == 0) } }
                }
            }
            // The names in the sentences would run under buttons that float, so they have a row of their own.
            if (!low) HomeDock(actions, Modifier.align(Alignment.End).padding(horizontal = 16.dp, vertical = 10.dp).widthIn(max = 420.dp), wide = true)
        }
    }
}

/** Whether there is anything to say in [part]. */
private fun has(part: HomeSentence, home: HomeUi, words: WordMix.Result?, weekly: List<Song>): Boolean = when (part) {
    HomeSentence.LeftOff -> home.leftOff != null || home.today != null
    HomeSentence.Words -> words != null
    HomeSentence.UsedToLove -> home.dustOff.isNotEmpty()
    HomeSentence.OneLeft -> home.oneLeft != null
    HomeSentence.ThisHour -> home.timeMix.isNotEmpty()
    HomeSentence.Weekly -> weekly.isNotEmpty()
    HomeSentence.Week -> home.week != null
    HomeSentence.YearAgo -> home.yearAgo != null
    HomeSentence.Lists, HomeSentence.Library -> true
}

@Composable
private fun Part(
    part: HomeSentence, home: HomeUi, words: WordMix.Result?, weekly: List<Song>, now: NowLoaded, actions: HomeActions, style: TextStyle, lead: Boolean,
) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(if (lead) 14.dp else 10.dp)) {
    val open = { record: ShelfRecord -> actions.open(record) }
    @Composable
    fun song(s: Song) = Bit.Name(s.displayTitle(), Bit.Art(s.artworkPath, s.album, s.artist)) { actions.navigate(albumOf(s)) }
    @Composable
    fun album(r: ShelfRecord) = Bit.Name(recordTitle(r), Bit.Art(r.album.songs.firstOrNull { it.artworkPath != null }?.artworkPath, r.album.name, r.album.artist)) { open(r) }
    when (part) {
        HomeSentence.LeftOff -> {
            val left = home.leftOff
            val bookmark = left?.goOn(now)
            if (left != null && bookmark != null) {
                val next = left.album.songs[bookmark.trackIndex]
                val within = bookmark.positionMs > 0
                Sentence(
                    stringResource(if (within) R.string.home_page_left_off else R.string.home_page_left_before, *Marks.take(2).toTypedArray()),
                    listOf(album(left), Bit.Name(next.displayTitle()) { open(left) }), style,
                )
                Play(
                    if (within) stringResource(R.string.home_page_go_on_from, DurationFormat.clockMs(bookmark.positionMs)) else stringResource(R.string.home_page_go_on),
                    lead,
                ) { actions.play(left.album.songs, bookmark.trackIndex, bookmark.positionMs) }
            } else home.today?.let { today ->
                val artist = today.album.artist
                if (Placeholders.isUnknownArtist(artist)) Sentence(stringResource(R.string.home_page_today_no_artist, Marks[0]), listOf(album(today)), style)
                else Sentence(stringResource(R.string.home_page_today, *Marks.take(2).toTypedArray()), listOf(album(today), Bit.Plain(artist)), style)
                val loaded = now.placeIn(today) >= 0
                val count = today.album.songs.size
                Play(pluralStringResource(R.plurals.home_page_play_album, count, count), lead, playing = loaded && now.isPlaying) {
                    if (loaded) actions.togglePlay() else actions.play(today.album.songs)
                }
            }
        }
        HomeSentence.Words -> words?.let { Words(it, style, lead, actions) }
        HomeSentence.UsedToLove -> {
            val names = home.dustOff.distinctBy { it.displayTitle() }.take(3)
            val text = when (names.size) { 1 -> R.string.home_page_loved_1; 2 -> R.string.home_page_loved_2; else -> R.string.home_page_loved_3 }
            Sentence(stringResource(text, *Marks.take(3).toTypedArray()), names.map { song(it) }, style)
            PlaySongs(home.dustOff, lead, actions)
        }
        HomeSentence.OneLeft -> home.oneLeft?.let { (record, left) ->
            Sentence(stringResource(R.string.home_page_one_left, *Marks.take(2).toTypedArray()), listOf(Bit.Name(left.displayTitle()) { open(record) }, album(record)), style)
            Play(stringResource(R.string.home_page_one_left_play), lead) { actions.play(listOf(left)) }
        }
        HomeSentence.ThisHour -> {
            Sentence(stringResource(home.slot.sentence, Marks[0]), listOf(song(home.timeMix.first())), style)
            Play(stringResource(home.slot.mixName), lead) { actions.play(home.timeMix) }
        }
        HomeSentence.Weekly -> {
            Sentence(
                stringResource(R.string.home_page_weekly, *Marks.take(2).toTypedArray()),
                listOf(Bit.Name(stringResource(R.string.home_page_weekly_name)) { actions.navigate(WeeklyMix) }, song(weekly.first())), style,
            )
            PlaySongs(weekly, lead, actions)
        }
        HomeSentence.Week -> home.week?.let { week ->
            Sentence(
                stringResource(R.string.home_page_week, *Marks.take(3).toTypedArray()),
                listOf(
                    Bit.Name(DurationFormat.compactText(LocalContext.current, week.totalMs / 1000)) { actions.navigate(Stats) },
                    Bit.Drawing(2.2f) { WeekBars(week) },
                    Bit.Plain(DateFormats.weekdayName(week.busiest.toJavaLocalDate().dayOfWeek, currentLocale())),
                ),
                style,
            )
        }
        HomeSentence.YearAgo -> home.yearAgo?.let { r ->
            Sentence(
                stringResource(R.string.home_page_year_ago, *Marks.take(2).toTypedArray()),
                listOf(Bit.Name(stringResource(R.string.home_page_year_ago_day)) { actions.navigate(Diary) }, album(r)), style,
            )
        }
        HomeSentence.Lists -> Sentence(
            stringResource(R.string.home_page_lists, *Marks.take(3).toTypedArray()),
            listOf(
                Bit.Name(stringResource(R.string.home_page_lists_favorites)) { actions.navigate(Favorites) },
                Bit.Name(stringResource(R.string.home_page_lists_recommended)) { actions.navigate(Recommended) },
                Bit.Name(stringResource(R.string.home_page_lists_recent)) { actions.navigate(RecentlyPlayed) },
            ),
            style,
        )
        HomeSentence.Library -> Sentence(
            stringResource(R.string.home_page_library, *Marks.take(4).toTypedArray()),
            listOf(
                Bit.Name(pluralStringResource(R.plurals.song_count, home.songCount, home.songCount)) { actions.openTab(LibraryTab.Songs) },
                Bit.Name(pluralStringResource(R.plurals.album_count, home.recordCount, home.recordCount)) { actions.openTab(LibraryTab.Albums) },
                Bit.Name(stringResource(R.string.home_page_library_artists)) { actions.openTab(LibraryTab.Artists) },
                Bit.Name(stringResource(R.string.home_page_library_playlists)) { actions.openTab(LibraryTab.Playlists) },
            ),
            style,
        )
    }
}

private fun albumOf(s: Song) = Album(Placeholders.albumKey(s.album), AlbumGrouper.albumArtistOf(s))

@Composable
private fun recordTitle(r: ShelfRecord): String = if (r.isKnown) r.album.name else stringResource(R.string.unknown_album)

internal val TimeOfDayMix.Slot.sentence: Int get() = when (this) {
    TimeOfDayMix.Slot.Morning -> R.string.home_page_hour_morning
    TimeOfDayMix.Slot.Afternoon -> R.string.home_page_hour_afternoon
    TimeOfDayMix.Slot.Evening -> R.string.home_page_hour_evening
    TimeOfDayMix.Slot.Night -> R.string.home_page_hour_night
}

@Composable
private fun Words(result: WordMix.Result, style: TextStyle, lead: Boolean, actions: HomeActions) {
    val c = result.choice
    @Composable
    fun <T> word(options: List<WordMix.Option<T>>, selected: T, text: @Composable (T) -> String, with: (T) -> WordMix.Choice) = Bit.Word(
        text(selected),
        options.map { o ->
            WordOption(text(o.value), pluralStringResource(R.plurals.song_count, o.songs, o.songs), o.value == selected) { actions.chooseWords(with(o.value)) }
        },
    )
    Sentence(
        stringResource(R.string.home_page_words, *Marks.take(3).toTypedArray()),
        listOf(
            word(result.moods, c.mood, { stringResource(it.labelRes) }) { c.copy(mood = it) },
            word(result.decades, c.decade, { if (it == null) stringResource(R.string.home_page_any_year) else stringResource(R.string.home_page_decade, it) }) { c.copy(decade = it) },
            word(result.memories, c.memory, { stringResource(it.labelRes) }) { c.copy(memory = it) },
        ),
        // The coloured words need more air between the lines.
        style.copy(lineHeight = style.fontSize * 1.6f),
    )
    val n = result.songs.size
    Spacer(Modifier.height(4.dp))
    Play(if (n == 0) stringResource(R.string.home_page_nothing_fits) else pluralStringResource(R.plurals.home_page_play_songs, n, n), lead, enabled = n > 0) {
        actions.shuffle(result.songs)
    }
}

private val WordMix.Mood.labelRes: Int get() = when (this) {
    WordMix.Mood.Anything -> R.string.home_page_mood_any
    WordMix.Mood.Calm -> R.string.home_page_mood_calm
    WordMix.Mood.Lively -> R.string.home_page_mood_lively
    WordMix.Mood.Short -> R.string.home_page_mood_short
    WordMix.Mood.Long -> R.string.home_page_mood_long
}

private val WordMix.Memory.labelRes: Int get() = when (this) {
    WordMix.Memory.Own -> R.string.home_page_memory_own
    WordMix.Memory.Loved -> R.string.home_page_memory_loved
    WordMix.Memory.Forgotten -> R.string.home_page_memory_forgotten
    WordMix.Memory.Unheard -> R.string.home_page_memory_unheard
    WordMix.Memory.Often -> R.string.home_page_memory_often
}

@Composable
private fun PlaySongs(songs: List<Song>, lead: Boolean, actions: HomeActions) =
    Play(pluralStringResource(R.plurals.home_page_play_songs, songs.size, songs.size), lead) { actions.play(songs) }

/** The button under a sentence and what it plays. The first sentence gets the large one. The label is part of the target. */
@Composable
private fun Play(label: String, lead: Boolean, enabled: Boolean = true, playing: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (lead && enabled) PulseButton(playing, onClick, size = 64.dp)
        else FilledIconButton(
            onClick, Modifier.size(48.dp), enabled = enabled,
            colors = IconButtonDefaults.filledIconButtonColors(cs.surfaceContainerHighest, cs.onSurface),
        ) { Icon(Icons.Rounded.PlayArrow, stringResource(R.string.home_search_play)) }
        Text(
            label,
            Modifier.weight(1f, fill = false).clickable(enabled = enabled, onClick = onClick).padding(vertical = 12.dp),
            style = ActionText.tabular(), color = if (enabled) cs.onSurface else cs.onSurfaceVariant,
        )
    }
}

/** Seven bars as tall as they were long to listen; the longest day in the main colour. */
@Composable
private fun WeekBars(week: PageFacts.Week) {
    val cs = MaterialTheme.colorScheme
    val most = week.perDayMs.max().coerceAtLeast(1)
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val step = size.width / 7
        week.perDayMs.forEachIndexed { i, ms ->
            val h = (size.height * ms / most).coerceAtLeast(2.dp.toPx())
            drawRect(if (week.days[i] == week.busiest) cs.primary else cs.onSurface, Offset(i * step, size.height - h), Size(step * 0.78f, h))
        }
    }
}
