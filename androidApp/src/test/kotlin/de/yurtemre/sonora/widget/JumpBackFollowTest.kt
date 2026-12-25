package de.yurtemre.sonora.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.FakeStats
import de.yurtemre.sonora.testing.testSong
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The playback service follows the statistics for the Jump back in widget only while there is one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class JumpBackFollowTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test fun statisticsAreFollowedOnceAWidgetIsPlaced() = runBlocking {
        val stats = FakeStats(StatsSnapshot(songs = mapOf(1L to SongStats(plays = 1, lastPlayedAtMs = 1_000))))
        val job = launch { JumpBackWidget.follow(app, FakeLibrary(listOf(testSong(1, "a"))), stats) }
        delay(500)
        assertEquals("nothing to draw", 0, stats.state.subscriptionCount.value)

        val manager = shadowOf(AppWidgetManager.getInstance(app))
        val id = manager.createWidget(JumpBackWidgetProvider::class.java, R.layout.widget_jump_back)
        manager.addBoundWidget(id, AppWidgetProviderInfo().apply { provider = ComponentName(app, JumpBackWidgetProvider::class.java) })
        JumpBackWidgetProvider().onReceive(app, Intent(AppWidgetManager.ACTION_APPWIDGET_ENABLED))
        withTimeout(20_000) {
            stats.state.subscriptionCount.first { it == 1 }
            while (manager.getViewFor(id)?.findViewById<ViewGroup>(R.id.jump_row)?.childCount != 1) delay(20)
        }
        job.cancelAndJoin()
    }
}
