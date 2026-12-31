package de.yurtemre.sonora.loudness

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.audio.loudness.LoudnessScanRunner
import de.yurtemre.sonora.shared.audio.loudness.LoudnessStore
import de.yurtemre.sonora.shared.library.PodcastRule
import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.startTestKoin
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** When the song on Now playing may be analysed right away (D-168). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlayingSongAnalysisTest {
    private val song = Song(1, "t", "a", "b", 1, "/m/1.mp3")
    private val opened = mutableListOf<String>()
    private val store = object : LoudnessStore {
        override suspend fun pending(limit: Int) = emptyList<Song>()
        override suspend fun current(song: Song) = song
        override suspend fun withoutShape(songs: List<Song>) = songs.map { it.id }.toSet()
        override suspend fun write(song: Song, loudness: R128Info?, analysis: AnalysisInfo?) = true
    }
    private val settings get() = GlobalContext.get().get<SettingsRepository>()

    @Before fun setUp() { startTestKoin(ApplicationProvider.getApplicationContext()) }
    @After fun tearDown() = stopKoin()

    private fun analysis(podcasts: PodcastRule = PodcastRule(), batterySaver: Boolean = false) =
        PlayingSongAnalysis(settings, flowOf(podcasts), LoudnessScanRunner(store, { opened += it; error("not audio") })) { batterySaver }

    @Test fun onlyMusicWithTheAnalysisOnAndNoBatterySaver() = runTest {
        analysis(batterySaver = true).analyse(song)
        analysis(PodcastRule(mapOf(song.filePath to true))).analyse(song)
        analysis().analyse(song.copy(id = -5)) // a track of a CUE sheet
        assertEquals(emptyList<String>(), opened)
        analysis().analyse(song)
        assertEquals(listOf(song.filePath), opened)
        settings.setScanLoudness(false)
        analysis().analyse(song)
        assertEquals(1, opened.size)
    }
}
