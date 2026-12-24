package de.yurtemre.sonora.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.os.Bundle
import android.view.View
import android.view.View.MeasureSpec
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Every size a launcher may give the widgets: buttons are never cut off, and the title keeps some room. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetSizeTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = AppWidgetManager.getInstance(app)

    private fun draw(provider: Class<out AppWidgetProvider>, layout: Int, widthDp: Int, heightDp: Int): View {
        WidgetStateStore.save(app, WidgetState(true, "A song", "An artist", null, playing = true))
        // Not created with its own provider: that one draws in the background too, at no particular size.
        val id = shadowOf(manager).createWidget(AppWidgetProvider::class.java, layout)
        shadowOf(manager).addBoundWidget(id, AppWidgetProviderInfo().apply { this.provider = ComponentName(app, provider) })
        manager.updateAppWidgetOptions(id, Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp)
        })
        WidgetRenderer.render(app, manager, intArrayOf(id))
        val density = app.resources.displayMetrics.density
        val w = (widthDp * density).toInt()
        val h = (heightDp * density).toInt()
        return shadowOf(manager).getViewFor(id).apply {
            measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            layout(0, 0, w, h)
        }
    }

    private fun View.right(root: View): Int = generateSequence(this) { v -> (v.parent as? View)?.takeIf { v !== root } }
        .takeWhile { it !== root }.sumOf { it.left } + width

    private fun check(root: View, size: String) {
        val density = app.resources.displayMetrics.density
        for (id in listOf(R.id.widget_previous, R.id.widget_play_pause, R.id.widget_next)) {
            val button = root.findViewById<View>(id)
            if (button.visibility != View.VISIBLE) continue
            val name = app.resources.getResourceEntryName(id)
            assertTrue("$name is squeezed at $size: ${button.width / density} dp", button.width >= 40 * density)
            assertTrue("$name is cut off at $size", button.right(root) <= root.width)
        }
        assertTrue("play is always there", root.findViewById<View>(R.id.widget_play_pause).visibility == View.VISIBLE)
        val title = root.findViewById<View>(R.id.widget_title).width / density
        assertTrue("the title has only $title dp at $size", title >= 48)
    }

    @Test fun barWidget() {
        for (w in 180..420 step 20) for (h in listOf(40, 60, 110)) {
            check(draw(NowPlayingWidgetProvider::class.java, R.layout.widget_now_playing, w, h), "${w}x$h")
        }
    }

    @Test fun squareWidget() {
        for (w in 110..260 step 10) {
            check(draw(SquareNowPlayingWidgetProvider::class.java, R.layout.widget_now_playing_square, w, w), "${w}x$w")
        }
    }
}
