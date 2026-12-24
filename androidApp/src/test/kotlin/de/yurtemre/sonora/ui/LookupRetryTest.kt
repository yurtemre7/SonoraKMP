package de.yurtemre.sonora.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.metadata.MusicBrainzClient
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.net.OnlineClient
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.OnlineGate
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.sheets.AlbumLookupSheet
import de.yurtemre.sonora.ui.sheets.TagLookupSection
import de.yurtemre.sonora.ui.theme.SonoraTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A lookup tried without a connection must not block the next tap once the phone is online again. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LookupRetryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val song = testSong(1, "Song").copy(artist = "Artist", album = "Album")
    @Volatile private var offline = true

    @After fun tearDown() = stopKoin()

    private fun startOffline() {
        startTestKoin(app, songs = listOf(song))
        var now = 1_000_000L
        val engine = MockEngine { if (offline) throw IOException("no network") else respond("{}") }
        val online = OnlineClient(HttpClient(engine), OnlineGate { true }, Clock { now }, "1.0.0", delayFn = { now += it })
        loadKoinModules(module { single { MusicBrainzClient(online) } })
        runBlocking {
            GlobalContext.get().get<SettingsRepository>().apply {
                setOnlineFeaturesEnabled(true)
                setOnlineFeatureEnabled(OnlineFeature.MetadataLookup, true)
            }
        }
    }

    private fun failThenFindNothing(button: String, failed: Int, notFound: Int) {
        compose.waitUntilAtLeastOneExists(hasTestTag(button), 5_000)
        compose.onNodeWithTag(button).performClick()
        compose.waitUntilAtLeastOneExists(hasText(app.getString(failed)), 5_000)
        offline = false
        compose.onNodeWithTag(button).performClick()
        compose.waitUntilAtLeastOneExists(hasText(app.getString(notFound)), 5_000)
    }

    @Test fun theTagEditorsLookupGoesOutAgain() {
        startOffline()
        compose.setContent {
            SonoraTheme {
                TagLookupSection(song, TagEdit(title = "Song", artist = "Artist", album = "Album"), true, false, {}, {}, {})
            }
        }
        failThenFindNothing("mb_lookup_button", R.string.mb_lookup_failed, R.string.mb_lookup_not_found)
    }

    @Test fun theAlbumLookupGoesOutAgain() {
        startOffline()
        compose.setContent { SonoraTheme { AlbumLookupSheet(listOf(song), "Album", "Artist", onApply = {}, onDismiss = {}) } }
        failThenFindNothing("album_lookup_search", R.string.mb_lookup_failed, R.string.album_lookup_none)
    }
}
