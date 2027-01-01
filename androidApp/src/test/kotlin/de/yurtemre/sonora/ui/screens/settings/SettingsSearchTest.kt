package de.yurtemre.sonora.ui.screens.settings

import android.app.Application
import android.content.res.Configuration
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.navigation3.runtime.NavKey
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import de.yurtemre.sonora.R
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.navigation.SettingsAnalysis
import de.yurtemre.sonora.ui.navigation.SettingsAppearance
import de.yurtemre.sonora.ui.navigation.SettingsBackup
import de.yurtemre.sonora.ui.navigation.SettingsCleanup
import de.yurtemre.sonora.ui.navigation.SettingsConnect
import de.yurtemre.sonora.ui.navigation.SettingsData
import de.yurtemre.sonora.ui.navigation.SettingsEqualizer
import de.yurtemre.sonora.ui.navigation.SettingsGeneral
import de.yurtemre.sonora.ui.navigation.SettingsHeadphones
import de.yurtemre.sonora.ui.navigation.SettingsInfo
import de.yurtemre.sonora.ui.navigation.SettingsLibrary
import de.yurtemre.sonora.ui.navigation.SettingsLyrics
import de.yurtemre.sonora.ui.navigation.SettingsNames
import de.yurtemre.sonora.ui.navigation.SettingsNowPlaying
import de.yurtemre.sonora.ui.navigation.SettingsOnline
import de.yurtemre.sonora.ui.navigation.SettingsPlayback
import de.yurtemre.sonora.ui.navigation.SettingsSound
import de.yurtemre.sonora.ui.navigation.SettingsTimers
import de.yurtemre.sonora.ui.navigation.SettingsTrash
import de.yurtemre.sonora.ui.navigation.SettingsUpdates
import de.yurtemre.sonora.ui.screens.settings.appearance.SettingsAppearanceRoute
import de.yurtemre.sonora.ui.screens.settings.appearance.SettingsNowPlayingRoute
import de.yurtemre.sonora.ui.screens.settings.backup.SettingsBackupRoute
import de.yurtemre.sonora.ui.screens.settings.connect.SettingsConnectRoute
import de.yurtemre.sonora.ui.screens.settings.data.SettingsDataRoute
import de.yurtemre.sonora.ui.screens.settings.general.SettingsGeneralRoute
import de.yurtemre.sonora.ui.screens.settings.info.SettingsInfoRoute
import de.yurtemre.sonora.ui.screens.settings.info.SettingsUpdatesRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsAnalysisRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsCleanupRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsLibraryRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsLyricsRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsNamesRoute
import de.yurtemre.sonora.ui.screens.settings.online.SettingsOnlineRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsEqualizerRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsHeadphonesRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsPlaybackRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsSoundRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsTimersRoute
import de.yurtemre.sonora.ui.theme.SonoraTheme
import de.yurtemre.sonora.shared.settings.SettingsRepository
import java.util.Locale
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

/** SET-13: the search finds every setting, and every setting it finds is where it says. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h5000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsSearchTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, androidx.work.Configuration.Builder().build())
        startTestKoin(app, songs = listOf(testSong(1, "One")))
    }
    @After fun tearDown() = stopKoin()

    private fun search(query: String, language: String = "en"): List<SettingsEntry> {
        val config = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
        val res = app.createConfigurationContext(config).resources
        return searchSettings(query) { res.getString(it) }
    }

    @Test fun findsByNameDescriptionAndPage() {
        assertEquals(R.string.settings_skip_silence, search("skip sil").first().title)
        assertTrue("a word of the description", search("deleted").any { it.opens == SettingsTrash })
        val headphones = search("headphones")
        assertEquals("the page before what is on it", SettingsHeadphones, headphones.first().opens)
        assertTrue("what is on the page", headphones.any { it.title == R.string.crossfeed_title })
        assertEquals(emptyList<SettingsEntry>(), search("   "))
        assertEquals(emptyList<SettingsEntry>(), search("qqqqqqq"))
    }

    @Test fun everySettingIsFoundByItsNameInEveryLanguage() {
        for (language in listOf("en", "ja", "tr")) {
            val config = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
            val res = app.createConfigurationContext(config).resources
            val lost = SettingsIndex.filter { e -> search(res.getString(e.title), language).none { it === e } }
            assertEquals(language, emptyList<String>(), lost.map { res.getString(it.title) })
        }
    }

    @Test fun aResultOpensItsPageAndBackCloses() {
        val opened = mutableListOf<NavKey>()
        compose.setContent { SonoraTheme { SettingsRoute(onBack = {}, onNavigate = { opened += it }) } }
        val hint = app.getString(R.string.settings_search_hint)
        compose.onNodeWithText(hint).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("skip silence")
        compose.onNodeWithText(app.getString(R.string.settings_skip_silence)).performClick()
        assertEquals(listOf<NavKey>(SettingsPlayback), opened)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText(app.getString(R.string.settings_appearance_title)).assertExists()
        compose.onNodeWithText(hint).performClick()
        compose.onAllNodesWithText("skip silence").fetchSemanticsNodes().let { assertEquals("a new search is empty", 0, it.size) }
    }

    @Test fun nothingFoundSaysSo() {
        compose.setContent { SonoraTheme { SettingsRoute(onBack = {}) } }
        compose.onNodeWithText(app.getString(R.string.settings_search_hint)).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("qqqqqqq")
        compose.onNodeWithText(app.getString(R.string.songs_no_results_title)).assertExists()
    }

    private val pages: Map<NavKey, @Composable () -> Unit> = mapOf(
        SettingsAppearance to { SettingsAppearanceRoute({}) },
        SettingsNowPlaying to { SettingsNowPlayingRoute({}) },
        SettingsGeneral to { SettingsGeneralRoute({}) },
        SettingsPlayback to { SettingsPlaybackRoute({}) },
        SettingsSound to { SettingsSoundRoute({}) },
        SettingsEqualizer to { SettingsEqualizerRoute({}) },
        SettingsHeadphones to { SettingsHeadphonesRoute({}) },
        SettingsTimers to { SettingsTimersRoute({}) },
        SettingsLibrary to { SettingsLibraryRoute({}) },
        SettingsNames to { SettingsNamesRoute({}) },
        SettingsLyrics to { SettingsLyricsRoute({}) },
        SettingsAnalysis to { SettingsAnalysisRoute({}) },
        SettingsCleanup to { SettingsCleanupRoute({}) },
        SettingsConnect to { SettingsConnectRoute({}) },
        SettingsOnline to { SettingsOnlineRoute({}) },
        SettingsBackup to { SettingsBackupRoute({}) },
        SettingsData to { SettingsDataRoute({}) },
        SettingsUpdates to { SettingsUpdatesRoute({}) },
        SettingsInfo to { SettingsInfoRoute({}) },
    )

    /** Moving or removing a setting without telling the search fails here. */
    @Test fun everySettingIsOnThePageItNames() {
        // These rows wait behind a switch on their page.
        runBlocking { GlobalContext.get().get<SettingsRepository>().setParametricEqEnabled(true) }
        var page by mutableStateOf<NavKey>(SettingsAppearance)
        compose.mainClock.autoAdvance = false // the Now playing preview never rests
        compose.setContent { SonoraTheme { androidx.compose.runtime.key(page) { pages.getValue(page)() } } }
        val missing = mutableListOf<String>()
        val bySheet = SettingsIndex.filter { it.page != null }.groupBy { it.shownOn }
        assertEquals("pages with settings that this test does not open", emptySet<NavKey>(), bySheet.keys - pages.keys)
        for ((key, entries) in bySheet) {
            compose.runOnUiThread { page = key }
            repeat(5) { compose.mainClock.advanceTimeBy(200); shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
            for (e in entries) {
                val title = app.getString(e.title)
                if (compose.onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) missing += "$key: $title"
            }
        }
        assertEquals(emptyList<String>(), missing)
    }
}
