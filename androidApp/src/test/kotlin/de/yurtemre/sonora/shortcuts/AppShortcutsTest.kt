package de.yurtemre.sonora.shortcuts

import android.app.Application
import android.content.Intent
import android.content.pm.ShortcutManager
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.MainActivity
import de.yurtemre.sonora.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppShortcutsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private fun published() = app.getSystemService(ShortcutManager::class.java).dynamicShortcuts.sortedBy { it.rank }

    @Test fun publishesTheFourInOrder() {
        AppShortcuts.publish(app)
        val labels = listOf(R.string.home_card_shuffle_all, R.string.shortcut_search, R.string.fav_title, R.string.driving_mode_title)
        assertEquals(labels.map(app::getString), published().map { it.shortLabel })
    }

    @Test fun eachOpensTheAppWithItsOwnAction() {
        AppShortcuts.publish(app)
        val intents = published().map { it.intent!! }
        assertEquals(LaunchAction.entries.toList(), intents.map(LaunchAction::from))
        intents.forEach { assertEquals(MainActivity::class.java.name, it.component?.className) }
    }

    @Test @Config(qualifiers = "ja") fun labelsFollowTheLanguage() {
        AppShortcuts.publish(app)
        assertEquals("検索", published()[1].shortLabel)
    }

    @Test fun aNormalStartHasNoAction() {
        assertNull(LaunchAction.from(null))
        assertNull(LaunchAction.from(Intent(Intent.ACTION_MAIN)))
    }

    /** Opened from Recents, Android hands over the old shortcut intent again. */
    @Test fun recentsDoesNotRepeatAShortcut() {
        val intent = Intent(LaunchAction.ShuffleAll.action)
        assertNotNull(LaunchAction.from(intent))
        assertNull(LaunchAction.from(intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }

    @Test fun iconsLoad() = LaunchAction.entries.forEach { assertNotNull(app.getDrawable(it.icon)) }
    @Test @Config(sdk = [25]) fun iconsLoadOnApi25() = LaunchAction.entries.forEach { assertNotNull(app.getDrawable(it.icon)) }
}
