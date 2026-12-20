package de.yurtemre.sonora.ui.screens.nowplaying

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** D-120: the Lyrics button's name, labels, TalkBack state, taps, long press and accessibility action. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricsButtonTest {
    @get:Rule val compose = createComposeRule()

    private var view by mutableStateOf(NowPlayingView.Player)
    private var onArt by mutableStateOf(false)
    private val changes = mutableListOf<LyricsButtonState>()
    /** The label most recently laid out, and whether each label overflowed. */
    private var label = ""
    private val overflows = mutableMapOf<String, Boolean>()

    private fun show(hasCover: Boolean = true, fontScale: Float = 1f) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, fontScale),
            LocalLyricsLabelProbe provides { text, over -> label = text; overflows[text] = over },
        ) {
            SonoraTheme {
                // A 360 dp phone less the player's 16 dp side padding.
                Box(Modifier.width(360.dp).padding(horizontal = 16.dp)) {
                    ViewSwitcher(
                        view = view,
                        onViewChange = { onArt = false; view = it },
                        lyrics = LyricsButtonState.of(view, onArt, hasCover),
                        hasLyricsCover = hasCover,
                        onLyricsChange = { changes += it; onArt = it.onCover; view = it.view },
                    )
                }
            }
        }
    }

    /** The Lyrics button: its accessible name is "Lyrics" in every state. */
    private fun lyrics(name: String = "Lyrics"): SemanticsNodeInteraction = compose.onNode(hasContentDescription(name))
    private fun state(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)
    private fun nameIsOnlyLyrics() = SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Lyrics"))
    private fun shows(expected: String) {
        compose.waitForIdle()
        assertEquals(expected, label)
    }

    @Test fun tapsGoOffOnCoverFullOffWithAStableNameAndDistinctStates() {
        show()
        lyrics().assert(nameIsOnlyLyrics()).assert(state("Off")); shows("Lyrics")
        lyrics().performClick()
        lyrics().assert(nameIsOnlyLyrics()).assert(state("On the cover")); shows("Cover")
        lyrics().performClick()
        lyrics().assert(nameIsOnlyLyrics()).assert(state("Full view")); shows("Full")
        lyrics().performClick()
        lyrics().assert(nameIsOnlyLyrics()).assert(state("Off")); shows("Lyrics")
        assertEquals(listOf(LyricsButtonState.OnCover, LyricsButtonState.Full, LyricsButtonState.Off), changes)
        // The visible label is not part of the accessible text (it would repeat the state).
        assertNull(lyrics().fetchSemanticsNode().config.getOrElseNullable(SemanticsProperties.Text) { null })
    }

    @Test fun longPressJumpsToTheFullViewWithoutAlsoToggling() {
        show()
        lyrics().performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(listOf(LyricsButtonState.Full), changes)
        lyrics().assert(state("Full view"))
    }

    @Test fun longPressFromOnCoverJumpsToTheFullView() {
        show()
        lyrics().performClick()
        lyrics().performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(listOf(LyricsButtonState.OnCover, LyricsButtonState.Full), changes)
        assertEquals(NowPlayingView.Lyrics, view)
    }

    @Test fun longPressInFullChangesNothing() {
        view = NowPlayingView.Lyrics
        show()
        lyrics().performTouchInput { longClick() }
        compose.waitForIdle()
        // No jump (already full) and the gesture is not taken: the release is the button's own tap, Full → Off.
        assertEquals(listOf(LyricsButtonState.Off), changes)
    }

    @Test fun aTapReleasedBeforeTheTimeoutTogglesOnce() {
        show()
        lyrics().performTouchInput { down(center); advanceEventTime(100); up() }
        compose.waitForIdle()
        assertEquals(listOf(LyricsButtonState.OnCover), changes)
    }

    @Test fun aDragPastTheSlopIsNotALongPress() {
        show()
        lyrics().performTouchInput {
            down(center)
            moveBy(Offset(viewConfiguration.touchSlop * 3, 0f))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 200)
            moveBy(Offset(1f, 0f))
            up()
        }
        compose.waitForIdle()
        assertFalse(changes.contains(LyricsButtonState.Full))
    }

    @Test fun accessibilityActionOpensTheFullView() {
        show()
        val action = lyrics().fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "Show full lyrics" }
        compose.runOnIdle { assertTrue(action.action()) }
        lyrics().assert(state("Full view"))
        assertNull(lyrics().fetchSemanticsNode().config.getOrElseNullable(SemanticsActions.CustomActions) { null })
    }

    @Test fun withoutACoverOnCoverNeverShows() {
        show(hasCover = false)
        lyrics().performClick()
        lyrics().assert(state("Full view")); shows("Full")
        lyrics().performClick()
        lyrics().assert(state("Off"))
        assertEquals(listOf(LyricsButtonState.Full, LyricsButtonState.Off), changes)
    }

    private fun labelsAt(fontScale: Float, name: String = "Lyrics"): Map<String, Boolean> {
        show(fontScale = fontScale)
        lyrics(name).performClick()
        compose.waitForIdle()
        lyrics(name).performClick()
        compose.waitForIdle()
        println("Lyrics labels at 360 dp, font scale $fontScale, overflowing: $overflows")
        return overflows.toMap()
    }

    /** Every Lyrics label laid out at font scale 1 on a 360 dp phone fits without an ellipsis. */
    private fun assertLabelsFit(onCover: String, full: String, name: String = "Lyrics") {
        val over = labelsAt(1f, name)
        assertEquals("overflowing: $over", false, over[onCover])
        assertEquals("overflowing: $over", false, over[full])
    }

    @Test fun labelsFitAt360dpAndFontScale1() = assertLabelsFit("Cover", "Full")

    @Config(qualifiers = "ja-w360dp-h640dp-mdpi")
    @Test fun japaneseLabelsFitAt360dpAndFontScale1() = assertLabelsFit("カバー上", "全画面", name = "歌詞")

    @Config(qualifiers = "tr-w360dp-h640dp-mdpi")
    @Test fun turkishLabelsFitAt360dpAndFontScale1() = assertLabelsFit("Kapak", "Tam ekran", name = "Sözler")

    @Test fun labelsAtFontScale13MayEllipsize() {
        // Ellipsis is allowed at a large font scale; this records what happens and checks the labels still lay out.
        val over = labelsAt(1.3f)
        assertTrue("laid out: $over", over.containsKey("Cover") && over.containsKey("Full"))
    }
}
