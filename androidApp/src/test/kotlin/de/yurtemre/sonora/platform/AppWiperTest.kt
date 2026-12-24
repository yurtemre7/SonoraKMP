package de.yurtemre.sonora.platform

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration as WorkConfiguration
import androidx.work.WorkManager
import de.yurtemre.sonora.diagnostics.DiagnosticsLog
import de.yurtemre.sonora.shared.settings.RememberedPositionStore
import de.yurtemre.sonora.testing.startTestKoin
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** X-6: after *Delete all data* only the files that must stay are left in the app's folder. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppWiperTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val koin get() = GlobalContext.get()

    @Before fun setUp() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, WorkConfiguration.Builder().build())
        startTestKoin(app)
    }

    @After fun tearDown() = stopKoin()

    private fun file(path: String, text: String = "x") = File(app.filesDir, path).apply { parentFile?.mkdirs(); writeText(text) }

    @Test fun nothingAboutTheUserStaysBehind() {
        val traces = listOf(
            "remembered_sync.txt", "remembered_jam.txt", "device_sync/fingerprints.json", "device_sync/peers/a.json",
            "playback/positions.json", "artist_images/a.jpg", "diagnostics/previous_session.log",
        ).map(::file)
        val kept = listOf("trash/1/0-a.mp3", "tag_journal/a.json", "move_journal/a.json").map(::file)
        DiagnosticsLog.install(app)
        DiagnosticsLog.info("Test", "Anna's phone")
        koin.get<RememberedPositionStore>().remember("/m/book.mp3", 60_000)

        val jobs = koin.get<DataJobs>()
        jobs.wipe()
        val end = System.nanoTime() + 20_000_000_000
        while (jobs.wipeEnd.value == null && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }

        assertEquals(DataJobs.WipeEnd.Done, jobs.wipeEnd.value)
        assertEquals(emptyList<File>(), traces.filter { it.exists() })
        assertTrue(kept.all { it.exists() })
        assertNull(koin.get<RememberedPositionStore>().peek("/m/book.mp3"))
        assertTrue(DiagnosticsLog.currentEntries.value.none { "Anna" in it.message })
    }
}
