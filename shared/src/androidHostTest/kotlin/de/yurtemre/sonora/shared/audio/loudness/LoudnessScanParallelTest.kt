package de.yurtemre.sonora.shared.audio.loudness

import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Several songs at once on real threads (D-174); what one song gives is tested in [LoudnessScanRunnerTest]. */
class LoudnessScanParallelTest {
    private class Store(count: Int) : LoudnessStore {
        private val mutex = Mutex()
        private val all = (1L..count).map { Song(it, "t$it", "a", "b", 1, "/m/$it.flac", fileSize = 1000L + it, lastModifiedMs = 50L) }
        val results = HashMap<Long, R128Info?>()
        override suspend fun pending(limit: Int) = mutex.withLock { all.filter { it.id !in results }.take(limit) }
        override suspend fun write(song: Song, loudness: R128Info?, analysis: AnalysisInfo?) = mutex.withLock {
            results[song.id] = loudness
            true
        }
    }

    /** Every song waits until [together] of them are open at the same time, which one after the other never happens. */
    private class Decoder(together: Int, val available: Int = Int.MAX_VALUE) : PcmDecoder {
        private val met = CountDownLatch(together)
        val open = AtomicInteger()
        val most = AtomicInteger()
        val opened = ConcurrentLinkedQueue<String>()
        override fun open(path: String): PcmStream {
            val now = open.incrementAndGet()
            if (now > available) {
                open.decrementAndGet()
                throw PcmUnavailableException("none left", noDecoder = true)
            }
            most.updateAndGet { maxOf(it, now) }
            opened += path
            return object : PcmStream {
                override val sampleRate = 48_000
                override val channelCount = 1
                private var chunks = 0
                override fun read(): PcmChunk? {
                    met.countDown()
                    check(met.await(10, TimeUnit.SECONDS)) { "the others never came" }
                    if (chunks++ == 20) return null
                    return PcmChunk(arrayOf(FloatArray(4_800) { (0.1 * sin(2 * PI * 1000 * it / sampleRate)).toFloat() }), 4_800)
                }
                override fun close() { open.decrementAndGet() }
            }
        }
    }

    @Test fun aSongThatEndsIsReplacedAtOnceAndNoneIsHeardTwice() = runBlocking {
        val store = Store(25)
        val decoder = Decoder(together = 4)
        val active = mutableListOf<Int>()
        val finished = mutableListOf<Long>()
        val out = LoudnessScanRunner(store, decoder, batchSize = 3).run(
            { false }, LoudnessScanRunner.Task.AnalysisWithLoudness, workers = { 4 }, workerContext = Dispatchers.IO, onActive = { active += it.size }, onFinished = { finished += it.id },
        )
        assertEquals(LoudnessScanRunner.Outcome.Done, out)
        assertEquals((1L..25L).toList(), finished.sorted())
        assertEquals(25, decoder.opened.size)
        assertEquals(4, decoder.most.get())
        assertEquals(List(22) { 4 } + listOf(3, 2, 1, 0), active)
        assertEquals(1, store.results.values.map { it!!.trackLufs!! }.toSet().size)
    }

    @Test fun withFewerWorkersTheSongsInFlightAreFinishedAndNoNewOnesStart() = runBlocking {
        val store = Store(12)
        var workers = 4
        val active = mutableListOf<Int>()
        LoudnessScanRunner(store, Decoder(together = 4)).run(
            { false }, LoudnessScanRunner.Task.AnalysisWithLoudness, workers = { workers }, workerContext = Dispatchers.IO, onActive = { active += it.size }, onFinished = { workers = 1 },
        )
        assertEquals(12, store.results.size)
        assertEquals(listOf(4, 3, 2) + List(9) { 1 } + 0, active)
    }

    @Test fun aPhoneWithoutEnoughDecodersGoesOnWithThoseItHas() = runBlocking {
        val store = Store(10)
        val decoder = Decoder(together = 2, available = 2)
        LoudnessScanRunner(store, decoder).run({ false }, LoudnessScanRunner.Task.AnalysisWithLoudness, workers = { 5 }, workerContext = Dispatchers.IO)
        // The songs that got no decoder at first are not lost for this run.
        assertEquals(10, store.results.size)
        assertEquals(2, decoder.most.get())
    }

    @Test fun stoppingEndsEverySongInFlight() = runBlocking {
        val store = Store(9)
        val stop = AtomicInteger()
        val decoder = Decoder(together = 3)
        val out = LoudnessScanRunner(store, decoder).run(
            { stop.get() > 0 }, workers = { 3 }, workerContext = Dispatchers.IO, onFinished = { stop.set(1) },
        )
        assertEquals(LoudnessScanRunner.Outcome.Stopped, out)
        assertEquals(0, decoder.open.get())
        assertTrue(store.results.size < 9)
    }
}
