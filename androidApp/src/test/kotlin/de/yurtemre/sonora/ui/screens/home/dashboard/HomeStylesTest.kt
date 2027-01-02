package de.yurtemre.sonora.ui.screens.home.dashboard

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.shared.db.SongShapeEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.home.WordMix
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.CardsLook
import de.yurtemre.sonora.shared.model.HomeCard
import de.yurtemre.sonora.shared.model.HomePartState
import de.yurtemre.sonora.shared.model.HomeStyle
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.SeekbarStyle
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongMoment
import de.yurtemre.sonora.shared.model.SongShape
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.shared.stats.PlayEndReason
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.PlayCall
import de.yurtemre.sonora.testing.RecordingPlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.ui.components.DisplayPrefs
import de.yurtemre.sonora.ui.components.LocalDisplayPrefs
import de.yurtemre.sonora.ui.navigation.Album
import de.yurtemre.sonora.ui.navigation.Library
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.NowPlayingSlotState
import de.yurtemre.sonora.ui.navigation.Settings
import de.yurtemre.sonora.ui.navigation.SettingsAppearance
import de.yurtemre.sonora.ui.navigation.SettingsHomeLayout
import de.yurtemre.sonora.ui.navigation.SonoraAppShell
import de.yurtemre.sonora.ui.navigation.rememberNowPlayingSlotState
import de.yurtemre.sonora.ui.theme.SonoraTheme
import de.yurtemre.sonora.ui.theme.ThemeColorSourceUi
import de.yurtemre.sonora.ui.theme.ThemeModeUi
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The home screens with a library that was listened to: what a tap does in each style, and that a choice stays. */
@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeStylesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val playback = RecordingPlayback(FakePlayback())
    private lateinit var stack: NavBackStack<NavKey>
    private lateinit var songs: List<Song>
    private val settings get() = GlobalContext.get().get<SettingsRepository>()

    private class Record(val name: String, val artist: String, val ground: Long, val shape: Long, val tracks: Int, val minutes: Double, val year: Int, val first: String)

    private val records = listOf(
        Record("Paper Harbour", "Ines Quill", 0xFFE4572E, 0xFF1F2A44, 9, 4.6, 1994, "Slack Water"),
        Record("Low Tide", "Bramble & Oar", 0xFF0F6E74, 0xFFF3C9B0, 8, 4.8, 1997, "Rope and Tar"),
        Record("Nine Lamps", "Tove Marrow", 0xFFF0B429, 0xFF3A2A10, 12, 4.3, 2004, "Wick"),
        Record("夜の港", "青木渚", 0xFF223A5E, 0xFFF2E9C9, 9, 4.4, 1986, "灯台"),
        Record("Glass Weather", "Violet Harbor", 0xFFC9D6EA, 0xFF2D4B8E, 7, 5.1, 2016, "Pane"),
        Record("Sugar Tram", "Mira Sol", 0xFFF29BB8, 0xFFD8315B, 9, 3.6, 2021, "Ticket"),
        Record("Black Kettle", "The Understudies", 0xFF17171B, 0xFFEDEBE4, 11, 4.2, 1979, "Whistle"),
        Record("Orchard Static", "Field Hour", 0xFF27432F, 0xFFA9C48A, 10, 4.4, 2011, "Windfall"),
        Record("Tall Grass", "Pell", 0xFFB7D433, 0xFF2F4A12, 8, 3.6, 2019, "Hay"),
        Record("Night Bus Hymns", "Oda Vale", 0xFF4B2E83, 0xFFF4D35E, 10, 4.0, 1999, "Last Stop"),
        Record("Slow Aeroplane", "Hana Birch", 0xFF6CB4E4, 0xFFFFFFFF, 10, 4.3, 2008, "Taxi"),
        Record("Letters to a Lighthouse", "Osk Fenn", 0xFFEFE6D2, 0xFFB8412C, 14, 4.4, 1991, "Dear Keeper"),
        Record("Second Violin", "Marguerite Osei", 0xFF6E1F3E, 0xFFF2B5A0, 11, 4.4, 1968, "Tuning"),
        Record("Copper Season", "Dunmore Road", 0xFF8C3B1B, 0xFFE08E45, 12, 4.6, 1975, "Verdigris"),
    )

    /** A flat cover in the record's two colours; every other one round. */
    private fun cover(i: Int, r: Record): String {
        val bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(r.ground.toInt())
        val paint = Paint().apply { color = r.shape.toInt(); isAntiAlias = true }
        when (i % 4) {
            0 -> { canvas.drawRect(0f, 186f, 300f, 300f, paint); paint.color = 0xFFF6E7CF.toInt(); canvas.drawCircle(150f, 140f, 60f, paint) }
            1 -> { canvas.drawRect(0f, 180f, 300f, 222f, paint); canvas.drawRect(0f, 240f, 300f, 258f, paint); canvas.drawCircle(222f, 84f, 36f, paint) }
            2 -> for (x in 0..2) for (y in 0..2) canvas.drawCircle(72f + 78 * x, 72f + 78 * y, 24f, paint)
            else -> { canvas.drawCircle(200f, 100f, 42f, paint); canvas.drawRect(40f, 200f, 260f, 224f, paint) }
        }
        val file = File(app.cacheDir, "cover$i.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file.path
    }

    private val minute = 60_000L
    private val hour = 60 * minute

    @Before fun setUp() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        songs = records.flatMapIndexed { i, r ->
            val art = cover(i, r)
            (0 until r.tracks).map { t ->
                val title = when { t == 0 -> r.first; i == 0 && t == 3 -> "Slow Ferry"; else -> "${r.name} ${t + 1}" }
                Song(
                    id = i * 100L + t + 1, title = title, artist = r.artist, album = r.name, durationMs = (r.minutes * minute).toLong(), filePath = "/m/$i/$t.mp3",
                    trackNumber = t + 1, year = r.year, artworkPath = art, seedColor = r.ground.toInt(), dateAddedMs = i.toLong(),
                )
            }
        }
        start(playback)
    }

    /** The app with [songs] and a week of listening to them. */
    private fun start(playback: PlaybackConnection) {
        startTestKoin(app, songs, playback)
        val stats = GlobalContext.get().get<StatsRepository>()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        runBlocking {
            suspend fun play(record: Int, tracks: IntRange, from: Long, cutLastAt: Long? = null) {
                var at = from
                for (t in tracks) {
                    val s = songs.first { it.id == record * 100L + t + 1 }
                    val cut = if (t == tracks.last) cutLastAt else null
                    val heard = cut ?: s.durationMs
                    val local = Instant.ofEpochMilli(at).atZone(zone)
                    stats.recordPlayEvent(s.id, at, at + heard, heard, heard, if (cut == null) PlayEndReason.Completed else PlayEndReason.Skipped)
                    stats.recordRecent(s.id, at)
                    if (cut == null) stats.recordCompleteListen(s.id, at, local.dayOfWeek.value % 7, local.toLocalDate().toString(), null, local.hour)
                    at += heard
                }
            }
            // Loved long ago, then a week with an album or two a day, and one left in the middle an hour ago.
            for (n in 0..5) for (r in 11..13) play(r, 0..1, now - (120 + n) * 24 * hour)
            for (d in 6 downTo 1) play(d % 9 + 1, 0..6, now - d * 24 * hour - 2 * hour)
            play(6, 0..4, now - 5 * hour)
            play(8, 0..0, now - 3 * hour); play(2, 1..1, now - 3 * hour + 4 * minute); play(5, 2..2, now - 3 * hour + 9 * minute)
            play(0, 0..3, now - 40 * minute, cutLastAt = 134_000)
        }
    }

    @After fun tearDown() = stopKoin()

    private fun show(style: HomeStyle?, dark: Boolean = false) {
        runBlocking { style?.let { settings.setHomeStyle(it) } }
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.onActivity { activity ->
            val c = app.resources.configuration
            activity.setContent {
                SonoraTheme(themeMode = if (dark) ThemeModeUi.Dark else ThemeModeUi.Light) {
                    stack = rememberNavBackStack(Library)
                    SonoraAppShell(
                        WindowSizeClass.calculateFromSize(DpSize(c.screenWidthDp.dp, c.screenHeightDp.dp)), LibraryTab.entries.first(), startOnHome = true, backStack = stack,
                    )
                }
            }
        }
        waitFor { compose.onAllNodes(hasContentDescription(text(R.string.home_change))).fetchSemanticsNodes().isNotEmpty() }
        settle(6)
    }

    private fun settle(times: Int = 3) = repeat(times) {
        compose.mainClock.advanceTimeBy(300)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(20)
    }

    private fun waitFor(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!what()) { check(System.currentTimeMillis() < end) { "waited too long" }; settle(1) }
    }

    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)
    private fun waitForText(text: String) = waitFor { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    /** Scrolling to something needs a clock that runs by itself. */
    private fun scrolling(scroll: () -> Unit) {
        compose.mainClock.autoAdvance = true
        try { scroll() } finally { compose.mainClock.autoAdvance = false }
    }

    private fun press(text: String) {
        scrolling { compose.onNodeWithText(text).performScrollTo() }
        settle()
        compose.onNodeWithText(text).performClick()
    }
    private fun described(start: String) = SemanticsMatcher("is described as $start…") { n ->
        n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.any { it.startsWith(start) }
    }

    @Test fun homeAsksOnceHowItShouldLook() {
        show(null)
        waitForText(text(R.string.home_choose_title))
        press(text(R.string.home_choose_use, text(R.string.home_style_page)))
        waitFor { runBlocking { settings.settings.first().home.style } == HomeStyle.Page }
        settle()
        compose.onNodeWithText(text(R.string.home_choose_title)).assertDoesNotExist()
        waitForText("halfway through")
    }

    /** Whoever chose before the Cards came back is asked once more, and keeps what they have if they want to. */
    @Test fun homeAsksAgainForANewStyleAndCanKeepTheOldOne() {
        runBlocking { GlobalContext.get().get<DataStore<Preferences>>().edit { it[stringPreferencesKey("home_style")] = "day" } }
        show(null)
        waitForText(text(R.string.home_choose_title))
        press(text(R.string.home_choose_keep, text(R.string.home_style_day)))
        waitFor { !runBlocking { settings.settings.first().home.asks } }
        settle()
        compose.onNodeWithText(text(R.string.home_choose_title)).assertDoesNotExist()
        assertEquals(HomeStyle.Day, runBlocking { settings.settings.first().home.style })
    }

    @Test fun theFirstCardGoesOnWhereTheAlbumWasLeftInEveryLook() {
        show(HomeStyle.Cards)
        for (look in CardsLook.entries) {
            runBlocking { settings.setHomeCardsLook(look) }
            waitForText("from 2:14")
            settle()
            // Jump back in below has a button for the same album where it is a single line.
            compose.onAllNodes(hasContentDescription(text(R.string.home_jump_play_cd, "Paper Harbour")) and hasClickAction()).onFirst().performClick()
            assertEquals("Slow Ferry", playback.calls.last().first?.title)
        }
        assertEquals(List(CardsLook.entries.size) { 134_000L }, playback.positions)
    }

    @Test fun aCardOpensWhatItShowsAndAHiddenOneIsGone() {
        show(HomeStyle.Cards)
        waitForText("from 2:14")
        compose.onNodeWithText("Paper Harbour").performClick()
        assertEquals(Album("Paper Harbour", "Ines Quill"), stack.last())
        assertEquals(emptyList<PlayCall>(), playback.calls)
        compose.runOnUiThread { stack.removeAt(stack.lastIndex) }
        runBlocking { settings.setHomeCards(HomeCard.entries.map { HomePartState(it, it == HomeCard.Tiles) }) }
        waitFor { compose.onAllNodes(hasText("from 2:14", substring = true)).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText(text(R.string.nav_tab_albums)).assertExists()
        runBlocking { settings.setHomeCards(HomeCard.entries.map { HomePartState(it, false) }) }
        waitForText(text(R.string.home_cards_all_off))
    }

    /** Covers without a picture are drawn by other code, which a row of cards must not ask for its size. */
    private fun assertCardsWorkWithoutPictures() {
        songs = songs.map { it.copy(artworkPath = null, seedColor = null) }
        start(playback)
        show(HomeStyle.Cards)
        for (look in CardsLook.entries) for (card in HomeCard.entries) {
            runBlocking { settings.setHomeCardsLook(look); settings.setHomeCards(HomeCard.entries.sortedBy { it != card }.map { HomePartState(it) }) }
            settle()
        }
        waitForText("from 2:14")
    }

    @Test fun cardsWorkWithoutPictures() = assertCardsWorkWithoutPictures()
    @Test @Config(qualifiers = "w800dp-h1200dp-port-hdpi") fun cardsWorkWithoutPicturesOnATablet() = assertCardsWorkWithoutPictures()
    @Test @Config(fontScale = 1.6f) fun cardsWorkWithoutPicturesInLargeText() = assertCardsWorkWithoutPictures()

    @Test fun jumpBackInGoesOnWhereTheAlbumWasLeft() {
        runBlocking {
            settings.setHomeCardsLook(CardsLook.Compact)
            settings.setHomeCards(HomeCard.entries.map { HomePartState(it, it == HomeCard.JumpBack) })
        }
        show(HomeStyle.Cards)
        val play = hasContentDescription(text(R.string.home_jump_play_cd, "Paper Harbour")) and hasClickAction()
        waitFor { compose.onAllNodes(play).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(play).performClick()
        assertEquals("Slow Ferry", playback.calls.single().first?.title)
        assertEquals(134_000L, playback.positions.single())
    }

    @Test fun aRecordIsPulledOutThenOpenedAndNeverStartsByItself() {
        show(HomeStyle.Shelf)
        waitFor { compose.onAllNodes(described("Paper Harbour, Ines Quill")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(described("Paper Harbour, Ines Quill")).assertIsSelected()
        compose.onNode(described("Black Kettle")).performClick()
        settle()
        compose.onNode(described("Black Kettle")).assertIsSelected()
        assertEquals(emptyList<PlayCall>(), playback.calls)
        compose.onNode(described("Black Kettle")).performClick()
        settle()
        assertEquals(Album("Black Kettle", "The Understudies"), stack.last())
    }

    @Test fun theShelfGoesOnWhereTheAlbumWasLeft() {
        show(HomeStyle.Shelf)
        waitForText("from 2:14")
        compose.onNode(hasContentDescription(text(R.string.miniplayer_play))).performClick()
        assertEquals("Slow Ferry", playback.calls.single().first?.title)
        assertEquals(134_000L, playback.positions.single())
    }

    @Test fun theOtherSideOfTheRecordStartsWithItsFirstSong() {
        show(HomeStyle.Shelf)
        waitForText(text(R.string.record_side_b))
        compose.onNodeWithText(text(R.string.record_side_b)).performClick()
        val call = playback.calls.single()
        assertEquals(9, call.songs.size)
        assertTrue("${call.first?.trackNumber}", call.first!!.trackNumber!! in 4..6)
    }

    @Test fun aChangedWordChangesWhatIsPlayedAndStays() {
        show(HomeStyle.Page)
        waitForText("Play me")
        runBlocking { settings.setHomeWords(WordMix.Choice(decade = 1990)) }
        waitForText("the\u00A01990s")
        val expected = songs.count { it.year in 1990..1999 }
        val label = app.resources.getQuantityString(R.plurals.home_page_play_songs, expected, expected)
        waitForText(label)
        press(label)
        assertEquals(songs.filter { it.year in 1990..1999 }.toSet(), playback.calls.single().songs.toSet())
    }

    @Test fun theDayShowsWhatWasPlayedAndPlaysItAgain() {
        show(HomeStyle.Day)
        waitForText(text(R.string.home_page_go_on_from, "2:14"))
        compose.onNodeWithText(text(R.string.home_page_go_on_from, "2:14")).performClick()
        assertEquals(134_000L, playback.positions.single())
    }

    @Test fun aLetterAndANumberPlayAPlate() {
        show(HomeStyle.Jukebox)
        waitFor { compose.onAllNodes(described("B2: ")).fetchSemanticsNodes().isNotEmpty() }
        val stock = runBlocking { settings.settings.first().home.jukebox }
        compose.onNodeWithText("B").performClick()
        settle()
        compose.onNodeWithText("2").performClick()
        val call = playback.calls.single()
        assertEquals(stock[5], AlbumGroup.albumKey(call.first!!.album, call.first!!.artist))
    }

    /** Pictures of all of it, for the docs and for looking at: `HOME_SHOTS=<folder> ./gradlew …`. */
    @Test fun pictures() = shots("upright") { listOf<HomeStyle?>(null) + HomeStyle.entries }
    @Test @Config(qualifiers = "w800dp-h360dp-land-xhdpi") fun picturesSideways() = shots("sideways") { listOf<HomeStyle?>(null) + HomeStyle.entries }
    @Test @Config(qualifiers = "w320dp-h568dp-port-xhdpi") fun picturesSmall() = shots("small") { listOf<HomeStyle?>(null) + HomeStyle.entries }
    @Test @Config(fontScale = 1.6f) fun picturesLargeText() = shots("large-text") { listOf<HomeStyle?>(null) + HomeStyle.entries }
    @Test @Config(qualifiers = "w800dp-h1200dp-port-hdpi") fun picturesTablet() = shots("tablet") { listOf<HomeStyle?>(null) + HomeStyle.entries }
    @Test @Config(qualifiers = "ja-w360dp-h780dp-port-xhdpi") fun picturesJapanese() = shots("ja") { listOf<HomeStyle?>(null) + HomeStyle.entries }
    @Test @Config(qualifiers = "tr-w360dp-h780dp-port-xhdpi") fun picturesTurkish() = shots("tr") { listOf<HomeStyle?>(null) + HomeStyle.entries }
    @Test fun picturesNight() = shots("night", dark = true) { HomeStyle.entries }

    private fun shots(name: String, dark: Boolean = false, styles: () -> List<HomeStyle?>) {
        val folder = System.getenv("HOME_SHOTS")?.takeIf { it.isNotEmpty() }?.let(::File) ?: return
        folder.mkdirs()
        runBlocking {
            settings.setUserName("Mira")
            val favorites = GlobalContext.get().get<FavoritesRepository>()
            for (id in listOf(101L, 402L, 703L, 903L, 1101L)) favorites.toggleSong(id, songs.first { it.id == id }.filePath)
            val playlists = GlobalContext.get().get<PlaylistRepository>()
            for ((name, first) in listOf("Sunday kitchen" to 5, "Long drives" to 2, "Rain" to 9)) playlists.create(name, songs.drop(first * 9).take(14).map { it.id })
        }
        show(styles().first(), dark)
        fun save(file: String) {
            repeat(6) { settle(); Thread.sleep(60) }
            savePicture(File(folder, "$name-$file.png"))
        }
        for (style in styles()) {
            runBlocking { style?.let { settings.setHomeStyle(it) } }
            save(style?.storageName ?: "choice")
        }
        // The cards are longer than the screen, so they are drawn again further down, and in their other looks.
        if (name != "sideways") for (look in CardsLook.entries) {
            runBlocking { settings.setHomeStyle(HomeStyle.Cards); settings.setHomeCardsLook(look) }
            save("cards-${look.storageName}")
            for ((page, row) in if (name == "tablet") listOf(2 to 4) else listOf(2 to 4, 3 to 8)) {
                scrolling { compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(row) }
                save("cards-${look.storageName}-$page")
            }
            scrolling { compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(0) }
        }
        for (style in styles().filterNotNull()) {
            runBlocking { settings.setHomeStyle(style) }
            compose.runOnUiThread { if (stack.last() != SettingsHomeLayout) stack.add(SettingsHomeLayout) }
            save("change-${style.storageName}")
        }
    }

    /** The pictures of the website and the README: `SITE_SHOTS=<folder> ./gradlew …`. */
    @Test @Config(qualifiers = "w360dp-h800dp-port-xhdpi") fun picturesForTheSite() {
        val folder = System.getenv("SITE_SHOTS")?.takeIf { it.isNotEmpty() }?.let(::File) ?: return
        folder.mkdirs()
        val album = songs.filter { it.album == "Paper Harbour" }
        val song = album[3]
        val fake = FakePlayback()
        start(object : PlaybackConnection by fake {
            override val positionMs = flowOf(134_000L)
            override fun currentPositionMs() = 134_000L
        })
        runBlocking {
            settings.setGridColumns(2)
            settings.setUserName("Mira")
            GlobalContext.get().get<SonoraDatabase>().songShapeDao().upsert(analysed(song))
        }
        var source by mutableStateOf(ThemeColorSourceUi.Sleeve)
        var mode by mutableStateOf(ThemeModeUi.Light)
        var home by mutableStateOf(true)
        var seekbar by mutableStateOf(SeekbarStyle.Wavy)
        lateinit var slot: NowPlayingSlotState
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                SonoraTheme(source, mode, seedColor = Color(song.seedColor!!), loaded = false) {
                    CompositionLocalProvider(LocalDisplayPrefs provides DisplayPrefs(seekbarStyle = seekbar)) { key(home) {
                        stack = rememberNavBackStack(Library)
                        slot = rememberNowPlayingSlotState()
                        SonoraAppShell(WindowSizeClass.calculateFromSize(DpSize(360.dp, 800.dp)), LibraryTab.Albums, startOnHome = home, backStack = stack, nowPlaying = slot)
                    } }
                }
            }
        }
        // Covers fade in while they are drawn, so it is drawn several times.
        fun save(name: String) = repeat(12) {
            settle()
            Thread.sleep(60)
            savePicture(File(folder, "$name.png"))
        }
        for (style in HomeStyle.entries) {
            runBlocking { settings.setHomeStyle(style) }
            save("home-${style.storageName}")
        }
        fake.queue.value = QueueUiState(album.mapIndexed { i, s -> QueueItemUi(i.toLong(), s) }, 3)
        fake.player.value = PlayerUiState(
            isConnected = true, currentSong = song, isPlaying = true, playWhenReady = true, durationMs = song.durationMs, hasNext = true, hasPrevious = true,
        )
        home = false
        settle(6)
        compose.onAllNodes(hasText(text(R.string.home_hint_got_it))).fetchSemanticsNodes().firstOrNull()?.let { compose.onNodeWithText(text(R.string.home_hint_got_it)).performClick() }
        save("library")
        for ((name, key) in listOf("settings" to Settings, "appearance" to SettingsAppearance)) {
            compose.runOnUiThread { while (stack.size > 1) stack.removeAt(stack.lastIndex); stack.add(key) }
            save(name)
        }
        compose.runOnUiThread { slot.expanded = true }
        save("now-playing")
        runBlocking { settings.setNowPlayingStyle(NowPlayingStyle.Vinyl) }
        seekbar = SeekbarStyle.Waveform
        source = ThemeColorSourceUi.Ultraviolet
        mode = ThemeModeUi.Dark
        save("now-playing-dark")
    }

    /** What the song analysis would store for [song]: an intro, two drops with a break between them, and an outro. */
    private fun analysed(song: Song): SongShapeEntity {
        val bands = ByteArray(SongShape.MIN_POINTS * SongShape.BANDS) { b ->
            val point = b / SongShape.BANDS
            val at = song.durationMs * point / SongShape.MIN_POINTS
            val (bass, rest) = when {
                at < 20_000 || at >= 250_000 -> 120 to 195
                at in 62_000..<108_000 || at in 158_000..<215_000 -> 246 to 236
                at in 108_000..<158_000 -> 150 to 212
                else -> 222 to 222
            }
            val beat = (point * 7 % 5 + point * 3 % 4) * 3
            ((if (b % SongShape.BANDS == 0) bass else rest) - beat).toByte()
        }
        val moments = listOf(62_000L to SongMoment.Kind.Drop, 108_000L to SongMoment.Kind.Break, 158_000L to SongMoment.Kind.Drop)
        return SongShapeEntity(song.filePath, R128Info.fileSig(song.fileSize, song.lastModifiedMs), SongMoment.encode(moments.map { (at, kind) -> SongMoment(at, kind) }), song.durationMs, bands)
    }

    private fun savePicture(file: File) = compose.activityRule.scenario.onActivity { a ->
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
