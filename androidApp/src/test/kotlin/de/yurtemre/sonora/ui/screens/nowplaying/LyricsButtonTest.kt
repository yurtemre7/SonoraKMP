package de.yurtemre.sonora.ui.screens.nowplaying

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** D-120: the Lyrics button's labels, TalkBack state, taps, long press and accessibility action. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LyricsButtonTest {
    @get:Rule val compose = createComposeRule()

    private var view by mutableStateOf(NowPlayingView.Player)
    private var onArt by mutableStateOf(false)
    private val changes = mutableListOf<LyricsButtonState>()

    private fun show(hasCover: Boolean = true) = compose.setContent {
        MaterialTheme {
            ViewSwitcher(
                view = view,
                onViewChange = { onArt = false; view = it },
                lyrics = LyricsButtonState.of(view, onArt, hasCover),
                hasLyricsCover = hasCover,
                onLyricsChange = { changes += it; onArt = it.onCover; view = it.view },
            )
        }
    }

    private fun button(label: String): SemanticsNodeInteraction = compose.onNode(hasText(label))
    private fun state(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test fun tapsGoOffOnCoverFullOffWithDistinctLabelsAndStates() {
        show()
        button("Lyrics").assert(state("Off")).performClick()
        button("On cover").assert(state("On the cover")).performClick()
        button("Full lyrics").assert(state("Full view")).performClick()
        button("Lyrics").assert(state("Off"))
        assertEquals(listOf(LyricsButtonState.OnCover, LyricsButtonState.Full, LyricsButtonState.Off), changes)
    }

    @Test fun longPressJumpsToTheFullViewWithoutAlsoToggling() {
        show()
        button("Lyrics").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(listOf(LyricsButtonState.Full), changes)
        button("Full lyrics").assert(state("Full view"))
    }

    @Test fun longPressFromOnCoverJumpsToTheFullView() {
        show()
        button("Lyrics").performClick()
        button("On cover").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(listOf(LyricsButtonState.OnCover, LyricsButtonState.Full), changes)
        assertEquals(NowPlayingView.Lyrics, view)
    }

    @Test fun accessibilityActionOpensTheFullView() {
        show()
        val node = button("Lyrics").fetchSemanticsNode()
        val action = node.config[SemanticsActions.CustomActions].single { it.label == "Show full lyrics" }
        compose.runOnIdle { assertTrue(action.action()) }
        button("Full lyrics").assert(state("Full view"))
        assertTrue(button("Full lyrics").fetchSemanticsNode().config.getOrElseNullable(SemanticsActions.CustomActions) { null } == null)
    }

    @Test fun withoutACoverOnCoverNeverShows() {
        show(hasCover = false)
        button("Lyrics").performClick()
        button("Full lyrics").assert(state("Full view")).performClick()
        button("Lyrics").assert(state("Off"))
        assertEquals(listOf(LyricsButtonState.Full, LyricsButtonState.Off), changes)
    }
}
