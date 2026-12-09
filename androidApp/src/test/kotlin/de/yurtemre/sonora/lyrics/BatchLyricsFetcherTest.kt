package de.yurtemre.sonora.lyrics

import de.yurtemre.sonora.shared.lyrics.LrclibClient
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.net.InMemoryResponseCache
import de.yurtemre.sonora.shared.net.OnlineClient
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.OnlineGate
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.scan.FetchedLyricsStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BatchLyricsFetcherTest {

    private lateinit var tempDir: File
    private lateinit var store: FetchedLyricsStore
    private var now = 1_000_000L

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("batch-lyrics-test").toFile()
        store = FetchedLyricsStore(tempDir)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun song(
        id: Long,
        title: String = "Song $id",
        artist: String = "Artist $id",
        album: String = "Album",
        durationMs: Long = 200_000L,
        hasLyrics: Boolean = false,
    ) = Song(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        filePath = "/music/$id.mp3",
        hasLyrics = hasLyrics,
    )

    private fun syncedTrackJson(lrc: String, duration: Int = 200): String =
        """{"duration":$duration,"instrumental":false,"syncedLyrics":"${lrc.replace("\n", "\\n")}"}"""

    private fun client(
        gate: OnlineGate = OnlineGate { it == OnlineFeature.Lyrics },
        handler: suspend (HttpRequestData) -> Pair<HttpStatusCode, String>,
    ): LrclibClient {
        val engine = MockEngine { req ->
            val (status, body) = handler(req)
            respond(body, status)
        }
        val online = OnlineClient(
            http = HttpClient(engine),
            gate = gate,
            clock = Clock { now },
            versionName = "1.0.0+1",
            cache = InMemoryResponseCache(),
            delayFn = { now += it },
        )
        return LrclibClient(online)
    }

    @Test
    fun skipsSongsWithEmbeddedOrStoredLyricsAndBlankMetadata() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val embedded = song(1, hasLyrics = true)
        val stored = song(2)
        store.save(stored.filePath, "[00:01.00]Already stored")
        val blankTitle = song(3, title = "   ")
        val blankArtist = song(4, artist = "")
        val missing = song(5, title = "Target")

        val requestedTitles = mutableListOf<String>()
        val lrclib = client { req ->
            req.url.parameters["track_name"]?.let { requestedTitles += it }
            HttpStatusCode.OK to syncedTrackJson("[00:01.00]Fetched")
        }
        val fetcher = BatchLyricsFetcher(lrclib, store, io = dispatcher)
        val songs = listOf(embedded, stored, blankTitle, blankArtist, missing)

        assertEquals(1, fetcher.missingCount(songs))

        fetcher.start(songs)
        advanceUntilIdle()

        val p = fetcher.progress.value
        assertFalse(p.running)
        assertTrue(p.finished)
        assertFalse(p.cancelled)
        assertEquals(1, p.total)
        assertEquals(1, p.done)
        assertEquals(1, p.found)
        assertEquals(0, p.notFound)
        assertEquals(0, p.failed)
        assertNull(p.currentTitle)
        assertEquals(listOf("Target"), requestedTitles)
        assertTrue(store.has(missing.filePath))
    }

    @Test
    fun savesFoundHitsAndCountsFoundNotFoundAndFailed() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val hitSong = song(1, title = "Hit")
        val missSong = song(2, title = "Miss")
        val failSong = song(3, title = "Fail")

        val lrclib = client { req ->
            val track = req.url.parameters["track_name"]
            when (track) {
                "Hit" -> HttpStatusCode.OK to syncedTrackJson("[00:01.00]Hello\n[00:02.00]World")
                "Miss" -> HttpStatusCode.NotFound to if (req.url.encodedPath == "/api/search") "[]" else "{}"
                "Fail" -> HttpStatusCode.InternalServerError to "server error"
                else -> HttpStatusCode.NotFound to "{}"
            }
        }
        val fetcher = BatchLyricsFetcher(lrclib, store, io = dispatcher)

        fetcher.start(listOf(hitSong, missSong, failSong))
        advanceUntilIdle()

        val p = fetcher.progress.value
        assertFalse(p.running)
        assertTrue(p.finished)
        assertFalse(p.cancelled)
        assertEquals(3, p.total)
        assertEquals(3, p.done)
        assertEquals(1, p.found)
        assertEquals(1, p.notFound)
        assertEquals(1, p.failed)
        assertNull(p.currentTitle)

        assertTrue(store.has(hitSong.filePath))
        assertEquals("Hello", store.load(hitSong.filePath)?.lines?.firstOrNull()?.text)
        assertFalse(store.has(missSong.filePath))
        assertFalse(store.has(failSong.filePath))

        fetcher.dismissSummary()
        assertEquals(BatchLyricsProgress(), fetcher.progress.value)
    }

    @Test
    fun stopsImmediatelyWhenOnlineLyricsDisabled() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var allowed = true
        val requestedTitles = mutableListOf<String>()
        val lrclib = client(gate = OnlineGate { allowed && it == OnlineFeature.Lyrics }) { req ->
            req.url.parameters["track_name"]?.let { requestedTitles += it }
            allowed = false // turn off gate after first song
            HttpStatusCode.OK to syncedTrackJson("[00:01.00]First")
        }
        val fetcher = BatchLyricsFetcher(lrclib, store, io = dispatcher)
        val songs = listOf(song(1, title = "One"), song(2, title = "Two"), song(3, title = "Three"))

        fetcher.start(songs)
        advanceUntilIdle()

        val p = fetcher.progress.value
        assertFalse(p.running)
        assertTrue(p.cancelled)
        assertFalse(p.finished)
        assertEquals(3, p.total)
        assertEquals(1, p.done)
        assertEquals(1, p.found)
        assertNull(p.currentTitle)
        assertEquals(listOf("One"), requestedTitles)
        assertTrue(store.has(songs[0].filePath))
        assertFalse(store.has(songs[1].filePath))
    }

    @Test
    fun cancelStopsActiveBatchCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val secondStarted = CompletableDeferred<Unit>()
        val blockSecond = CompletableDeferred<Unit>()
        val requestedTitles = mutableListOf<String>()

        val lrclib = client { req ->
            val track = req.url.parameters["track_name"].orEmpty()
            requestedTitles += track
            if (track == "Two") {
                secondStarted.complete(Unit)
                blockSecond.await()
            }
            HttpStatusCode.OK to syncedTrackJson("[00:01.00]$track")
        }
        val fetcher = BatchLyricsFetcher(lrclib, store, io = dispatcher)
        val songs = listOf(song(1, title = "One"), song(2, title = "Two"), song(3, title = "Three"))

        fetcher.start(songs)
        runCurrent()
        assertTrue(secondStarted.isCompleted)
        assertTrue(fetcher.progress.value.running)

        fetcher.cancel()
        advanceUntilIdle()

        val p = fetcher.progress.value
        assertFalse(p.running)
        assertTrue(p.cancelled)
        assertFalse(p.finished)
        assertEquals(1, p.done)
        assertEquals(1, p.found)
        assertNull(p.currentTitle)
        assertEquals(listOf("One", "Two"), requestedTitles)
        assertTrue(store.has(songs[0].filePath))
        assertFalse(store.has(songs[1].filePath))
        assertFalse(store.has(songs[2].filePath))
    }
}
