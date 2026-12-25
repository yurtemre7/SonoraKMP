package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import de.yurtemre.sonora.shared.db.PlayEventEntity
import de.yurtemre.sonora.shared.db.SongStatsEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.repo.impl.StatsRepositoryImpl
import de.yurtemre.sonora.shared.stats.AlbumPlaythroughs
import de.yurtemre.sonora.shared.stats.PlayEndReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a counted play and an opened album read from the statistics tables. */
class StatsLoadTest {
    private val driver = CountingDriver { "FROM song_stats" in it && "WHERE" !in it || "play_events" in it }
    private val db = Room.inMemoryDatabaseBuilder<SonoraDatabase>(LibraryHostContext)
        .setDriver(driver).setQueryCoroutineContext(Dispatchers.IO).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stats = StatsRepositoryImpl(db, scope)

    @AfterTest fun tearDown() { runBlocking { scope.coroutineContext[Job]!!.cancelAndJoin() }; db.close() }

    private suspend fun waitUntil(what: String, condition: () -> Boolean) =
        try { withTimeout(20_000) { while (!condition()) delay(10) } } catch (e: Exception) { throw AssertionError("waited for: $what", e) }

    @Test fun aCountedPlayIsOneReadAndOneSnapshotForEveryone() = runBlocking {
        db.statsDao().upsertSongStats((1L..100L).map { SongStatsEntity(it, "/m/$it.mp3", plays = 1) })
        val seen = List(3) { CopyOnWriteArrayList<StatsSnapshot>() }
        seen.forEach { s -> scope.launch { stats.snapshot.collect { s += it } } }
        waitUntil("first snapshots") { seen.all { it.size == 1 } }
        repeat(5) { i ->
            val reads = driver.runs.get()
            seen.forEach { it.clear() }
            // Writes all four tables.
            stats.recordCompleteListen(1, i * 10L, 1, "2026-12-25", "list", hour = 9)
            waitUntil("the play everywhere") { seen.all { s -> s.any { it.completeListens == i + 1 } } }
            delay(100) // anything more would come now
            assertEquals(listOf(1, 1, 1), seen.map { it.size })
            assertEquals(1, driver.runs.get() - reads)
            assertEquals(i + 2, seen[0].single().songs.getValue(1).plays)
            assertEquals(i + 1, seen[0].single().playlistPlays["list"])
        }
    }

    /** A backup or a device sync right after a play must hold it, also while screens share the live snapshot. */
    @Test fun theCurrentSnapshotIsNeverBehind() = runBlocking {
        scope.launch { stats.snapshot.collect {} }
        stats.snapshot.first()
        repeat(200) { i ->
            stats.recordCompleteListen(1, i.toLong(), 1, "2026-12-25", null)
            val now = stats.currentSnapshot()
            assertEquals(i + 1, now.completeListens)
            assertEquals(i + 1, now.songs.getValue(1).plays)
            assertEquals(i + 1, now.weekdayCounts[1])
        }
        stats.reset()
        assertEquals(StatsSnapshot(), stats.currentSnapshot())
    }

    /** Collectors come back after everyone had left, and a song was played meanwhile: the old value must not come first. */
    @Test fun theSharedSnapshotStartsAgainWithAFreshValue() = runBlocking {
        val shared = StatsRepositoryImpl(db, scope, snapshotStopMs = 0)
        shared.recordCompleteListen(1, 10, 1, "2026-12-25", null)
        assertEquals(1, shared.snapshot.first().completeListens)

        // The sharing ends on its own threads. A value kept for good ends this wait too and shows in the assertion below.
        withTimeoutOrNull(5_000) { while ((shared.snapshot as SharedFlow<*>).replayCache.isNotEmpty()) delay(5) }
        shared.recordCompleteListen(1, 20, 1, "2026-12-25", null)
        assertEquals(2, shared.snapshot.first().completeListens)
    }

    private fun event(song: Long, start: Long, end: Long, reason: Int) =
        PlayEventEntity(songId = song, startedAtMs = start, endedAtMs = end, playedMs = 1, endPositionMs = 1, reason = reason)

    @Test fun anAlbumReadsOnlyItsOwnPlays() = runBlocking {
        val rnd = Random(1)
        db.playEventDao().insertAll((0 until 20_000).map { event(rnd.nextLong(2_000), it * 300_000L, it * 300_000L + 200_000, rnd.nextInt(3)) })
        val album = (100L..111L).toList()
        val own = db.playEventDao().getAll().count { it.songId in album }
        val before = driver.rows.get()
        assertEquals(fullScan(album), stats.observeAlbumPlaythroughs(album).first())
        assertEquals(own, driver.rows.get() - before - 20_000, "rows besides the full scan's")
    }

    private suspend fun fullScan(album: List<Long>): Int =
        stats.observePlayTraces().map { AlbumPlaythroughs.count(it, album.associateWith { "album" })["album"] ?: 0 }.first()

    @Test fun playthroughsAreTheSameAsFromTheWholeHistory() = runBlocking {
        val rnd = Random(20261225)
        val albums = listOf(listOf(1L, 2L), listOf(3L, 4L, 5L), listOf(1L), listOf(9L, 1L), emptyList(), (1L..2_000L).toList())
        var heard = 0
        repeat(300) { round ->
            db.playEventDao().clearAll()
            var at = 0L
            db.playEventDao().insertAll(List(rnd.nextInt(80)) {
                // Mostly in a row; some at the same instant, some after more than the gap of a session.
                at += when (rnd.nextInt(10)) { 0 -> 0L; 1 -> 50 * 60_000L; else -> 180_000L }
                val song = if (rnd.nextInt(6) == 0) 7L else 1L + (at / 180_000 + rnd.nextInt(2)) % 5
                event(song, at, at + rnd.nextLong(3) * 90_000, if (rnd.nextInt(5) == 0) rnd.nextInt(3) else PlayEndReason.Completed.code)
            }.shuffled(rnd))
            for (album in albums) {
                val expected = fullScan(album)
                heard += expected
                assertEquals(expected, stats.observeAlbumPlaythroughs(album).first(), "round $round, album of ${album.size}")
            }
        }
        assertTrue(heard > 300, "the histories hold too few playthroughs ($heard) to compare")
    }

    /** More songs than one query takes: the plays of both queries make one playthrough. */
    @Test fun anAlbumOfMoreThan900SongsCanBeHeardThrough() = runBlocking {
        val album = (1L..901L).toList()
        // Shuffled, so that neighbours come from different queries.
        val plays = album.shuffled(Random(3)).mapIndexed { i, song -> event(song, i * 180_000L, i * 180_000L + 180_000, PlayEndReason.Completed.code) }
        db.playEventDao().insertAll(plays.dropLast(1))
        assertEquals(0, stats.observeAlbumPlaythroughs(album).first(), "one song is missing")
        db.playEventDao().insertAll(plays.takeLast(1))
        assertEquals(1, stats.observeAlbumPlaythroughs(album).first())
        assertEquals(1, fullScan(album))
    }

    @Test fun aPlaythroughShowsUpWhileTheAlbumIsOpen() = runBlocking {
        val counts = CopyOnWriteArrayList<Int>()
        scope.launch { stats.observeAlbumPlaythroughs(listOf(1L, 2L)).collect { counts += it } }
        waitUntil("the first count") { counts.isNotEmpty() }
        stats.recordPlayEvent(1, 1_000, 2_000, 1_000, 1_000, PlayEndReason.Completed)
        stats.recordPlayEvent(2, 2_000, 3_000, 1_000, 1_000, PlayEndReason.Completed)
        waitUntil("the playthrough") { counts.last() == 1 }
        assertEquals(listOf(0, 1), counts.toList())
    }
}
