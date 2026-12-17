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
import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
    fun skipsSongsWithEmbeddedOrStoredLyricsAndBlankMetadata() = runBlocking {
        val embedded = song(1, hasLyrics = true)
        val stored = song(2)
        store.save(stored.filePath, "[00:01.00]Already stored")
        val blankTitle = song(3, title = "   ")
        val blankArtist = song(4, artist = "")
        val missing = song(5, title = "Target")

        val requestedTitles = Collections.synchronizedList(mutableListOf<String>())
        val lrclib = client { req ->
            req.url.parameters["track_name"]?.let { requestedTitles += it }
            HttpStatusCode.OK to syncedTrackJson("[00:01.00]Fetched")
        }
        val fetcher = BatchLyricsFetcher(lrclib, store, io = Dispatchers.IO)
        val songs = listOf(embedded, stored, blankTitle, blankArtist, missing)

        assertEquals(1, fetcher.missingCount(songs))

        fetcher.start(songs)
        val p = withTimeout(5_000) { fetcher.progress.first { !it.running && it.finished } }

        assertFalse(p.running)
        assertTrue(p.finished)
        assertFalse(p.cancelled)
        assertEquals(1, p.total)
        assertEquals(1, p.done)
        assertEquals(1, p.found)
        assertEquals(0, p.notFound)
        assertEquals(0, p.failed)
        assertNull(p.currentTitle)
        assertEquals(listOf("Target"), requestedTitles.toList())
        assertTrue(store.has(missing.filePath))
    }

    @Test
    fun skipsSongsWhoseLyricsTheUserRemoved() = runBlocking {
        val removed = song(1, title = "Removed")
        val other = song(2, title = "Other")
        val requested = Collections.synchronizedList(mutableListOf<String>())
        val lrclib = client { req ->
            req.url.parameters["track_name"]?.let { requested += it }
            HttpStatusCode.OK to syncedTrackJson("[00:01.00]Fetched")
        }
        val fetcher = BatchLyricsFetcher(lrclib, store, io = Dispatchers.IO, hiddenPaths = { setOf(removed.filePath) })
        assertEquals(1, fetcher.missingCount(listOf(removed, other)))
        fetcher.start(listOf(removed, other))
        withTimeout(5_000) { fetcher.progress.first { !it.running && it.finished } }
        assertEquals(listOf("Other"), requested.toList())
        assertFalse(store.has(removed.filePath))
    }

    @Test
    fun placeholderLyricsFromLrclibAreNotSaved() = runBlocking {
        val s = song(1, title = "Quiet")
        val lrclib = client { HttpStatusCode.OK to syncedTrackJson("[00:01.00]纯音乐，请欣赏") }
        val fetcher = BatchLyricsFetcher(lrclib, store, io = Dispatchers.IO)
        fetcher.start(listOf(s))
        val p = withTimeout(5_000) { fetcher.progress.first { !it.running && it.finished } }
        assertEquals(0, p.found)
        assertEquals(1, p.notFound)
        assertFalse(store.has(s.filePath))
    }

    @Test
    fun savesFoundHitsAndCountsFoundNotFoundAndFailed() = runBlocking {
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
        val fetcher = BatchLyricsFetcher(lrclib, store, io = Dispatchers.IO)

        fetcher.start(listOf(hitSong, missSong, failSong))
        val p = withTimeout(5_000) { fetcher.progress.first { !it.running && it.finished } }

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
    fun stopsImmediatelyWhenOnlineLyricsDisabled() = runBlocking {
        val allowed = java.util.concurrent.atomic.AtomicBoolean(true)
        val requestedTitles = Collections.synchronizedList(mutableListOf<String>())
        val lrclib = client(gate = OnlineGate { allowed.get() && it == OnlineFeature.Lyrics }) { req ->
            req.url.parameters["track_name"]?.let { requestedTitles += it }
            allowed.set(false) // turn off gate after first song
            HttpStatusCode.OK to syncedTrackJson("[00:01.00]First")
        }
        val fetcher = BatchLyricsFetcher(lrclib, store, io = Dispatchers.IO, concurrency = 1)
        val songs = listOf(song(1, title = "One"), song(2, title = "Two"), song(3, title = "Three"))

        fetcher.start(songs)
        val p = withTimeout(5_000) { fetcher.progress.first { !it.running && it.cancelled } }

        assertFalse(p.running)
        assertTrue(p.cancelled)
        assertFalse(p.finished)
        assertEquals(3, p.total)
        assertEquals(1, p.done)
        assertEquals(1, p.found)
        assertNull(p.currentTitle)
        assertEquals(listOf("One"), requestedTitles.toList())
        assertTrue(store.has(songs[0].filePath))
        assertFalse(store.has(songs[1].filePath))
    }

    @Test
    fun cancelStopsActiveBatchCleanly() = runBlocking {
        val secondStarted = CompletableDeferred<Unit>()
        val blockSecond = CompletableDeferred<Unit>()
        val requestedTitles = Collections.synchronizedList(mutableListOf<String>())

        val lrclib = client { req ->
            val track = req.url.parameters["track_name"].orEmpty()
            requestedTitles += track
            if (track == "Two") {
                secondStarted.complete(Unit)
                blockSecond.await()
            }
            HttpStatusCode.OK to syncedTrackJson("[00:01.00]$track")
        }
        val fetcher = BatchLyricsFetcher(lrclib, store, io = Dispatchers.IO, concurrency = 1)
        val songs = listOf(song(1, title = "One"), song(2, title = "Two"), song(3, title = "Three"))

        fetcher.start(songs)
        withTimeout(5_000) { secondStarted.await() }
        assertTrue(fetcher.progress.value.running)

        fetcher.cancel()
        val p = withTimeout(5_000) { fetcher.progress.first { !it.running && it.cancelled } }

        assertFalse(p.running)
        assertTrue(p.cancelled)
        assertFalse(p.finished)
        assertEquals(1, p.done)
        assertEquals(1, p.found)
        assertNull(p.currentTitle)
        assertEquals(listOf("One", "Two"), requestedTitles.toList())
        assertTrue(store.has(songs[0].filePath))
        assertFalse(store.has(songs[1].filePath))
        assertFalse(store.has(songs[2].filePath))
    }

    @Test
    fun fetchesTenSongsAtATimeConcurrently() = runBlocking {
        val inFlight = java.util.concurrent.atomic.AtomicInteger(0)
        val maxInFlight = java.util.concurrent.atomic.AtomicInteger(0)
        val allTenStarted = CompletableDeferred<Unit>()
        val releaseWave = CompletableDeferred<Unit>()

        val lrclib = client { req ->
            val current = inFlight.incrementAndGet()
            maxInFlight.updateAndGet { prev -> maxOf(prev, current) }
            if (current == BatchLyricsFetcher.DEFAULT_CONCURRENCY) {
                allTenStarted.complete(Unit)
            }
            releaseWave.await()
            inFlight.decrementAndGet()
            val track = req.url.parameters["track_name"].orEmpty()
            HttpStatusCode.OK to syncedTrackJson("[00:01.00]$track")
        }
        // Uses default concurrency (10).
        val fetcher = BatchLyricsFetcher(lrclib, store, io = Dispatchers.IO)
        val songs = (1L..25L).map { song(it, title = "Track $it") }

        fetcher.start(songs)
        withTimeout(5_000) { allTenStarted.await() }
        assertEquals(10, inFlight.get())
        assertEquals(10, maxInFlight.get())

        releaseWave.complete(Unit)
        val p = withTimeout(5_000) { fetcher.progress.first { !it.running && it.finished } }

        assertEquals(25, p.total)
        assertEquals(25, p.done)
        assertEquals(25, p.found)
        assertEquals(0, p.notFound)
        assertEquals(0, p.failed)
        assertEquals(10, maxInFlight.get())
        songs.forEach { assertTrue(store.has(it.filePath)) }
    }

    @Test
    fun skipsVirtualCueTracksWithNonPositiveIds() = runBlocking {
        val cueZero = song(0, title = "Cue Track 1").copy(filePath = "/music/album.flac")
        val cueNeg = song(-1, title = "Cue Track 2").copy(filePath = "/music/album.flac")
        val real = song(10, title = "Real Track")

        val requestedTitles = Collections.synchronizedList(mutableListOf<String>())
        val lrclib = client { req ->
            req.url.parameters["track_name"]?.let { requestedTitles += it }
            HttpStatusCode.OK to syncedTrackJson("[00:01.00]Lyrics")
        }
        val fetcher = BatchLyricsFetcher(lrclib, store, io = Dispatchers.IO)
        val songs = listOf(cueZero, cueNeg, real)

        assertEquals(1, fetcher.missingCount(songs))

        fetcher.start(songs)
        val p = withTimeout(5_000) { fetcher.progress.first { !it.running && it.finished } }

        assertEquals(1, p.total)
        assertEquals(1, p.done)
        assertEquals(1, p.found)
        assertEquals(listOf("Real Track"), requestedTitles.toList())
        assertFalse(store.has("/music/album.flac"))
        assertTrue(store.has(real.filePath))
    }

    @Test
    fun invokesOnLyricsSavedForFoundHitsOnly() = runBlocking {
        val hitSong = song(1, title = "Hit")
        val missSong = song(2, title = "Miss")
        val savedIds = Collections.synchronizedList(mutableListOf<Long>())

        val lrclib = client { req ->
            when (req.url.parameters["track_name"]) {
                "Hit" -> HttpStatusCode.OK to syncedTrackJson("[00:01.00]Found")
                else -> HttpStatusCode.NotFound to if (req.url.encodedPath == "/api/search") "[]" else "{}"
            }
        }
        val fetcher = BatchLyricsFetcher(
            client = lrclib,
            store = store,
            io = Dispatchers.IO,
            onLyricsSaved = { savedIds += it.id },
        )

        fetcher.start(listOf(hitSong, missSong))
        val p = withTimeout(5_000) { fetcher.progress.first { !it.running && it.finished } }

        assertFalse(p.running)
        assertTrue(p.finished)
        assertEquals(1, p.found)
        assertEquals(1, p.notFound)
        assertEquals(listOf(hitSong.id), savedIds.toList())
    }

    @Test
    fun countsFailedAndFinishesCleanlyWhenOnLyricsSavedThrows() = runBlocking {
        val first = song(1, title = "Boom")
        val second = song(2, title = "Good")

        val lrclib = client {
            HttpStatusCode.OK to syncedTrackJson("[00:01.00]Line")
        }
        val fetcher = BatchLyricsFetcher(
            client = lrclib,
            store = store,
            io = Dispatchers.IO,
            onLyricsSaved = { s ->
                if (s.id == first.id) error("simulated db error")
            },
        )

        fetcher.start(listOf(first, second))
        val p = withTimeout(5_000) { fetcher.progress.first { !it.running && it.finished } }

        assertFalse(p.running)
        assertTrue(p.finished)
        assertFalse(p.cancelled)
        assertEquals(2, p.total)
        assertEquals(2, p.done)
        assertEquals(1, p.found)
        assertEquals(0, p.notFound)
        assertEquals(1, p.failed)
        assertNull(p.currentTitle)
        assertTrue(store.has(second.filePath))
    }
}
