package de.yurtemre.sonora.loudness

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import de.yurtemre.sonora.shared.audio.loudness.LoudnessScanRunner
import de.yurtemre.sonora.shared.audio.loudness.LoudnessStore
import de.yurtemre.sonora.shared.audio.loudness.PcmDecoder
import de.yurtemre.sonora.shared.db.DaoLoudnessStore
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import org.koin.core.context.GlobalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The analysis job with the real WorkManager: it is accepted, and a library too big for one run gets the next one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class R128JobTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val pending = mutableListOf(Song(1, "t", "a", "b", 1, "/m/1.mp3"))
    /** How far the clock moves each time the runner looks at it. */
    private var clockStepMs = 0L

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        startTestKoin(app)
        val store = object : LoudnessStore {
            override suspend fun pending(limit: Int) = pending.take(limit)
            override suspend fun write(song: Song, loudness: R128Info?, analysis: AnalysisInfo?) = pending.remove(song)
        }
        var now = 0L
        loadKoinModules(module {
            factory { LoudnessScanRunner(store, { error("not audio") }, nowMs = { now += clockStepMs; now }) }
        })
    }

    @After fun tearDown() {
        // Not closed: WorkManager is one per process, and the tests that run after this one would get the closed one.
        WorkManager.getInstance(app).cancelAllWork()
        stopKoin()
    }

    private fun jobs() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(R128Scheduling.UNIQUE).get()
    private fun waiting() = jobs().filter { it.state == WorkInfo.State.ENQUEUED }

    /** Charging, idle and the rest are given: runs the one waiting job to its end, and returns what waits after it. */
    private fun run(): List<WorkInfo> = runBlocking {
        val id = waiting().single().id
        WorkManagerTestInitHelper.getTestDriver(app)!!.setAllConstraintsMet(id)
        withTimeout(10_000) {
            // The job works on other threads, so everything is judged from one look: between two, it may start or end.
            var now = jobs()
            while (now.any { it.id == id && !it.state.isFinished && !it.isRetry }) {
                delay(20)
                now = jobs()
            }
            now.filter { it.state == WorkInfo.State.ENQUEUED }
        }
    }

    private val WorkInfo.isRetry get() = state == WorkInfo.State.ENQUEUED && runAttemptCount > 0

    @Test fun theOvernightJobIsAccepted() {
        R128Scheduling.schedule(app)
        val c = waiting().single().constraints
        assertTrue(c.requiresDeviceIdle() && c.requiresCharging())
    }

    @Test fun anotherAppStartKeepsTheWaitingJob() {
        R128Scheduling.schedule(app)
        val first = waiting().single().id
        R128Scheduling.schedule(app)
        assertEquals(first, waiting().single().id)
    }

    @Test fun aFinishedLibraryLeavesNoJob() {
        R128Scheduling.schedule(app)
        assertTrue(run().isEmpty())
        assertTrue(pending.isEmpty())
    }

    @Test fun aRunThatUsedItsTimeIsFollowedByAFreshOneInTheSameNight() {
        clockStepMs = 60 * 60 * 1000
        R128Scheduling.schedule(app)
        repeat(3) {
            val next = run().single()
            assertTrue(next.constraints.requiresDeviceIdle())
            // A retry would wait longer after every run, up to five hours.
            assertEquals(0, next.runAttemptCount)
        }
    }

    @Test fun analyseNowGoesOnWithoutWaitingForIdleOrTheCharger() {
        clockStepMs = 60 * 60 * 1000
        R128Scheduling.scanNow(app)
        val next = run().single()
        assertFalse(next.constraints.requiresDeviceIdle())
        assertFalse(next.constraints.requiresCharging())
        assertTrue(next.constraints.requiresBatteryNotLow())
        assertEquals(0, next.runAttemptCount)
    }

    @Test fun thePageSeesWhatTheJobDoesAndPausingGoesBackToWaiting() = runBlocking {
        val library = GlobalContext.get().get<LibraryAnalysis>()
        val settings = GlobalContext.get().get<SettingsRepository>()
        assertEquals(LibraryAnalysis.Run.None, library.run.first())
        R128Scheduling.schedule(app)
        assertEquals(LibraryAnalysis.Run.WaitsForCharger, library.run.first())
        library.start()
        assertEquals(LibraryAnalysis.Run.Starting, library.run.first())
        library.pause()
        assertEquals(LibraryAnalysis.Run.WaitsForCharger, library.run.first())
        settings.setScanLoudness(false)
        settings.setMeasureLoudness(false)
        library.start()
        R128Scheduling.cancelAutomatic(app)
        assertEquals("the switch is only about what runs by itself", LibraryAnalysis.Run.Starting, library.run.first())
        library.pause()
        assertEquals(LibraryAnalysis.Run.None, library.run.first())
    }

    @Test fun analyseNowWorksWithTheAutomaticAnalysisOff() {
        runBlocking { GlobalContext.get().get<SettingsRepository>().setScanLoudness(false) }
        R128Scheduling.scanNow(app)
        assertTrue(run().isEmpty())
        assertTrue(pending.isEmpty())
    }

    private val db get() = GlobalContext.get().get<SonoraDatabase>()
    private val opened = mutableListOf<String>()

    /** The real library: 1 needs everything, 2 was analysed and has no loudness yet. No file can be read, so each is tried once. */
    private fun useTheDatabase() = runBlocking {
        val decoder = PcmDecoder { synchronized(opened) { opened += it }; error("not audio") }
        loadKoinModules(module { factory { LoudnessScanRunner(DaoLoudnessStore(db.songDao(), db.songShapeDao()), decoder) } })
        fun row(id: Long) = SongEntity(id = id, title = "t", artist = "a", album = "b", durationMs = 1, filePath = "/m/$id.mp3", rgScanned = true)
        db.songDao().upsertAll(listOf(row(1), row(2).copy(analysisState = AnalysisInfo.STATE_FAILED)))
    }

    private fun waitingForLoudness() = runBlocking { db.songDao().countPendingLoudness() }

    @Test fun analyseNowLeavesTheLoudnessToAJobThatWaitsForChargerAndIdle() {
        useTheDatabase()
        R128Scheduling.scanNow(app)
        val next = run().single()
        assertEquals(listOf("/m/1.mp3"), opened)
        assertEquals(2, waitingForLoudness())
        assertTrue(next.constraints.requiresDeviceIdle() && next.constraints.requiresCharging())
        assertTrue(run().isEmpty())
        assertEquals(0, waitingForLoudness())
    }

    @Test fun theIdleJobMeasuresWhatItAnalysesInOneGoAndThenTheRest() {
        useTheDatabase()
        R128Scheduling.schedule(app)
        assertEquals(1, run().size)
        assertEquals(1, waitingForLoudness())
        assertTrue(run().isEmpty())
        assertEquals(listOf("/m/1.mp3", "/m/2.mp3"), opened)
        assertEquals(0, waitingForLoudness())
    }

    @Test fun eachOfTheTwoSwitchesIsForItself() {
        useTheDatabase()
        val settings = GlobalContext.get().get<SettingsRepository>()
        runBlocking { settings.setMeasureLoudness(false) }
        R128Scheduling.schedule(app)
        assertTrue(run().isEmpty())
        assertEquals(listOf("/m/1.mp3"), opened)
        assertEquals(2, waitingForLoudness())
        runBlocking {
            settings.setMeasureLoudness(true)
            settings.setScanLoudness(false)
            db.songDao().retryFailedScans()
        }
        R128Scheduling.schedule(app)
        assertTrue(run().isEmpty())
        assertEquals(0, waitingForLoudness())
        assertEquals("the analysis is off", 2, runBlocking { db.songDao().countPendingAnalysis() })
    }
}
