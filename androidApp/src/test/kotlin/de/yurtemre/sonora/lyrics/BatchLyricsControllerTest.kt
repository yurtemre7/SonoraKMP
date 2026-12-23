package de.yurtemre.sonora.lyrics

import de.yurtemre.sonora.shared.lyrics.LrclibClient
import de.yurtemre.sonora.shared.lyrics.LrclibResult
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.net.OnlineClient
import de.yurtemre.sonora.shared.net.OnlineGate
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.scan.FetchedLyricsStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BatchLyricsControllerTest {
    @get:Rule val temp = TemporaryFolder()
    private var now = 1_000_000L
    private var up = false
    private val calls = mutableListOf<String>()

    private val job = object : LyricsJob {
        override val waiting: Flow<Boolean> = flowOf(false)
        override fun startNow(mobileData: Boolean) { calls += "start mobile=$mobileData" }
        override fun continueIn(delayMs: Long, mobileData: Boolean) { calls += "in $delayMs mobile=$mobileData" }
        override fun cancel() { calls += "cancel" }
    }
    private val lrclib by lazy {
        LrclibClient(
            OnlineClient(
                http = HttpClient(MockEngine { respond("", if (up) HttpStatusCode.NotFound else HttpStatusCode.ServiceUnavailable) }),
                gate = OnlineGate { true }, clock = Clock { now }, versionName = "1", delayFn = { now += it },
            ),
        )
    }
    private val runs by lazy { LyricsRunStore(File(temp.root, "run")) }
    private val fetcher by lazy { BatchLyricsFetcher(lrclib, FetchedLyricsStore(File(temp.root, "l")), runs, Clock { now }) }
    private val controller by lazy { BatchLyricsController(fetcher, runs, lrclib, job, Clock { now }) }
    private val songs = listOf(1L, 2L).map { Song(id = it, title = "T$it", artist = "A", album = "", durationMs = 1000, filePath = "/$it") }

    @Test
    fun startSavesTheRunAndWaitsForWifi() = runBlocking {
        controller.start(songs)
        assertEquals(2, controller.run.value?.total)
        assertEquals(listOf(1L, 2L), runs.queue())
        controller.start(songs) // ignored while one is going
        assertEquals(listOf("start mobile=false"), calls)
    }

    @Test
    fun nothingMissingStartsNothing() = runBlocking {
        controller.start(songs.map { it.copy(hasLyrics = true) })
        assertNull(controller.run.value)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun aPauseIsScheduledAndTryNowLiftsIt() = runBlocking {
        controller.start(songs)
        val paused = fetcher.run(runs.run()!!.id, songs.associateBy { it.id })!!
        controller.continueAfterPause(paused)
        assertEquals("in 3601000 mobile=false", calls.last())
        assertEquals(paused.pausedUntilMs, controller.run.value?.pausedUntilMs)

        up = true
        controller.tryNow()
        assertNull(controller.run.value?.pausedUntilMs)
        assertEquals("start mobile=false", calls.last())
        assertEquals(LrclibResult.NotFound, lrclib.find("T", "A", "", 1))
    }

    @Test
    fun mobileDataAppliesToTheGoingRunOnly() = runBlocking {
        controller.start(songs)
        controller.useMobileData()
        assertEquals("start mobile=true", calls.last())
        controller.stop()
        controller.start(songs)
        assertEquals("start mobile=false", calls.last())
    }

    @Test
    fun stopKeepsTheSummaryAndCancelsTheJob() = runBlocking {
        controller.start(songs)
        controller.stop()
        assertEquals(LyricsRunEnd.Stopped, controller.run.value?.end)
        assertEquals("cancel", calls.last())
        controller.tryNow() // nothing to go on with
        assertEquals("cancel", calls.last())
    }

    @Test
    fun clearForgetsTheRun() = runBlocking {
        controller.start(songs)
        controller.clear()
        assertNull(controller.run.value)
        assertNull(runs.run())
        assertEquals("cancel", calls.last())
    }
}
