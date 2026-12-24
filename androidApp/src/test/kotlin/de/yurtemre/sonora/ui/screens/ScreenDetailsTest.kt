package de.yurtemre.sonora.ui.screens

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.alarm.RingContent
import de.yurtemre.sonora.alarm.RingingAlarm
import de.yurtemre.sonora.shared.alarm.Alarm
import de.yurtemre.sonora.shared.audio.eq.EqEditor
import de.yurtemre.sonora.shared.audio.eq.EqProfile
import de.yurtemre.sonora.shared.model.LyricLine
import de.yurtemre.sonora.shared.model.Lyrics
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.shared.stats.HomeGlance
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.screens.driving.FavoriteButton
import de.yurtemre.sonora.ui.screens.home.HomeHeader
import de.yurtemre.sonora.ui.screens.home.HomeTabState
import de.yurtemre.sonora.ui.screens.home.SearchField
import de.yurtemre.sonora.ui.screens.home.dashboard.StatsGlanceCard
import de.yurtemre.sonora.ui.screens.home.tabs.PlaylistsTab
import de.yurtemre.sonora.ui.screens.nowplaying.CoverTapArea
import de.yurtemre.sonora.ui.screens.nowplaying.LiveLines
import de.yurtemre.sonora.ui.screens.nowplaying.PlayerActions
import de.yurtemre.sonora.ui.screens.nowplaying.SyncedLyrics
import de.yurtemre.sonora.ui.screens.nowplaying.sheets.RateSlider
import de.yurtemre.sonora.ui.screens.nowplaying.sheets.SleepTimerSheet
import de.yurtemre.sonora.ui.screens.settings.alarm.AlarmEditorSheet
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsEqualizerRoute
import de.yurtemre.sonora.ui.screens.smartlist.SmartPlaylistEditorSheet
import de.yurtemre.sonora.ui.screens.update.RateLimitDialog
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** App review U-12 to U-27: names for TalkBack, input that is not lost, and content that fits small windows. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ScreenDetailsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @After fun tearDown() = stopKoin()

    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)
    private fun show(content: @Composable () -> Unit) = compose.setContent { SonoraTheme { content() } }
    private val noActions = PlayerActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})

    /** A window as low as the text of a phone held sideways leaves it (Robolectric draws letters a few pixels high). */
    private fun showLow(content: @Composable () -> Unit) = show { Box(Modifier.fillMaxWidth().height(200.dp)) { content() } }

    private fun clickLabel(label: String) = SemanticsMatcher("click label is $label") {
        it.config.getOrNull(SemanticsActions.OnClick)?.label == label
    }

    // U-12
    @Test fun theCoverSaysWhatItIsAndWhatATapDoes() {
        startTestKoin(app)
        show { CoverTapArea(testSong(1, "One"), noActions, immersive = false, lyricsOnArt = false, artLyrics = {}, Modifier.fillMaxSize()) }
        compose.onNodeWithContentDescription(text(R.string.cd_album_art, "Album"))
            .assert(clickLabel(text(R.string.np_immersive_enter)))
    }

    // U-13
    @Test fun theSmartPlaylistEditorAsksBeforeItThrowsInputAway() {
        var dismissed = 0
        show { SmartPlaylistEditorSheet(null, onDismiss = { dismissed++ }, onSave = {}) }
        compose.onNode(hasSetTextAction() and hasText(text(R.string.rules_name_label))).performTextInput("Loud")
        compose.onNodeWithText(text(R.string.cancel)).performScrollTo().performClick()
        compose.onNodeWithText(text(R.string.tag_edit_discard_title)).assertIsDisplayed()
        assertEquals(0, dismissed)
        compose.onNodeWithText(text(R.string.tag_edit_discard_confirm)).performClick()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test fun anUntouchedSmartPlaylistEditorJustCloses() {
        var dismissed = 0
        show { SmartPlaylistEditorSheet(null, onDismiss = { dismissed++ }, onSave = {}) }
        compose.onNodeWithText(text(R.string.cancel)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test fun theSmartPlaylistEditorKeepsItsInputWhenThePhoneIsTurned() {
        val turned = StateRestorationTester(compose)
        turned.setContent { SonoraTheme { SmartPlaylistEditorSheet(null, onDismiss = {}, onSave = {}) } }
        compose.onNode(hasSetTextAction() and hasText(text(R.string.rules_name_label))).performTextInput("Loud")
        compose.onNode(hasSetTextAction() and hasText(text(R.string.rule_value_label))).performTextInput("Metal")
        turned.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Loud").assertExists()
        compose.onNodeWithText("Metal").assertExists()
    }

    @Test fun theAlarmEditorAsksAndKeepsItsInput() {
        var dismissed = 0
        val turned = StateRestorationTester(compose)
        turned.setContent {
            SonoraTheme {
                AlarmEditorSheet(Alarm("1", 7, 0), isNew = true, emptyList(), emptyList(), onSave = {}, onDelete = null, onDismiss = { dismissed++ })
            }
        }
        compose.onNode(hasSetTextAction() and hasText(text(R.string.alarm_label))).performScrollTo().performTextInput("Work")
        turned.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Work").assertExists()
        compose.onNodeWithText(text(R.string.cancel)).performScrollTo().performClick()
        compose.onNodeWithText(text(R.string.tag_edit_discard_title)).assertIsDisplayed()
        assertEquals(0, dismissed)
    }

    // U-15
    @Test fun aRingingAlarmCanBeDismissedOnAPhoneHeldSideways() {
        showLow { RingContent(RingingAlarm("1", 7, 0, "Time to get up for work", 9), onSnooze = {}, onDismiss = {}) }
        for (label in listOf(text(R.string.alarm_action_dismiss), text(R.string.alarm_ring_snooze_for, 9))) {
            compose.onNodeWithText(label).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        }
    }

    // U-16
    @Test fun speedAndPitchSlidersSayWhatTheyAreAndWhereTheyStand() {
        show { RateSlider(Icons.Rounded.Speed, "Speed", 1.25f, enabled = true, onCommit = {}) }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress) and hasContentDescription("Speed"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(R.string.effects_speed_pitch_value, "1.25")))
    }

    @Test fun theSleepTimerSliderSaysWhatItIs() {
        startTestKoin(app)
        show { SleepTimerSheet(onDismiss = {}) }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress) and hasContentDescription(text(R.string.sleep_custom_slider)))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(R.string.sleep_preset_minutes, 20)))
    }

    // U-17
    @Test fun theLibraryMenuLeadsHome() {
        startTestKoin(app)
        var home = 0
        show {
            HomeHeader(LibraryTab.Songs, HomeTabState(LibraryTab.Songs), false, false, "", {}, {}, {}, {}, {}, {}, {}, {}, {}, onHome = { home++ })
        }
        compose.onNodeWithContentDescription(text(R.string.cd_more_options)).performClick()
        compose.onNodeWithText(text(R.string.home_title)).performClick()
        compose.runOnIdle { assertEquals(1, home) }
    }

    // U-18
    @Test fun thePlaylistsTabScrollsWithoutPlaylists() {
        startTestKoin(app, songs = listOf(testSong(1, "One")))
        showLow { PlaylistsTab(HomeTabState(LibraryTab.Playlists, loaded = true), SnackbarHostState(), {}, {}, {}, {}) }
        compose.onNodeWithText(text(R.string.library_import_m3u)).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(40.dp)
    }

    // U-20
    @Test fun theSearchFieldTakesTheKeyboardOnlyWhenItOpens() {
        val back = StateRestorationTester(compose)
        back.setContent { SonoraTheme { SearchField("one", {}, {}) } }
        compose.onNode(hasSetTextAction()).assertIsFocused()
        back.emulateSavedInstanceStateRestore()
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    // U-22
    private val lyrics = Lyrics(listOf(LyricLine(0, "First"), LyricLine(5_000, "Second"), LyricLine(9_000, "Third")), isSynchronized = true)

    @Test fun lyricsOnTheCoverDoNotTalkOverTheMusic() {
        show { LiveLines(lyrics) { 5_500 } }
        compose.onNodeWithText("Second").assertExists()
        assertTrue(compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).fetchSemanticsNodes().isEmpty())
    }

    @Test fun theLyricsListSaysWhichLineIsSung() {
        startTestKoin(app)
        show { SyncedLyrics(lyrics, { 5_500 }, {}, testSong(1, "One"), fromLrclib = false, Modifier.fillMaxSize()) }
        val current = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(R.string.lyrics_line_current))
        compose.onNode(current).assert(hasText("Second"))
    }

    // U-27
    @Test fun resettingTheEqualizerCanBeUndone() {
        startTestKoin(app)
        val settings = GlobalContext.get().get<SettingsRepository>()
        val stored = EqEditor.toText(EqEditor.add(EqProfile()))
        runBlocking { settings.setParametricEqEnabled(true); settings.setParametricEqProfile(stored) }
        fun now() = runBlocking { settings.settings.first().parametricEqProfile }
        show { SettingsEqualizerRoute(onBack = {}) }
        val reset = text(R.string.eq_reset_title)
        compose.waitUntilAtLeastOneExists(hasScrollToIndexAction(), 5_000)
        compose.waitUntil(5_000) { runCatching { compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(reset)) }.isSuccess }
        compose.onNodeWithText(reset).performClick()
        compose.waitUntil(5_000) { now() == null }
        compose.waitUntilAtLeastOneExists(hasText(text(R.string.eq_reset_undo)), 5_000)
        compose.onNodeWithText(text(R.string.eq_reset_undo)).performClick()
        compose.waitUntil(5_000) { now() == stored }
    }

    @Test fun aLinkWithoutABrowserIsNoCrash() {
        shadowOf(app).checkActivities(true) // as on a phone: nothing can open it
        var closed = 0
        show { RateLimitDialog(resetAtMs = 0, onDismiss = { closed++ }) }
        compose.onNodeWithText(text(R.string.update_action_browser)).performClick()
        compose.runOnIdle { assertEquals(1, closed) }
        assertEquals(text(R.string.settings_link_failed), ShadowToast.getTextOfLatestToast())
    }

    @Test fun theStatisticsCardKeepsItsNumbersForTalkBack() {
        show { StatsGlanceCard(HomeGlance(songCount = 1234, plays = 56, listenedMs = 3_600_000, topArtist = "Nina", favorite = null, favoritePlays = 0), onOpenStats = {}) }
        compose.onNode(clickLabel(text(R.string.home_card_stats_open))).assert(hasText("Nina")).assert(hasText("56"))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
    }

    @Test fun theDrivingFavouriteSaysWhatItDoes() {
        var fav by mutableStateOf(false)
        show { FavoriteButton(isFav = fav, onClick = { fav = !fav }, sizeDp = 56, iconDp = 28) }
        compose.onNodeWithContentDescription(text(R.string.add_to_favorites)).performClick()
        compose.onNodeWithContentDescription(text(R.string.remove_from_favorites)).assertExists()
    }
}
