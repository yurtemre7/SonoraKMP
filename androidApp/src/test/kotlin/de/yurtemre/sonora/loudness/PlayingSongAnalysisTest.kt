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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        override suspend fun wantsShape(song: Song) = true
        override suspend fun write(song: Song, loudness: R128Info?, analysis: AnalysisInfo?) = true
    }
    private val settings get() = GlobalContext.get().get<SettingsRepository>()

    @Before fun setUp() { startTestKoin(ApplicationProvider.getApplicationContext()) }
    @After fun tearDown() = stopKoin()

    private suspend fun ask(vararg songs: Song, podcasts: PodcastRule = PodcastRule(), batterySaver: Boolean = false) {
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        val analysis = PlayingSongAnalysis(settings, flowOf(podcasts), LoudnessScanRunner(store, { opened += it; error("not audio") }), scope) { batterySaver }
        analysis.request(songs.toList())
        scope.coroutineContext[Job]!!.children.forEach { it.join() }
        assertNull(analysis.analysing.value)
    }

    @Test fun onlyMusicWithTheAnalysisOnAndNoBatterySaver() = runBlocking {
        ask(song, batterySaver = true)
        ask(song, podcasts = PodcastRule(mapOf(song.filePath to true)))
        ask(song.copy(id = -5)) // a track of a CUE sheet
        assertEquals(emptyList<String>(), opened)
        ask(song)
        assertEquals(listOf(song.filePath), opened)
        settings.setScanLoudness(false)
        ask(song)
        assertEquals(1, opened.size)
    }

    @Test fun theNextSongIsReadyBeforeItStarts() = runBlocking {
        ask(song, Song(2, "t", "a", "b", 1, "/m/2.mp3"))
        assertEquals(listOf("/m/1.mp3", "/m/2.mp3"), opened)
    }

    @Test fun aSongSkippedPastIsNotDecodedAndOneStillWantedGoesOn() = runBlocking {
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        val second = Song(2, "t", "a", "b", 1, "/m/2.mp3")
        val analysis = PlayingSongAnalysis(settings, flowOf(PodcastRule()), LoudnessScanRunner(store, { opened += it; error("not audio") }), scope) { false }
        analysis.request(listOf(song))
        analysis.request(listOf(second))
        scope.coroutineContext[Job]!!.children.forEach { it.join() }
        assertEquals(listOf("/m/2.mp3"), opened)
    }
}
