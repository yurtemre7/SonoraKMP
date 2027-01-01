package de.yurtemre.sonora.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.shared.library.SmartListKind
import de.yurtemre.sonora.shared.model.HomeStyle
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.shared.library.SmartPlaylist
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.SmartPlaylistRepository
import de.yurtemre.sonora.testing.FakePlayback
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.navigation.*
import de.yurtemre.sonora.ui.theme.SonoraTheme
import java.io.File
import kotlin.math.roundToInt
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every screen of the app on a phone held sideways, and what is left after turning it. A screen is fine when it opens,
 * its scrolling part is high enough to use, and every button that does not scroll is on the screen as a whole.
 */
@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EveryScreenSidewaysTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val songs = (1L..40L).map { testSong(it, "Song $it").copy(album = "Album ${it % 6}", artist = "Artist ${it % 4}") }
    private lateinit var stack: NavBackStack<NavKey>
    private lateinit var slot: NowPlayingSlotState
    private lateinit var playlistId: String
    private lateinit var smartListId: String

    @Before fun setUp() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        startTestKoin(app, songs = songs, playback = FakePlayback(current = songs.first()))
        playlistId = runBlocking { GlobalContext.get().get<PlaylistRepository>().create("Road trip", songs.map { it.id }).id }
        smartListId = runBlocking { GlobalContext.get().get<SmartPlaylistRepository>().save(SmartPlaylist("", "Long songs", true, emptyList(), 0)).id }
    }
    @After fun tearDown() = stopKoin()

    private fun destinations(): List<NavKey> = listOf(
        Library, Album("Album 1", "Artist 1"), Artist("Artist 1"), Playlist(playlistId), Favorites, Folders(), GenresAndDecades,
        RecentlyPlayed, Podcasts, Recommended, JumpBack, SmartList(SmartListKind.entries.first().key), SmartRuleList(smartListId), WeeklyMix, Stats, Diary,
        YearInReview, Ledger, LedgerDuplicates, Settings, SettingsAppearance, SettingsNowPlaying, SettingsHomeLayout, SettingsPlayback,
        SettingsPrivacy, SettingsBackup, SettingsDeviceSync, DeviceSyncMixtape(playlistId, "Road trip", "For you", "Me"), SettingsInfo,
        SettingsLibrary, SettingsNames, SettingsLyrics, SettingsCleanup, SettingsTrash, SettingsFileAccess, SettingsAlbumLookup,
        SettingsCueSuggestions, AlbumLookupReview, SettingsSound, SettingsAnalysis, SettingsOutputProfiles, SettingsEqualizer, SettingsHeadphones,
        SettingsTimers, SettingsBattery, SettingsAlarm, SettingsGeneral, SettingsConnect, SettingsData, SettingsUpdates, SettingsOnline,
        Jam(), Jam(join = true), Changelog, Licenses, Diagnostics, DebugCaches, DrivingMode,
    )

    /** The licence list comes from a library built for a newer Java than the one the tests run on. */
    private val needsNewerJava = setOf<NavKey>(Licenses)

    @Test fun theListAboveHasEveryScreen() {
        val source = File("src/main/kotlin/de/yurtemre/sonora/ui/navigation/NavKeys.kt").readText()
        val declared = Regex("""@Serializable data (?:object|class) (\w+)""").findAll(source).map { it.groupValues[1] }.toSet()
        assertEquals(declared, destinations().map { it::class.simpleName }.toSet())
    }

    private fun windowSize() = app.resources.configuration.run { DpSize(screenWidthDp.dp, screenHeightDp.dp) }

    private fun show(startOnHome: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.onActivity { it.setShell(startOnHome) }
        settle()
    }

    private fun ComponentActivity.setShell(startOnHome: Boolean = false) {
        val size = WindowSizeClass.calculateFromSize(windowSize())
        setContent {
            SonoraTheme {
                stack = rememberNavBackStack(Library)
                slot = rememberNowPlayingSlotState()
                SonoraAppShell(size, LibraryTab.entries.first(), startOnHome = startOnHome, backStack = stack, nowPlaying = slot)
            }
        }
    }

    private fun settle() = repeat(5) {
        compose.mainClock.advanceTimeBy(300)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5)
    }

    private fun nodes(): List<SemanticsNode> {
        fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }
        return compose.onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { it.all() }
    }

    private fun SemanticsNode.name() =
        (config.getOrNull(SemanticsProperties.ContentDescription) ?: config.getOrNull(SemanticsProperties.Text)?.map { it.text })
            ?.joinToString()?.take(40) ?: "without a name"

    private fun SemanticsNode.scrolls() = config.contains(SemanticsActions.ScrollBy)
    private fun SemanticsNode.inScroller() = generateSequence(parent) { it.parent }.any { it.scrolls() }

    private fun problems(): List<String> {
        val density = app.resources.displayMetrics.density
        fun Float.dp() = (this / density).roundToInt()
        val all = nodes()
        val found = mutableListOf<String>()
        all.filter { n ->
            (n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { it.maxValue() } ?: 0f) > 0f && !n.inScroller()
        }.forEach {
            val height = it.boundsInRoot.height.dp()
            if (height < 120) found += "only $height dp to scroll in"
        }
        all.filter { it.config.contains(SemanticsActions.OnClick) && !it.inScroller() }.forEach {
            val seen = it.boundsInRoot
            val cut = maxOf(it.size.width - seen.width, it.size.height - seen.height)
            if (cut > 2) found += "\"${it.name()}\" is cut off: ${seen.width.dp()}x${seen.height.dp()} dp of ${it.size.width.toFloat().dp()}x${it.size.height.toFloat().dp()}"
        }
        if (all.none { it.config.contains(SemanticsProperties.Text) }) found += "is empty"
        return found.distinct()
    }

    private fun assertEveryScreenWorks() {
        show()
        val report = mutableListOf<String>()
        for (key in destinations() - needsNewerJava) {
            compose.runOnUiThread { while (stack.size > 1) stack.removeAt(stack.lastIndex); if (key != Library) stack.add(key) }
            settle()
            problems().forEach { report += "$key: $it" }
        }
        assertTrue(report.joinToString("\n", "\n"), report.isEmpty())
    }

    @Test @Config(qualifiers = "w952dp-h427dp-land-mdpi") fun onALargePhone() = assertEveryScreenWorks()
    @Test @Config(qualifiers = "w640dp-h340dp-land-mdpi") fun onASmallPhone() = assertEveryScreenWorks()
    @Test @Config(qualifiers = "w360dp-h640dp-port-mdpi") fun onASmallPhoneUpright() = assertEveryScreenWorks()
    @Test @Config(qualifiers = "w800dp-h360dp-land-mdpi", fontScale = 1.5f) fun withLargeText() = assertEveryScreenWorks()

    /** Every style of Home, and before them the choice between the styles. */
    private fun assertHomeWorks() {
        val settings = GlobalContext.get().get<SettingsRepository>()
        show(startOnHome = true)
        val report = mutableListOf<String>()
        for (style in listOf(null) + HomeStyle.entries) {
            runBlocking { style?.let { settings.setHomeStyle(it) } }
            repeat(3) { settle() }
            problems().forEach { report += "${style ?: "the choice"}: $it" }
        }
        assertTrue(report.joinToString("\n", "\n"), report.isEmpty())
    }

    @Test @Config(qualifiers = "w800dp-h360dp-land-mdpi") fun homeWorksToo() = assertHomeWorks()
    @Test @Config(qualifiers = "w568dp-h320dp-land-mdpi") fun homeWorksOnTheSmallestPhone() = assertHomeWorks()
    @Test @Config(qualifiers = "w320dp-h568dp-port-mdpi") fun homeWorksOnTheSmallestPhoneUpright() = assertHomeWorks()
    @Test @Config(qualifiers = "w360dp-h740dp-port-mdpi", fontScale = 2f) fun homeWorksWithTheLargestText() = assertHomeWorks()
    @Test @Config(qualifiers = "w740dp-h360dp-land-mdpi", fontScale = 2f) fun homeWorksSidewaysWithTheLargestText() = assertHomeWorks()
    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun homeWorksOnATablet() = assertHomeWorks()
    @Test @Config(qualifiers = "ja-w360dp-h740dp-port-mdpi") fun homeWorksInJapanese() = assertHomeWorks()
    @Test @Config(qualifiers = "tr-w360dp-h740dp-port-mdpi") fun homeWorksInTurkish() = assertHomeWorks()

    // ---- turning the phone ----

    /** Android closes the screen and opens it again in the other direction. */
    private fun turn(to: String) {
        RuntimeEnvironment.setQualifiers(to)
        // Like the app, the new activity shows its content while it is created: `retain` gives up what is not asked for then.
        val showOnCreate = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = (activity as ComponentActivity).setShell()
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        app.registerActivityLifecycleCallbacks(showOnCreate)
        try { compose.activityRule.scenario.recreate() } finally { app.unregisterActivityLifecycleCallbacks(showOnCreate) }
        settle()
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-mdpi") fun everyScreenStaysOpen() {
        show()
        val lost = mutableListOf<String>()
        for (key in destinations() - needsNewerJava - Library) {
            compose.runOnUiThread { while (stack.size > 1) stack.removeAt(stack.lastIndex); stack.add(key) }
            settle()
            turn("w891dp-h411dp-land-mdpi")
            if (stack.toList() != listOf(Library, key)) lost += "$key, sideways: ${stack.toList()}"
            turn("w411dp-h891dp-port-mdpi")
            if (stack.toList() != listOf(Library, key)) lost += "$key, upright again: ${stack.toList()}"
        }
        assertEquals(emptyList<String>(), lost)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-mdpi") fun thePlayerStaysOpen() {
        show()
        compose.runOnUiThread { slot.expanded = true }
        settle()
        for (to in listOf("w891dp-h411dp-land-mdpi", "w411dp-h891dp-port-mdpi")) {
            turn(to)
            assertTrue(to, slot.expanded)
            assertEquals(to, 1, compose.onAllNodes(hasContentDescription(app.getString(R.string.np_next))).fetchSemanticsNodes().size)
            assertEquals(to, emptyList<String>(), problems())
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-mdpi") fun thePulledRecordStaysOut() {
        runBlocking { GlobalContext.get().get<SettingsRepository>().setHomeStyle(HomeStyle.Shelf) }
        show(startOnHome = true)
        fun out() = nodes().filter { it.config.getOrNull(SemanticsProperties.Selected) == true }.map { it.name() }.filter { it.startsWith("Album ") }
        val end = System.currentTimeMillis() + 10_000
        while (out().isEmpty() && System.currentTimeMillis() < end) settle()
        val first = out().single()
        val other = nodes().map { it.name() }.first { it.startsWith("Album ") && it != first && it.contains(", ") }
        compose.onAllNodes(hasContentDescription(other, substring = true) and hasClickAction()).onFirst().performClick()
        settle()
        assertEquals(listOf(other), out())
        for (to in listOf("w891dp-h411dp-land-mdpi", "w411dp-h891dp-port-mdpi")) {
            turn(to)
            assertEquals(to, listOf(other), out())
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-mdpi") fun aListStaysWhereItWas() {
        show()
        compose.runOnUiThread { stack.add(Playlist(playlistId)) }
        settle()
        repeat(4) { settle() }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(25)
        settle()
        fun onScreen() = nodes().filter { it.boundsInRoot.height > 0 }.map { it.name() }.filter { it.startsWith("Song ") }
        val before = onScreen()
        assertTrue("$before", before.size > 3)
        turn("w891dp-h411dp-land-mdpi")
        assertTrue("$before, then ${onScreen()}", onScreen().any { it in before })
    }

    // ---- turning a tablet: one pane upright, two panes sideways ----

    private val tabletUpright = "w800dp-h1280dp-port-mdpi"
    private val tabletSideways = "w1280dp-h800dp-land-mdpi"

    private fun open(key: NavKey) {
        compose.runOnUiThread { stack.add(key) }
        repeat(5) { settle() }
    }

    /** The song rows on the screen, inside the part of the window from [from] dp on. */
    private fun songRows(from: Int = 0) = nodes()
        .filter { it.boundsInRoot.height > 0 && it.boundsInRoot.left >= from }.map { it.name() }.filter { it.startsWith("Song ") }

    private fun row(title: String) = hasContentDescription("$title by", substring = true) and hasClickAction()

    private fun assertSamePlace(before: List<String>, now: List<String>) {
        assertTrue("$before", before.size > 3)
        assertTrue("$before, then $now", before.first() in now)
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun aTabletKeepsThePlaceInAnOpenList() {
        show()
        open(Playlist(playlistId))
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        settle()
        val before = songRows()
        turn(tabletSideways)
        // The library is on the left, the playlist on the right.
        assertSamePlace(before, songRows(from = 400))
        turn(tabletUpright)
        assertSamePlace(before, songRows())
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun aTabletKeepsThePlaceInTheLibrary() {
        show()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        settle()
        val before = songRows()
        turn(tabletSideways)
        assertSamePlace(before, songRows())
        turn(tabletUpright)
        assertSamePlace(before, songRows())
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun aTabletKeepsThePlaceInTheLibraryBehindAnOpenScreen() {
        show()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        settle()
        val before = songRows()
        open(Settings)
        turn(tabletSideways)
        assertSamePlace(before, songRows())
        turn(tabletUpright)
        compose.runOnUiThread { stack.removeAt(stack.lastIndex) }
        repeat(3) { settle() }
        assertSamePlace(before, songRows())
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun openingASecondPaneKeepsThePlaceInTheLibrary() {
        show()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        settle()
        val before = songRows()
        open(Settings)
        assertSamePlace(before, songRows())
        compose.runOnUiThread { stack.removeAt(stack.lastIndex) }
        repeat(3) { settle() }
        assertSamePlace(before, songRows())
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun aTabletKeepsTheSelection() {
        show()
        open(Playlist(playlistId))
        compose.onNode(row("Song 3")).performSemanticsAction(SemanticsActions.OnLongClick)
        settle()
        compose.onNodeWithText(app.getString(R.string.home2_select)).performScrollTo().performClick()
        repeat(3) { settle() }
        compose.onNode(row("Song 5")).performClick()
        settle()
        val two = app.getString(R.string.selected_count, 2)
        compose.onNodeWithText(two).assertExists()
        for (to in listOf(tabletSideways, tabletUpright)) {
            turn(to)
            assertEquals(to, 1, compose.onAllNodes(hasText(two)).fetchSemanticsNodes().size)
        }
    }

    /** Opens the tag editor from the menu that is open, types a title and turns the tablet there and back. */
    private fun assertTypedTagsSurvive() {
        compose.onNodeWithText(app.getString(R.string.tag_edit_action)).performScrollTo().performClick()
        fun waitFor(what: SemanticsMatcher) {
            repeat(40) { if (compose.onAllNodes(what).fetchSemanticsNodes().isEmpty()) settle() }
            compose.onNode(what).assertExists()
        }
        val notNow = hasText(app.getString(R.string.storage_access_not_now))
        waitFor(notNow)
        compose.onNode(notNow).performClick()
        val title = hasSetTextAction() and hasText(app.getString(R.string.sheets_info_title_label))
        waitFor(title and isEnabled())
        compose.onNode(title).performTextReplacement("Typed title")
        settle()
        for (to in listOf(tabletSideways, tabletUpright)) {
            turn(to)
            waitFor(title and hasText("Typed title"))
        }
    }

    private fun realFile(): Song {
        val file = File(app.filesDir, "music/tone.mp3").apply { parentFile!!.mkdirs() }
        File("../shared/src/androidHostTest/resources/tags/tone.mp3").copyTo(file, overwrite = true)
        return songs.first().copy(filePath = file.path)
    }

    private fun openMenu(title: String) {
        compose.onNode(row(title)).performSemanticsAction(SemanticsActions.OnLongClick)
        repeat(3) { settle() }
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun aTabletKeepsTagsTypedInTheLibrary() {
        startTestKoin(app, songs = listOf(realFile()))
        show()
        openMenu("Song 1")
        assertTypedTagsSurvive()
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun aTabletKeepsTagsTypedInAnOpenScreen() {
        startTestKoin(app, songs = listOf(realFile()))
        show()
        open(Album("Album 1", "Artist 1"))
        openMenu("Song 1")
        assertTypedTagsSurvive()
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun aTabletKeepsTagsTypedInUpNext() {
        val song = realFile()
        startTestKoin(app, songs = listOf(song), playback = FakePlayback(current = song).apply {
            queue.value = QueueUiState(listOf(QueueItemUi(1, song)), currentIndex = 0)
        })
        show()
        openUpNext()
        openMenu("Song 1")
        assertTypedTagsSurvive()
    }

    private val upNext = (hasText(app.getString(R.string.np_view_up_next)) or hasContentDescription(app.getString(R.string.np_view_up_next))) and hasClickAction()

    private fun openUpNext() {
        compose.runOnUiThread { slot.expanded = true }
        repeat(3) { settle() }
        compose.onNode(upNext).performClick()
        repeat(3) { settle() }
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun aTabletKeepsTheOpenPlayerView() {
        show()
        openUpNext()
        fun selected() = compose.onAllNodes(upNext and isOn()).fetchSemanticsNodes().size
        assertEquals(1, selected())
        for (to in listOf(tabletSideways, tabletUpright)) {
            turn(to)
            assertEquals(to, 1, selected())
        }
    }
}
