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
import java.io.IOException
import java.nio.file.Files
import java.util.Collections
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Before
import org.junit.Test

class BatchLyricsFetcherTest {
    private lateinit var tempDir: File
    private lateinit var store: FetchedLyricsStore
    private lateinit var runs: LyricsRunStore
    private var now = 1_000_000L

    /** Titles that reached the engine, in order (`/api/get` only). */
    private val requested = Collections.synchronizedList(mutableListOf<String>())

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("batch-lyrics-test").toFile()
        store = FetchedLyricsStore(File(tempDir, "lyrics"))
        runs = LyricsRunStore(File(tempDir, "run"))
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun song(id: Long, title: String = "Song $id", artist: String = "Artist $id", hasLyrics: Boolean = false) = Song(
        id = id, title = title, artist = artist, album = "Album", durationMs = 200_000L,
        filePath = "/music/$id.mp3", hasLyrics = hasLyrics,
    )

    private val hit = HttpStatusCode.OK to """{"duration":200,"instrumental":false,"syncedLyrics":"[00:01.00]Hello"}"""
    private val miss = HttpStatusCode.NotFound to "[]"

    private fun client(
        gate: OnlineGate = OnlineGate { it == OnlineFeature.Lyrics },
        handler: suspend (HttpRequestData) -> Pair<HttpStatusCode, String>,
    ): LrclibClient {
        val engine = MockEngine { req ->
            if (req.url.encodedPath == "/api/get") requested += req.url.parameters["track_name"].orEmpty()
            val (status, body) = handler(req)
            respond(body, status)
        }
        return LrclibClient(
            OnlineClient(
                http = HttpClient(engine), gate = gate, clock = Clock { now }, versionName = "1.0.0+1",
                cache = InMemoryResponseCache(), delayFn = { now += it },
            ),
        )
    }

    private fun fetcher(client: LrclibClient, hidden: Set<String> = emptySet(), onSaved: suspend (List<Song>) -> Unit = {}) =
        BatchLyricsFetcher(client, store, runs, clock = Clock { now }, onLyricsSaved = onSaved, hiddenPaths = { hidden })

    /** Starts a run over the missing songs and works through it, as the job does. */
    private fun BatchLyricsFetcher.fetch(songs: List<Song>, onSong: (Song) -> Unit = {}): LyricsRun? = runBlocking {
        val missing = missing(songs)
        assertTrue(runs.start(LyricsRun("r", missing.size), missing.map { it.id }))
        run("r", songs.associateBy { it.id }, onSong)
    }

    @Test
    fun onlySongsThatMissLyricsAreFetched() {
        val stored = song(2).also { store.save(it.filePath, "[00:01.00]Stored") }
        val songs = listOf(
            song(1, hasLyrics = true), stored, song(3, title = "  "), song(4, artist = ""), song(5, title = "Removed"),
            song(0, title = "Cue"), song(-1, title = "Cue 2"), song(6, title = "Target"),
        )
        val f = fetcher(client { hit }, hidden = setOf("/music/5.mp3"))
        assertEquals(LyricsRun("r", total = 1, position = 1, found = 1, end = LyricsRunEnd.Finished), f.fetch(songs))
        assertEquals(listOf("Target"), requested.toList())
        assertTrue(store.has("/music/6.mp3"))
    }

    @Test
    fun countsFoundNotFoundAndFailed() {
        val saved = mutableListOf<Long>()
        val f = fetcher(
            client { req ->
                when (req.url.parameters["track_name"]) {
                    "Hit" -> hit
                    "Miss" -> miss
                    "Quiet" -> HttpStatusCode.OK to """{"duration":200,"syncedLyrics":"[00:01.00]纯音乐，请欣赏"}"""
                    else -> HttpStatusCode.InternalServerError to "oops"
                }
            },
            onSaved = { saved += it.map { s -> s.id } },
        )
        val end = f.fetch(listOf(song(1, "Hit"), song(2, "Miss"), song(3, "Quiet"), song(4, "Broken")))
        assertEquals(LyricsRunEnd.Finished, end?.end)
        assertEquals(listOf(1, 2, 1), listOf(end?.found, end?.notFound, end?.failed))
        assertEquals(listOf(1L), saved)
        assertFalse(store.has("/music/3.mp3"))
    }

    @Test
    fun aSongThatCannotBeSavedDoesNotStopTheRun() {
        val f = fetcher(client { hit })
        val dir = File(tempDir, "lyrics")
        // While song 1 is saved, a file is where the lyrics folder should be.
        val end = f.fetch(listOf(song(1), song(2))) { if (it.id == 1L) dir.writeText("") else dir.delete() }
        assertEquals(LyricsRunEnd.Finished, end?.end)
        assertEquals(1, end?.failed)
        assertEquals(1, end?.found)
    }

    @Test
    fun songsAreMarkedInAFewWrites() {
        val writes = mutableListOf<List<Long>>()
        val end = fetcher(client { hit }, onSaved = { s -> writes += s.map { it.id } }).fetch((1L..200L).map { song(it) })
        assertEquals(200, end?.found)
        assertEquals((1L..200L).toList(), writes.flatten())
        assertTrue(writes.size in 2..10, "${writes.size} writes")
    }

    @Test
    fun lyricsRemovedBeforeTheyAreMarkedStayUnmarked() {
        val marked = mutableListOf<Long>()
        val hidden = mutableSetOf<String>()
        val f = fetcher(client { hit }, hidden, onSaved = { s -> marked += s.map { it.id } })
        f.fetch((1L..4L).map { song(it) }) {
            if (it.id == 3L) hidden += "/music/1.mp3"
            if (it.id == 4L) store.delete("/music/2.mp3")
        }
        assertEquals(listOf(3L, 4L), marked)
    }

    @Test
    fun theSongsAreMarkedBeforeTheRunCountsAsFinished() {
        val ends = mutableListOf<LyricsRunEnd?>()
        fetcher(client { hit }, onSaved = { ends += runs.run()?.end }).fetch((1L..3L).map { song(it) })
        assertEquals(listOf<LyricsRunEnd?>(null), ends)
    }

    @Test
    fun aDatabaseErrorIsTriedAgain() {
        var calls = 0
        val marked = mutableListOf<Long>()
        val f = fetcher(client { hit }, onSaved = { s -> if (++calls == 1) error("database") else marked += s.map { it.id } })
        assertEquals(60, f.fetch((1L..60L).map { song(it) })?.found)
        assertEquals((1L..60L).toList(), marked)
    }

    @Test
    fun whateverEndsTheRunMarksWhatWasFound() {
        val songs = (1L..5L).map { song(it) }
        var up = true
        val ends = mapOf<String, (Song) -> Unit>(
            "stopped" to { runs.update { it.copy(end = LyricsRunEnd.Stopped) } },
            "server away" to { up = false },
        )
        for ((how, end) in ends) {
            tearDown()
            setUp()
            up = true
            val marked = mutableListOf<Long>()
            val f = fetcher(client { if (up) hit else throw IOException("no route") }, onSaved = { s -> marked += s.map { it.id } })
            f.fetch(songs) { if (it.id == 3L) end(it) }
            assertEquals(listOf(1L, 2L), marked.filter { it < 3 }, how)
        }
    }

    @Test
    fun aCancelledRunMarksWhatWasFound() {
        val songs = (1L..5L).map { song(it) }
        val marked = mutableListOf<Long>()
        val f = fetcher(client { hit }, onSaved = { s ->
            yield() // like a real database call: a cancelled coroutine does not get past this
            marked += s.map { it.id }
        })
        runs.start(LyricsRun("r", 5), songs.map { it.id })
        runBlocking {
            val job = Job()
            val run = launch(job) { f.run("r", songs.associateBy { it.id }, onSong = { if (it.id == 3L) job.cancel() }) }
            run.join()
            assertTrue(run.isCancelled)
        }
        assertEquals(listOf(1L, 2L), marked)
        assertEquals(2, runs.run()?.position)
    }

    @Test
    fun aRunThatWasKilledMarksItsSongsNextTime() {
        val songs = (1L..3L).map { song(it) }
        store.save(songs[0].filePath, "[00:01.00]Saved")
        runs.start(LyricsRun("r", 3), listOf(1, 2, 3))
        runs.update { it.copy(position = 2, found = 1, notFound = 1) }
        val marked = mutableListOf<Long>()
        val end = runBlocking { fetcher(client { hit }, onSaved = { s -> marked += s.map { it.id } }).run("r", songs.associateBy { it.id }) }
        assertEquals(listOf(1L, 3L), marked)
        assertEquals(2, end?.found)
        assertEquals(listOf("Song 3"), requested.toList())
    }

    @Test
    fun anUnavailableServerPausesOnTheSameSongAndSkipsNothing() {
        var up = true
        val c = client { if (up) hit else throw IOException("no route") }
        val f = fetcher(c)
        val songs = (1L..4L).map { song(it) }
        val paused = f.fetch(songs) { up = it.id == 1L }!!
        assertTrue(paused.active)
        assertEquals(1, paused.position)
        assertEquals(0, paused.failed)
        assertEquals(now + 3_600_000, paused.pausedUntilMs)
        assertEquals(paused, runs.run())

        // The user taps Try now: it goes on with the same song.
        up = true
        requested.clear()
        val end = runBlocking {
            c.resume()
            f.run("r", songs.associateBy { it.id })
        }
        assertEquals(LyricsRun("r", total = 4, position = 4, found = 4, end = LyricsRunEnd.Finished), end)
        assertEquals(listOf("Song 2", "Song 3", "Song 4"), requested.toList())
    }

    @Test
    fun aKilledRunGoesOnAfterTheLastSavedSong() {
        val f = fetcher(client { hit })
        val songs = (1L..3L).map { song(it) }
        assertFailsWith<CancellationException> { f.fetch(songs) { if (it.id == 3L) throw CancellationException("killed") } }
        assertEquals(2, runs.run()?.position)
        // Killed after the song was saved but before the run was: counted, not fetched again.
        store.save("/music/3.mp3", "[00:01.00]Saved")
        requested.clear()
        val end = runBlocking { f.run("r", songs.associateBy { it.id }) }
        assertEquals(3, end?.found)
        assertEquals(LyricsRunEnd.Finished, end?.end)
        assertTrue(requested.isEmpty())
    }

    @Test
    fun songsThatLeftTheLibraryAreSkipped() {
        val f = fetcher(client { hit })
        runs.start(LyricsRun("r", 2), listOf(1, 2))
        val end = runBlocking { f.run("r", mapOf(2L to song(2))) }
        assertEquals(listOf("Song 2"), requested.toList())
        assertEquals(LyricsRunEnd.Finished, end?.end)
    }

    @Test
    fun stopWinsOverTheSongInFlight() {
        val f = fetcher(client { hit })
        val songs = (1L..3L).map { song(it) }
        val end = f.fetch(songs) { s -> if (s.id == 2L) runs.update { it.copy(end = LyricsRunEnd.Stopped) } }
        assertNull(end)
        assertEquals(LyricsRunEnd.Stopped, runs.run()?.end)
        assertEquals(1, runs.run()?.position)
        assertFalse("Song 3" in requested)
    }

    @Test
    fun aJobOfAnOlderRunDoesNothing() {
        val f = fetcher(client { hit })
        runs.start(LyricsRun("new", 1), listOf(1))
        assertNull(runBlocking { f.run("old", mapOf(1L to song(1))) })
        assertTrue(requested.isEmpty())
        assertEquals(LyricsRun("new", 1), runs.run())
    }

    @Test
    fun aSwitchTurnedOffEndsTheRun() {
        var allowed = true
        val f = fetcher(client(gate = OnlineGate { allowed }) { hit })
        val end = f.fetch((1L..3L).map { song(it) }) { allowed = it.id == 1L }
        assertEquals(LyricsRunEnd.Disabled, end?.end)
        assertEquals(1, end?.position)
        assertEquals(listOf("Song 1"), requested.toList())
    }

    @Test
    fun unusableAnswersInARowEndTheRun() {
        val f = fetcher(client { HttpStatusCode.InternalServerError to "oops" })
        val end = f.fetch((1L..20L).map { song(it) })
        assertEquals(LyricsRunEnd.Failed, end?.end)
        assertEquals(BatchLyricsFetcher.MAX_FAILURES_IN_A_ROW, requested.size)
    }
}
