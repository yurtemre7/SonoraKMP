package de.yurtemre.sonora.widget

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetAfterProcessDeathTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    /** After a restart of the phone, or an update while music played, widget and tile went on showing "playing". */
    @Test fun aNewProcessPlaysNothingYet() {
        val playing = WidgetState(hasTrack = true, title = "Song", artist = "Artist", artPath = null, playing = true)
        WidgetStateStore.save(app, playing)
        WidgetStateStore.onProcessStart(app)
        assertEquals(playing.copy(playing = false), WidgetStateStore.load(app))
    }
}
