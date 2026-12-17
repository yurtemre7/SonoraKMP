package de.yurtemre.sonora.theme

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.model.ThemeModeSetting
import android.app.UiModeManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NightModeSyncTest {
    private val context: Application get() = ApplicationProvider.getApplicationContext()

    @After
    fun reset() = AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_UNSPECIFIED)

    @Test
    fun settingMapsToPlatformNightMode() {
        assertEquals(UiModeManager.MODE_NIGHT_NO, NightModeSync.toUiModeNight(ThemeModeSetting.Light))
        assertEquals(UiModeManager.MODE_NIGHT_YES, NightModeSync.toUiModeNight(ThemeModeSetting.Dark))
        assertEquals(UiModeManager.MODE_NIGHT_AUTO, NightModeSync.toUiModeNight(ThemeModeSetting.System))
    }

    @Test
    fun applyOnApi31DoesNotThrowAndSetsAppCompatMode() {
        NightModeSync.apply(context, ThemeModeSetting.Dark)
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode())
    }

    @Test
    fun settingMapsToAppCompatNightMode() {
        assertEquals(AppCompatDelegate.MODE_NIGHT_NO, NightModeSync.toNightMode(ThemeModeSetting.Light))
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, NightModeSync.toNightMode(ThemeModeSetting.Dark))
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, NightModeSync.toNightMode(ThemeModeSetting.System))
    }

    @Test
    fun noMirrorFollowsTheSystem() {
        assertEquals(ThemeModeSetting.System, NightModeSync.read(context))
    }

    @Test
    fun mirrorRoundTripsEveryMode() {
        for (mode in ThemeModeSetting.entries) {
            NightModeSync.write(context, mode)
            assertEquals(mode, NightModeSync.read(context))
        }
    }

    @Test
    fun applyFromMirrorSetsTheDefaultNightMode() {
        NightModeSync.write(context, ThemeModeSetting.Dark)
        NightModeSync.applyFromMirror(context)
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode())
        NightModeSync.write(context, ThemeModeSetting.System)
        NightModeSync.applyFromMirror(context)
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.getDefaultNightMode())
    }
}
