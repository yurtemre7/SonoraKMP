package de.yurtemre.sonora.shared.audio.loudness

import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.ReplayGainInfo
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongShape
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoudnessScanRunnerTest {
    private val both = LoudnessScanRunner.Task.AnalysisWithLoudness

    private fun song(id: Long) = Song(id, "t$id", "a", "b", 1, "/m/$id.flac", fileSize = 1000L + id, lastModifiedMs = 50L)

    /** In-memory store: pending = songs nothing was written for. [refuse] ids make [write] return false (file changed meanwhile). */
    private class FakeStore(songs: List<Song>, val refuse: Set<Long> = emptySet(), val noShape: Set<Long> = emptySet()) : LoudnessStore {
        val shapes = LinkedHashMap<Long, SongShape>()
        override suspend fun wantsShape(song: Song) = song.id in noShape && song.id !in shapes
        override suspend fun current(song: Song) = all.firstOrNull { it.id == song.id }
        override suspend fun withoutShape(songs: List<Song>) = noShape
        override suspend fun writeShape(song: Song, shape: SongShape) { shapes[song.id] = shape }
        val results = LinkedHashMap<Long, R128Info>()
        val analyses = LinkedHashMap<Long, AnalysisInfo>()
        private val written = LinkedHashSet<Long>()
        private val all = songs
        override suspend fun pending(limit: Int) = all.filter { it.id !in written }.take(limit)
        override suspend fun pendingLoudness(limit: Int) = all.filter { it.r128.state == R128Info.STATE_NEVER && it.id !in results }.take(limit)
        override suspend fun write(song: Song, loudness: R128Info?, analysis: AnalysisInfo?): Boolean {
            if (song.id in refuse) return false
            loudness?.let { results[song.id] = it }
            analysis?.let { analyses[song.id] = it }
            written += song.id
            return true
        }
    }

    /** Sine of [amplitudeDb] dBFS at 1 kHz for [seconds], delivered in 4096-frame chunks; ids in [broken] cannot be opened. */
    private class FakeDecoder(
        val amplitudeDb: Double = -20.0,
        val seconds: Int = 3,
        val broken: Set<String> = emptySet(),
        val away: Set<String> = emptySet(),
        val onChunk: (path: String, index: Int) -> Unit = { _, _ -> },
    ) : PcmDecoder {
        val opened = mutableListOf<String>()
        override fun open(path: String): PcmStream {
            opened += path
            if (path in away) throw PcmUnavailableException("no such file")
            if (path in broken) error("no decoder")
            return object : PcmStream {
                override val sampleRate = 48_000
                override val channelCount = 2
                private var frame = 0
                private var index = 0
                private val total = sampleRate * seconds
                private val amp = 10.0.pow(amplitudeDb / 20.0)
                override fun read(): PcmChunk? {
                    if (frame >= total) return null
                    onChunk(path, index++)
                    val n = minOf(4096, total - frame)
                    val ch = Array(2) { FloatArray(n) { i -> (amp * sin(2 * PI * 1000 * (frame + i) / sampleRate)).toFloat() } }
                    frame += n
                    return PcmChunk(ch, n)
                }
                override fun close() {}
            }
        }
    }

    @Test fun scansEverythingAndCheckpointsEachSong() = runTest {
        val store = FakeStore((1L..5L).map { song(it) })
        val progress = mutableListOf<Int>()
        val out = LoudnessScanRunner(store, FakeDecoder(), batchSize = 2).run({ false }, both) { progress += it }
        assertEquals(LoudnessScanRunner.Outcome.Done, out)
        assertEquals(listOf(1, 2, 3, 4, 5), progress)
        val r = store.results.getValue(3)
        assertEquals(R128Info.STATE_DONE, r.state)
        // Stereo 1 kHz sine at -20 dBFS peak on both channels reads about -20 LUFS.
        assertTrue(r.trackLufs!! in -20.4..-19.6, "lufs ${r.trackLufs}")
        assertEquals(0.1, r.peak!!, 0.001)
        assertTrue(r.blocks > 0)
        assertEquals("1003:50", r.fileSig)
    }

    @Test fun aSongHeardAgainGetsItsShapeAndAFreshTempoButLosesNothingWhenThatFails() = runTest {
        val analysed = song(1).copy(analysis = AnalysisInfo(128.0, 0.9, 0.5, AnalysisInfo.STATE_DONE), r128 = R128Info(state = R128Info.STATE_DONE))
        val store = FakeStore(listOf(analysed), noShape = setOf(1))
        LoudnessScanRunner(store, FakeDecoder(seconds = 3)).run({ false }, both)
        assertEquals(3_000L, store.shapes.getValue(1).lengthMs)
        assertEquals(AnalysisInfo.STATE_DONE, store.analyses.getValue(1).state)
        assertTrue(store.results.isEmpty()) // the loudness of a file never changes

        val broken = FakeStore(listOf(analysed), noShape = setOf(1))
        LoudnessScanRunner(broken, FakeDecoder(broken = setOf("/m/1.flac"))).run({ false }, both)
        assertNull(broken.shapes.getValue(1).bands)
        assertTrue(broken.analyses.isEmpty()) // what was known about the song stays
    }

    @Test fun aSongCutShortByTheBudgetHasNoShape() = runTest {
        var clock = 0L
        val store = FakeStore(listOf(song(1)))
        LoudnessScanRunner(store, FakeDecoder(seconds = 30, onChunk = { _, _ -> clock += 100 }), nowMs = { clock }).run({ false }, both, budgetMs = 1_000)
        assertEquals(AnalysisInfo.STATE_DONE, store.analyses.getValue(1).state)
        assertNull(store.shapes.getValue(1).bands)
    }

    @Test fun stopBetweenSongsKeepsFinishedOnesOnly() = runTest {
        val store = FakeStore((1L..4L).map { song(it) })
        var stop = false
        val out = LoudnessScanRunner(store, FakeDecoder(), batchSize = 10).run({ stop }, both) { done -> if (done == 2) stop = true }
        assertEquals(LoudnessScanRunner.Outcome.Stopped, out)
        assertEquals(listOf(1L, 2L), store.results.keys.toList())
    }

    @Test fun stopInsideADecodeWritesNothingForThatSong() = runTest {
        val store = FakeStore(listOf(song(1), song(2)))
        var stop = false
        val decoder = FakeDecoder(onChunk = { path, i -> if (path.endsWith("/2.flac") && i == 3) stop = true })
        val out = LoudnessScanRunner(store, decoder).run({ stop }, both)
        assertEquals(LoudnessScanRunner.Outcome.Stopped, out)
        assertEquals(listOf(1L), store.results.keys.toList())
        // Song 2 is still pending, so the next run picks it up again.
        assertEquals(listOf(2L), store.pending(10).map { it.id })
    }

    @Test fun undecodableFileIsStoredAsFailedAndScanContinues() = runTest {
        val store = FakeStore(listOf(song(1), song(2), song(3)))
        val out = LoudnessScanRunner(store, FakeDecoder(broken = setOf("/m/2.flac"))).run({ false }, both)
        assertEquals(LoudnessScanRunner.Outcome.Done, out)
        val failed = store.results.getValue(2)
        assertEquals(R128Info.STATE_FAILED, failed.state)
        assertNull(failed.trackLufs)
        assertEquals(R128Info.STATE_DONE, store.results.getValue(1).state)
        assertEquals(R128Info.STATE_DONE, store.results.getValue(3).state)
    }

    @Test fun silenceIsADoneResultWithoutLoudness() = runTest {
        val store = FakeStore(listOf(song(1)))
        LoudnessScanRunner(store, FakeDecoder(amplitudeDb = -200.0)).run({ false }, both)
        val r = store.results.getValue(1)
        assertEquals(R128Info.STATE_DONE, r.state)
        assertNull(r.trackLufs)
        assertEquals(0, r.blocks)
    }

    @Test fun refusedWriteDoesNotLoopForever() = runTest {
        val store = FakeStore(listOf(song(1), song(2)), refuse = setOf(1L))
        val decoder = FakeDecoder()
        val out = LoudnessScanRunner(store, decoder, batchSize = 1).run({ false }, both)
        // Song 1 stays pending (its row changed), but is attempted once per run, so the run ends.
        assertEquals(LoudnessScanRunner.Outcome.Done, out)
        assertEquals(listOf("/m/1.flac", "/m/2.flac"), decoder.opened)
        assertFalse(1L in store.results)
        assertNotNull(store.results[2L])
    }

    @Test fun budgetEndsTheRunBetweenSongs() = runTest {
        val store = FakeStore((1L..5L).map { song(it) })
        var clock = 0L
        val runner = LoudnessScanRunner(store, FakeDecoder(), nowMs = { clock })
        val out = runner.run({ false }, both, budgetMs = 1_000) { clock += 600 }
        assertEquals(LoudnessScanRunner.Outcome.BudgetUsed, out)
        assertEquals(listOf(1L, 2L), store.results.keys.toList())
    }

    /** D-4: a recording of many hours was started again every night and never finished. */
    @Test fun aFileTooLongForOneRunIsJudgedByWhatWasHeard() = runTest {
        val store = FakeStore(listOf(song(1), song(2)))
        var clock = 0L
        val decoder = FakeDecoder(seconds = 20, onChunk = { _, _ -> clock += 10 })
        val out = LoudnessScanRunner(store, decoder, nowMs = { clock }).run({ false }, both, budgetMs = 1_000)
        assertEquals(LoudnessScanRunner.Outcome.BudgetUsed, out)
        val r = store.results.getValue(1)
        assertEquals(R128Info.STATE_DONE, r.state)
        assertTrue(r.trackLufs!! in -20.4..-19.6, "lufs ${r.trackLufs}")
        assertEquals(AnalysisInfo.STATE_DONE, store.analyses.getValue(1).state)
        assertEquals(1, decoder.opened.size)
        assertTrue(clock < 1_100, "went on until $clock")
    }

    /** With a whole run to itself it may well finish: it comes first the next time. */
    @Test fun aFileThatRunsOutOfTimeAfterOthersWaitsForTheNextRun() = runTest {
        val store = FakeStore(listOf(song(1), song(2)))
        var clock = 0L
        val decoder = FakeDecoder(seconds = 20, onChunk = { path, _ -> if (path.endsWith("/2.flac")) clock += 10 })
        val out = LoudnessScanRunner(store, decoder, nowMs = { clock }).run({ false }, both, budgetMs = 1_000)
        assertEquals(LoudnessScanRunner.Outcome.BudgetUsed, out)
        assertEquals(listOf(1L), store.results.keys.toList())
        assertEquals(listOf(2L), store.pending(10).map { it.id })
    }

    /** D-5: a memory card that was out, or a phone short on decoders, marked songs as failed for good. */
    @Test fun aFileThatCannotBeReadRightNowIsTriedAgainAnotherTime() = runTest {
        val store = FakeStore(listOf(song(1), song(2), song(3)))
        val decoder = FakeDecoder(
            away = setOf("/m/1.flac"),
            onChunk = { path, i -> if (path.endsWith("/2.flac") && i == 3) throw PcmUnavailableException("decoder taken away") },
        )
        val out = LoudnessScanRunner(store, decoder).run({ false }, both)
        assertEquals(LoudnessScanRunner.Outcome.Done, out)
        assertEquals(listOf(3L), store.results.keys.toList())
        assertEquals(listOf(1L, 2L), store.pending(10).map { it.id })
        assertEquals(3, decoder.opened.size)
    }

    /** D-6: samples read in the wrong format are noise far louder than any music. */
    @Test fun aLoudnessThatCannotBeIsNotStored() = runTest {
        val store = FakeStore(listOf(song(1)))
        LoudnessScanRunner(store, FakeDecoder(amplitudeDb = 40.0)).run({ false }, both)
        val r = store.results.getValue(1)
        assertEquals(R128Info.STATE_FAILED, r.state)
        assertNull(r.trackLufs)
        assertEquals(AnalysisInfo.STATE_FAILED, store.analyses.getValue(1).state)
    }

    @Test fun oneDecodePassFillsLoudnessAndAnalysis() = runTest {
        val store = FakeStore(listOf(song(1)))
        val decoder = FakeDecoder()
        LoudnessScanRunner(store, decoder).run({ false }, both)
        assertEquals(listOf("/m/1.flac"), decoder.opened) // one decode, both results
        assertEquals(R128Info.STATE_DONE, store.results.getValue(1).state)
        val a = store.analyses.getValue(1)
        assertEquals(AnalysisInfo.STATE_DONE, a.state)
        assertTrue(a.energy!! in 0.0..1.0)
        assertNull(a.bpm) // a steady tone has no pulse
    }

    @Test fun taggedSongOnlyGetsAnalysisNoLoudness() = runTest {
        val tagged = song(1).copy(replayGain = ReplayGainInfo(trackGain = -6.0, albumGain = null, trackPeak = null, albumPeak = null))
        val store = FakeStore(listOf(tagged))
        LoudnessScanRunner(store, FakeDecoder()).run({ false }, both)
        assertFalse(1L in store.results)
        assertEquals(AnalysisInfo.STATE_DONE, store.analyses.getValue(1).state)
    }

    @Test fun alreadyAnalysedUntaggedSongOnlyGetsLoudness() = runTest {
        val analysed = song(1).copy(analysis = AnalysisInfo(bpm = 120.0, bpmConfidence = 0.5, energy = 0.5, state = AnalysisInfo.STATE_DONE))
        val store = FakeStore(listOf(analysed))
        LoudnessScanRunner(store, FakeDecoder()).run({ false }, both)
        assertEquals(R128Info.STATE_DONE, store.results.getValue(1).state)
        assertFalse(1L in store.analyses)
    }

    @Test fun undecodableFileFailsBothParts() = runTest {
        val store = FakeStore(listOf(song(1)))
        LoudnessScanRunner(store, FakeDecoder(broken = setOf("/m/1.flac"))).run({ false }, both)
        assertEquals(R128Info.STATE_FAILED, store.results.getValue(1).state)
        val a = store.analyses.getValue(1)
        assertEquals(AnalysisInfo.STATE_FAILED, a.state)
        assertNull(a.bpm)
        assertNull(a.energy)
    }

    @Test fun thePlayingSongGetsItsMomentsButNoNewVolume() = runTest {
        val store = FakeStore(listOf(song(1), song(2)), noShape = setOf(1))
        val decoder = FakeDecoder()
        assertTrue(LoudnessScanRunner(store, decoder).runOne(song(1)))
        assertEquals(setOf(1L), store.shapes.keys)
        assertEquals(AnalysisInfo.STATE_DONE, store.analyses.getValue(1).state)
        assertTrue(store.results.isEmpty()) // its loudness would change the volume in the middle of the song
        assertFalse(LoudnessScanRunner(store, decoder).runOne(song(2))) // has one already
        assertFalse(LoudnessScanRunner(store, decoder).runOne(song(3))) // not in the library
        assertEquals(listOf("/m/1.flac"), decoder.opened)
    }

    @Test fun aPlayingSongThatFailedBeforeIsTriedAgain() = runTest {
        val failed = song(1).copy(analysis = AnalysisInfo(state = AnalysisInfo.STATE_FAILED))
        val store = FakeStore(listOf(failed), noShape = setOf(1))
        assertTrue(LoudnessScanRunner(store, FakeDecoder()).runOne(failed))
        assertEquals(AnalysisInfo.STATE_DONE, store.analyses.getValue(1).state)
        assertTrue(store.shapes.getValue(1).points > 0)
    }

    @Test fun aPlayingSongOutOfReachIsLeftForLater() = runTest {
        val store = FakeStore(listOf(song(1)), noShape = setOf(1))
        assertFalse(LoudnessScanRunner(store, FakeDecoder(away = setOf("/m/1.flac"))).runOne(song(1)))
        assertTrue(store.shapes.isEmpty() && store.analyses.isEmpty())
    }

    @Test fun aSongIsAnalysedAgainOnRequestAndKeepsWhatIsKnownWhenThatFails() = runTest {
        val known = song(1).copy(analysis = AnalysisInfo(120.0, 0.9, 0.4, AnalysisInfo.STATE_DONE))
        val store = FakeStore(listOf(known, song(2)))
        assertTrue(LoudnessScanRunner(store, FakeDecoder()).analyseAgain(known))
        assertTrue(store.results.isEmpty()) // that is for the idle job
        assertEquals(AnalysisInfo.STATE_DONE, store.analyses.getValue(1).state)
        assertNotNull(store.shapes.getValue(1).bands)

        val before = store.shapes.getValue(1)
        val broken = LoudnessScanRunner(store, FakeDecoder(broken = setOf("/m/1.flac", "/m/2.flac")))
        assertFalse(broken.analyseAgain(known))
        assertEquals(before, store.shapes.getValue(1))
        assertFalse(broken.analyseAgain(song(2)))
        assertEquals(AnalysisInfo.STATE_FAILED, store.analyses.getValue(2).state)
    }

    @Test fun theAnalysisAloneMeasuresNoLoudnessAndTheLoudnessAloneAnalysesNothing() = runTest {
        val store = FakeStore(listOf(song(1), song(2)))
        val decoder = FakeDecoder()
        LoudnessScanRunner(store, decoder).run({ false }, LoudnessScanRunner.Task.Analysis)
        assertEquals(setOf(1L, 2L), store.analyses.keys.toSet())
        assertEquals(setOf(1L, 2L), store.shapes.keys.toSet())
        assertTrue(store.results.isEmpty())

        store.analyses.clear()
        store.shapes.clear()
        LoudnessScanRunner(store, decoder).run({ false }, LoudnessScanRunner.Task.Loudness)
        assertEquals(setOf(1L, 2L), store.results.keys.toSet())
        assertTrue(store.results.getValue(1).trackLufs!! in -20.4..-19.6)
        assertTrue(store.analyses.isEmpty() && store.shapes.isEmpty())
    }
}
