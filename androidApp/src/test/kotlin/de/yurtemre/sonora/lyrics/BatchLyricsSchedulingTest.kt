package de.yurtemre.sonora.lyrics

import android.app.Application
import androidx.work.NetworkType
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BatchLyricsSchedulingTest {
    @Test
    fun startsAtOnceOnWifiOnly() {
        val spec = WorkManagerLyricsJob.request(mobileData = false).workSpec
        assertEquals(NetworkType.UNMETERED, spec.constraints.requiredNetworkType)
        assertTrue(spec.expedited)
        assertEquals(0, spec.initialDelay)
    }

    @Test
    fun aPausedRunWaitsForItsTime() {
        val spec = WorkManagerLyricsJob.request(mobileData = true, delayMs = 5_000).workSpec
        assertEquals(NetworkType.CONNECTED, spec.constraints.requiredNetworkType)
        assertFalse(spec.expedited) // WorkManager refuses expedited work with a delay
        assertEquals(5_000, spec.initialDelay)
    }
}
