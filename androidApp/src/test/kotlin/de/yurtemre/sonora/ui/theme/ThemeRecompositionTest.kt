package de.yurtemre.sonora.ui.theme

import android.app.Application
import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import java.lang.reflect.Method
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A new [ColorScheme] instance recomposes everything below the theme, whatever its parameters. These tests count how
 * often that happens, on a clock moved by hand: a theme that never settles would otherwise hang the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ThemeRecompositionTest {
    @get:Rule val compose = createComposeRule()

    private var source by mutableStateOf(ThemeColorSourceUi.Sleeve)
    private var mode by mutableStateOf(ThemeModeUi.Dark)
    private var amoled by mutableStateOf(false)
    private var seed by mutableStateOf<Color?>(null)
    private var loaded by mutableStateOf(true)
    private var configuration by mutableStateOf<Configuration?>(null)

    private var compositions = 0
    private val shown = mutableListOf<ColorScheme>()

    @Before fun manualClock() { compose.mainClock.autoAdvance = false }

    /** Takes nothing and reads only the scheme, like most of the app below the theme. */
    @Composable
    private fun Probe() {
        val scheme = MaterialTheme.colorScheme
        SideEffect { compositions++; shown += scheme }
    }

    /** The scheme a change is on its way to. */
    private lateinit var target: ColorScheme

    @Composable
    private fun TargetProbe() {
        val scheme = checkNotNull(LocalTargetColorScheme.current)
        SideEffect { target = scheme }
    }

    private fun show() {
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides (configuration ?: LocalConfiguration.current)) {
                SonoraTheme(source, mode, amoled, seed, loaded) { Probe(); TargetProbe() }
            }
        }
        frames(SETTLE_FRAMES)
        assertTrue("the probe was composed", compositions > 0)
        compositions = 0
    }

    private fun frames(n: Int) = repeat(n) {
        compose.waitForIdle() // hands state changes to the recomposer; does not move the clock
        compose.mainClock.advanceTimeByFrame()
    }

    /** The first composition is not enough: the endless loop this guards against starts when the theme runs a second time. */
    private fun assertStaysStill(what: String) {
        show()
        seed = Blue
        frames(SETTLE_FRAMES)
        compositions = 0
        frames(60)
        assertEquals("$what: compositions in 60 idle frames", 0, compositions)
    }

    @Test fun pitchBlackSettles() {
        amoled = true
        assertStaysStill("Sleeve, pitch black")
    }

    @Test fun pitchBlackNamedThemeSettles() {
        amoled = true
        source = ThemeColorSourceUi.Greenery
        assertStaysStill("Greenery, pitch black")
    }

    @Test fun albumArtSettles() {
        source = ThemeColorSourceUi.AlbumArt
        seed = Orange
        assertStaysStill("Album art")
    }

    @Test fun pitchBlackAlbumArtSettles() {
        amoled = true
        source = ThemeColorSourceUi.AlbumArt
        seed = Orange
        assertStaysStill("Album art, pitch black")
    }

    @Test fun materialYouSettles() {
        source = ThemeColorSourceUi.System
        assertStaysStill("Material You")
    }

    @Test fun aChangeThatLeavesTheColorsAloneRecomposesNothing() {
        show()
        seed = Orange // Sleeve has no use for it, but the theme runs again
        frames(SETTLE_FRAMES)
        assertEquals(0, compositions)
    }

    @Test fun aSongChangeFadesInAFewSteps() {
        source = ThemeColorSourceUi.AlbumArt
        seed = Orange
        show()
        val from = shown.last().primary
        shown.clear()
        seed = Blue
        frames(SETTLE_FRAMES)
        assertTrue("$compositions compositions", compositions in 4..8)
        val primaries = shown.map { it.primary }
        assertTrue("goes through colors in between", primaries.distinct().size >= 4)
        assertNotEquals(from, primaries.last())
        assertSame(target, shown.last())
    }

    /** As in MainActivity: the defaults until the settings are read, then the theme that was chosen. */
    @Test fun theChosenThemeIsThereAtOnceAfterStart() {
        loaded = false
        show()
        source = ThemeColorSourceUi.Merlot
        loaded = true
        frames(SETTLE_FRAMES)
        assertEquals(1, compositions)
        assertEquals(MerlotTheme.dark.primary, shown.last().primary)
    }

    @Test fun aSongChangeDuringAFadeGoesOnFromTheColorsOnScreen() {
        source = ThemeColorSourceUi.AlbumArt
        seed = Orange
        show()
        seed = Blue
        frames(5)
        assertNotSame("the fade is under way", target, shown.last())
        seed = Orange
        frames(1) // the old fade may still take a step in the frame that ends it
        val midway = shown.last()
        assertNotSame("does not jump to the target", target, midway)
        shown.clear()
        frames(SETTLE_FRAMES)
        val first = shown.first()
        assertNotSame("does not jump to the target", target, first)
        // Fades run in Oklab: there every channel of a color in between lies in between.
        fun channels(scheme: ColorScheme) = scheme.primary.convert(ColorSpaces.Oklab).run { listOf(red, green, blue) }
        for ((i, value) in channels(first).withIndex()) {
            val ends = listOf(channels(midway)[i], channels(target)[i])
            assertTrue("channel $i: $value, $ends", value in ends.min() - 0.005f..ends.max() + 0.005f)
        }
        assertSame(target, shown.last())
    }

    @Test fun reducedMotionShowsTheNewColorsAtOnce() {
        Settings.Global.putFloat(
            ApplicationProvider.getApplicationContext<Application>().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f,
        )
        source = ThemeColorSourceUi.AlbumArt
        seed = Orange
        show()
        seed = Blue
        frames(SETTLE_FRAMES)
        assertEquals(1, compositions)
        assertSame(target, shown.last())
    }

    @Test fun lightDarkAndPitchBlackStillSwitch() {
        show()
        assertEquals(SleeveDarkScheme.background, shown.last().background)
        amoled = true
        frames(SETTLE_FRAMES)
        assertEquals(Color.Black, shown.last().background)
        assertEquals(SleeveColors.AmoledContainer, shown.last().surfaceContainer)
        source = ThemeColorSourceUi.Greenery
        frames(SETTLE_FRAMES)
        assertEquals(GreeneryColors.AmoledContainer, shown.last().surfaceContainer)
        source = ThemeColorSourceUi.Merlot
        frames(SETTLE_FRAMES)
        assertEquals(AmoledColors.Container, shown.last().surfaceContainer)
        mode = ThemeModeUi.Light // pitch black is for dark only
        frames(SETTLE_FRAMES)
        assertEquals(MerlotTheme.light.background, shown.last().background)
        source = ThemeColorSourceUi.Sleeve
        mode = ThemeModeUi.System
        frames(SETTLE_FRAMES)
        assertEquals(SleeveLightScheme.background, shown.last().background)
    }

    /** A new wallpaper arrives as a new configuration. */
    @Test fun materialYouReadsTheSystemColorsAgainForANewConfiguration() {
        source = ThemeColorSourceUi.System
        show()
        val before = shown.last()
        configuration = Configuration(ApplicationProvider.getApplicationContext<Application>().resources.configuration)
            .apply { fontScale = 1.3f }
        frames(SETTLE_FRAMES)
        assertNotSame(before, shown.last())
    }

    @Test fun everyColorFades() {
        assertTrue(roles.size >= 48)
        val end = lerp(SleeveLightScheme, MerlotTheme.dark, 1f)
        val start = lerp(SleeveLightScheme, MerlotTheme.dark, 0f)
        roles.forEach {
            assertEquals(it.name, it.colorOf(MerlotTheme.dark), it.colorOf(end))
            assertEquals(it.name, it.colorOf(SleeveLightScheme), it.colorOf(start))
        }
    }

    /** Every color of a scheme, by its getter. */
    private val roles = ColorScheme::class.java.methods
        .filter { it.returnType == Long::class.javaPrimitiveType && it.parameterCount == 0 && it.name.startsWith("get") }

    private fun Method.colorOf(scheme: ColorScheme): Int = Color((invoke(scheme) as Long).toULong()).toArgb()

    private companion object {
        const val SETTLE_FRAMES = 60
        val Orange = Color(0xFFE5573B)
        val Blue = Color(0xFF2B4FD8)
    }
}
