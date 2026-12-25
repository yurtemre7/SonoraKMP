package de.yurtemre.sonora.shared.repo

import androidx.room.Room
import de.yurtemre.sonora.shared.db.SongStatsEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.repo.impl.StatsRepositoryImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a counted play reads from the statistics tables. */
class StatsLoadTest {
    private val driver = CountingDriver { "FROM song_stats" in it && "WHERE" !in it }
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
}
