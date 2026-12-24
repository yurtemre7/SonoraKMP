package de.yurtemre.sonora.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.JumpBackItem
import de.yurtemre.sonora.testing.testSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Quick start and Jump back in widgets: what a tap sends, and that every size shows whole buttons and covers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text sizes
class StartWidgetsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = AppWidgetManager.getInstance(app)
    private val density = app.resources.displayMetrics.density
    private val albums = (1L..4L).map {
        val song = testSong(it, "Song $it")
        JumpBackItem("Album $it with a long name", "Artist $it", song, listOf(song))
    }

    private fun add(provider: Class<out AppWidgetProvider>, layout: Int, w: Int, h: Int): Int {
        val id = shadowOf(manager).createWidget(provider, layout)
        shadowOf(manager).addBoundWidget(id, AppWidgetProviderInfo().apply { this.provider = ComponentName(app, provider) })
        manager.updateAppWidgetOptions(id, Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h)
        })
        return id
    }

    private fun drawn(id: Int, w: Int, h: Int): View = shadowOf(manager).getViewFor(id).apply {
        val pw = (w * density).toInt(); val ph = (h * density).toInt()
        measure(MeasureSpec.makeMeasureSpec(pw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ph, MeasureSpec.EXACTLY))
        layout(0, 0, pw, ph)
    }

    private fun quick(w: Int, h: Int): View {
        val id = add(QuickStartWidgetProvider::class.java, R.layout.widget_quick_start, w, h)
        QuickStartWidgetProvider().onUpdate(app, manager, intArrayOf(id))
        return drawn(id, w, h)
    }

    private fun jump(w: Int, h: Int, albums: List<JumpBackItem> = this.albums): View {
        val id = add(JumpBackWidgetProvider::class.java, R.layout.widget_jump_back, w, h)
        JumpBackWidget.render(app, intArrayOf(id), albums)
        return drawn(id, w, h)
    }

    private fun tapped(view: View): Intent {
        while (shadowOf(app).nextStartedService != null) Unit
        view.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        return shadowOf(app).nextStartedService ?: throw AssertionError("the tap starts nothing")
    }

    @Test fun quickStartButtonsStartTheirMusic() {
        val root = quick(320, 72)
        assertEquals(QuickStart.ShuffleAll, QuickStart.from(tapped(root.findViewById(R.id.quick_shuffle)).action))
        assertEquals(QuickStart.Favorites, QuickStart.from(tapped(root.findViewById(R.id.quick_favorites)).action))
        assertEquals(QuickStart.WeeklyMix, QuickStart.from(tapped(root.findViewById(R.id.quick_weekly)).action))
        assertEquals(app.getString(R.string.weekly_mix_title), root.findViewById<View>(R.id.quick_weekly).contentDescription)
    }

    @Test fun quickStartFitsEverySize() {
        for (w in 160..420 step 20) for (h in listOf(40, 56, 72, 110)) {
            val root = quick(w, h)
            for (id in listOf(R.id.quick_shuffle, R.id.quick_favorites, R.id.quick_weekly)) {
                val button = root.findViewById<ViewGroup>(id)
                assertTrue("a button has ${button.width / density} dp at ${w}x$h", button.width >= 40 * density)
                for (i in 0 until button.childCount) button.getChildAt(i).takeIf { it.visibility == View.VISIBLE }?.let {
                    assertTrue("cut off at ${w}x$h", it.top >= 0 && it.bottom <= button.height && it.right <= button.width)
                }
            }
        }
    }

    @Test fun eachCoverPlaysItsOwnAlbum() {
        val row = jump(320, 160).findViewById<ViewGroup>(R.id.jump_row)
        assertEquals(4, row.childCount)
        for (i in 0 until 4) {
            val intent = tapped(row.getChildAt(i))
            assertEquals(QuickStart.Album, QuickStart.from(intent.action))
            assertEquals(albums[i].albumName, intent.getStringExtra(QuickStart.EXTRA_ALBUM))
            assertEquals(albums[i].albumArtist, intent.getStringExtra(QuickStart.EXTRA_ALBUM_ARTIST))
        }
        assertEquals(app.getString(R.string.home_jump_play_cd, albums[0].albumName), row.getChildAt(0).contentDescription)
    }

    @Test fun jumpBackFitsEverySize() {
        for (w in 160..420 step 20) for (h in listOf(110, 130, 160, 200, 280)) {
            val row = jump(w, h).findViewById<ViewGroup>(R.id.jump_row)
            for (i in 0 until row.childCount) {
                val cell = row.getChildAt(i) as ViewGroup
                val cover = cell.findViewById<View>(R.id.jump_cover)
                val album = cell.findViewById<TextView>(R.id.jump_album)
                assertTrue("the cover has ${cover.height / density} dp at ${w}x$h", cover.height >= 48 * density)
                assertTrue("not square at ${w}x$h", kotlin.math.abs(cover.height - cover.width) <= 2)
                assertTrue("the cover is cut off at ${w}x$h", cover.top >= 0 && cover.left >= 0 && cover.right <= cell.width)
                assertTrue("the name (${album.top}..${album.bottom} of ${cell.height}, line ${album.lineHeight}, cover ${cover.height}) is cut off at ${w}x$h", album.bottom <= cell.height && album.height >= album.lineHeight)
            }
        }
    }

    @Test @Config(fontScale = 1.5f) fun jumpBackFitsEverySizeWithLargeText() = jumpBackFitsEverySize()

    @Test fun jumpBackSaysWhenNothingWasPlayedYet() {
        val root = jump(320, 160, emptyList())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.jump_empty).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.jump_row).visibility)
    }

    @Test fun jumpBackDrawnAgainDoesNotKeepOldAlbums() {
        val id = add(JumpBackWidgetProvider::class.java, R.layout.widget_jump_back, 320, 160)
        JumpBackWidget.render(app, intArrayOf(id), albums)
        JumpBackWidget.render(app, intArrayOf(id), albums.take(1))
        assertEquals(1, drawn(id, 320, 160).findViewById<ViewGroup>(R.id.jump_row).childCount)
    }
}
