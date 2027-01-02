package de.yurtemre.sonora.ui.screens.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.navigation.DebugCaches
import de.yurtemre.sonora.ui.navigation.Diagnostics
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
import de.yurtemre.sonora.ui.navigation.SettingsUpdates
import de.yurtemre.sonora.ui.navigation.Stats
import de.yurtemre.sonora.ui.screens.nowplaying.ignoresBackdrop
import de.yurtemre.sonora.ui.screens.settings.appearance.SettingsAppearanceRoute
import de.yurtemre.sonora.ui.screens.settings.appearance.SettingsNowPlayingRoute
import de.yurtemre.sonora.ui.screens.settings.general.SettingsGeneralRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsAnalysisRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsCleanupRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsLibraryRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsLyricsRoute
import de.yurtemre.sonora.ui.screens.settings.library.SettingsNamesRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsHeadphonesRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsPlaybackRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsSoundRoute
import de.yurtemre.sonora.ui.screens.settings.playback.SettingsTimersRoute
import de.yurtemre.sonora.ui.theme.SonoraTheme
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.testing.FakeLibrary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The settings map (DESIGN §6c): every topic opens its page, and every setting is on the page it belongs to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h5000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text widths
class SettingsMapTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, androidx.work.Configuration.Builder().build())
        startTestKoin(app, songs = listOf(testSong(1, "One")))
    }
    @After fun tearDown() = stopKoin()

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { SonoraTheme { content() } }
        compose.waitForIdle()
    }

    private fun assertShows(vararg ids: Int) {
        val missing = ids.filter { compose.onAllNodesWithText(app.getString(it), useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        assertEquals(emptyList<String>(), missing.map { app.getString(it) })
    }

    @Test fun everyTopicOpensItsPage() {
        val opened = mutableListOf<NavKey>()
        show { SettingsRoute(onBack = {}, onNavigate = { opened += it }) }
        val topics = listOf(
            R.string.settings_appearance_title to SettingsAppearance,
            R.string.settings_section_now_playing to SettingsNowPlaying,
            R.string.settings_section_general to SettingsGeneral,
            R.string.playback to SettingsPlayback,
            R.string.settings_hub_sound_title to SettingsSound,
            R.string.settings_hub_equalizer_title to SettingsEqualizer,
            R.string.settings_section_headphones to SettingsHeadphones,
            R.string.settings_hub_timers_title to SettingsTimers,
            R.string.settings_section_library to SettingsLibrary,
            R.string.settings_library_artists_header to SettingsNames,
            R.string.settings_library_lyrics_header to SettingsLyrics,
            R.string.settings_section_analysis to SettingsAnalysis,
            R.string.settings_hub_cleanup_title to SettingsCleanup,
            R.string.settings_stats_title to Stats,
            R.string.settings_hub_connect_title to SettingsConnect,
            R.string.online_title to SettingsOnline,
            R.string.settings_backup_title to SettingsBackup,
            R.string.settings_hub_data_title to SettingsData,
            R.string.settings_updates_title to SettingsUpdates,
            R.string.settings_info_title to SettingsInfo,
            R.string.diagnostics_title to Diagnostics,
            R.string.settings_debug_title to DebugCaches,
        )
        topics.forEach { (title, _) -> compose.onNodeWithText(app.getString(title)).performClick() }
        assertEquals(topics.map { it.second }, opened)
    }

    @Test fun appearance() {
        show { SettingsAppearanceRoute({}) }
        assertShows(R.string.settings_theme_mode, R.string.settings_amoled_title, R.string.settings_color_source)
    }

    @Test fun nowPlaying() {
        // The live preview's wavy seek bar never rests, so the clock is stepped by hand.
        compose.mainClock.autoAdvance = false
        compose.setContent { SonoraTheme { SettingsNowPlayingRoute({}) } }
        compose.mainClock.advanceTimeBy(500)
        assertShows(R.string.np_ctrl_seekbar_title, R.string.settings_visualizer, R.string.np_ctrl_actions_title)
    }

    @Test fun backgroundIsOfferedOnlyForStylesThatShowIt() {
        compose.mainClock.autoAdvance = false
        compose.setContent { SonoraTheme { SettingsNowPlayingRoute({}) } }
        val settings = GlobalContext.get().get<SettingsRepository>()
        NowPlayingStyle.entries.forEach { style ->
            runBlocking { settings.setNowPlayingStyle(style) }
            val expected = if (style.ignoresBackdrop) 0 else 1
            fun rows() = compose.onAllNodesWithText(app.getString(R.string.settings_backdrop_title), useUnmergedTree = true).fetchSemanticsNodes().size
            var tries = 0
            while (rows() != expected && tries++ < 50) {
                Thread.sleep(10)
                compose.mainClock.advanceTimeBy(100)
            }
            assertEquals(style.name, expected, rows())
        }
    }

    @Test fun general() {
        show { SettingsGeneralRoute({}) }
        assertShows(
            R.string.settings_language_title, R.string.settings_start_page, R.string.home_layout_title,
            R.string.settings_swipe_right, R.string.settings_swipe_left, R.string.settings_notification_action_title,
        )
    }

    @Test fun playback() {
        show { SettingsPlaybackRoute({}) }
        assertShows(
            R.string.settings_fade_songs, R.string.settings_overlap_crossfade, R.string.settings_skip_silence,
            R.string.settings_smart_shuffle, R.string.settings_record_flip_pause, R.string.settings_restore_last,
            R.string.settings_remember_position, R.string.settings_keep_playing, R.string.settings_pause_on_duck,
            R.string.settings_battery_title,
        )
    }

    @Test fun sound() {
        show { SettingsSoundRoute({}) }
        assertShows(
            R.string.settings_replay_gain, R.string.settings_replay_gain_preamp, R.string.settings_hi_res_title,
            R.string.settings_measure_loudness_title, R.string.settings_song_effects_title,
        )
    }

    @Test fun analysis() {
        show { SettingsAnalysisRoute({}) }
        assertShows(
            R.string.settings_loudness_now_title, R.string.analysis_retry_title, R.string.analysis_start_over_title,
            R.string.settings_loudness_scan_title, R.string.analysis_moments_title, R.string.moment_part_about, R.string.moment_outro_about,
        )
    }

    @Test fun headphones() {
        show { SettingsHeadphonesRoute({}) }
        assertShows(
            R.string.settings_pause_on_disconnect, R.string.settings_resume_on_connect, R.string.settings_headset_double,
            R.string.settings_headset_triple, R.string.crossfeed_title, R.string.mfx_bluetooth_patch, R.string.output_profiles_title,
        )
    }

    @Test fun timers() {
        show { SettingsTimersRoute({}) }
        assertShows(R.string.settings_sleep_default, R.string.settings_sleep_fade, R.string.settings_finish_song, R.string.alarm_section_alarms)
    }

    @Test fun library() {
        show { SettingsLibraryRoute({}) }
        assertShows(
            R.string.settings_library_exclude_folder, R.string.settings_library_min_length, R.string.settings_library_nomedia,
            R.string.settings_hidden_songs_title, R.string.settings_library_cue_scan, R.string.settings_library_cue_single_file,
            R.string.settings_library_m3u_relative,
        )
    }

    /** A rule changed while the library syncs would else count only after the next sync. */
    @Test fun aSettingChangedDuringASyncIsSyncedToo() {
        val library = GlobalContext.get().get<LibraryRepository>() as FakeLibrary
        library.scanning = CompletableDeferred()
        show { SettingsLibraryRoute({}) }
        fun toggle(times: Int) {
            compose.onNodeWithText(app.getString(R.string.settings_library_nomedia)).performClick()
            compose.waitUntil(5_000) { library.syncs == times }
        }
        toggle(1)
        toggle(2)
        library.scanning!!.complete(Unit)
    }

    @Test fun names() {
        show { SettingsNamesRoute({}) }
        assertShows(
            R.string.settings_filter_features, R.string.settings_filter_artist, R.string.settings_filter_video_tags,
            R.string.settings_library_artist_delims, R.string.settings_library_artist_exceptions,
            R.string.settings_local_artist_images, R.string.settings_library_genre_split,
        )
    }

    @Test fun lyrics() {
        show { SettingsLyricsRoute({}) }
        assertShows(R.string.batch_lyrics_title, R.string.settings_lyrics_restore_title)
    }

    @Test fun cleanup() {
        show { SettingsCleanupRoute({}) }
        assertShows(
            R.string.ledger_title, R.string.settings_duplicates_title, R.string.album_batch_title, R.string.cue_review_title,
            R.string.settings_all_files_title, R.string.settings_file_diag_title, R.string.fileops_trash_title,
        )
    }

    @Test fun pickingAnOptionSavesIt() {
        show { SettingsHeadphonesRoute({}) }
        compose.onNodeWithText(app.getString(R.string.crossfeed_high)).performClick()
        compose.waitForIdle()
        val repo = GlobalContext.get().get<SettingsRepository>()
        assertEquals(CrossfeedStrength.High, runBlocking { repo.settings.first { it.crossfeedStrength != CrossfeedStrength.Off } }.crossfeedStrength)
        compose.onNodeWithText(app.getString(R.string.crossfeed_high)).assertIsSelected()
    }

    @Test fun connectedButtonsWrapInsteadOfCuttingLabels() {
        val labels = listOf("Off", "Rather long label", "Another long label")
        var picked: String? = null
        show {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 2f)) {
                Column(Modifier.width(320.dp)) {
                    ConnectedChoice(labels, "Off", { picked = it }, { it })
                    Text("end")
                }
            }
        }
        val options = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).fetchSemanticsNodes()
        assertEquals(3, options.size)
        assertTrue("labels sit on several lines of chips", options.map { it.positionInRoot.y }.distinct().size > 1)
        compose.onNodeWithText("Another long label").performClick()
        assertEquals("Another long label", picked)
    }
}
