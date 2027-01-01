package de.yurtemre.sonora.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.SeekbarStyle
import de.yurtemre.sonora.shared.model.SongMoment
import de.yurtemre.sonora.shared.model.SongMoment.Kind
import de.yurtemre.sonora.shared.model.SongShape
import de.yurtemre.sonora.ui.components.MomentsStatus
import de.yurtemre.sonora.ui.components.WavySeekBar
import de.yurtemre.sonora.ui.components.momentsStatus
import de.yurtemre.sonora.ui.components.sampleWaveform
import de.yurtemre.sonora.ui.screens.nowplaying.sheets.MomentsSheet
import de.yurtemre.sonora.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The moments of a song (D-167) on the seek bar and in their list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SeekBarMomentsTest {
    @get:Rule val compose = createComposeRule()
    private val res = ApplicationProvider.getApplicationContext<Application>().resources
    private val moments = listOf(SongMoment(60_000, Kind.Break), SongMoment(90_000, Kind.Drop), SongMoment(150_000, Kind.Part))

    private fun label(kind: Int, time: String) = res.getString(R.string.moment_label, res.getString(kind), time)

    @Test fun namesTheNextMomentAndOpensTheList() {
        val position = mutableLongStateOf(10_000)
        var opened = 0
        compose.setContent {
            SonoraTheme {
                WavySeekBar(position.longValue, 180_000, false, {}, style = SeekbarStyle.Flat, moments = moments, onMoments = { opened++ })
            }
        }
        compose.onNodeWithText(label(R.string.moment_break, "1:00")).assertIsDisplayed()
        position.longValue = 61_000
        compose.onNodeWithText(label(R.string.moment_drop, "1:30")).performClick()
        compose.runOnIdle { assertEquals(1, opened) }
        position.longValue = 170_000 // all have passed: the last one stays, so the list can still be opened
        compose.onNodeWithText(label(R.string.moment_part, "2:30")).assertIsDisplayed()
    }

    @Test fun aTapInTheListPlaysFromThere() {
        val jumps = mutableListOf<Long>()
        compose.setContent { SonoraTheme { MomentsSheet(moments, MomentsStatus.Known, 0, onJump = { jumps += it }, onSetDrop = { _, _ -> }, onSetEnd = { _, _ -> }, onDismiss = {}) } }
        compose.onNodeWithText(res.getString(R.string.moment_drop)).performClick()
        compose.runOnIdle { assertEquals(listOf(90_000L), jumps) }
    }

    @Test fun flagsQuestionsAndTheButtonCorrectTheApp() {
        val said = mutableListOf<Pair<Long, Boolean>>()
        val shown = mutableStateOf(moments)
        val position = mutableLongStateOf(120_400)
        compose.setContent {
            SonoraTheme { MomentsSheet(shown.value, MomentsStatus.Known, position.longValue, onJump = {}, onSetDrop = { at, yes -> said += at to yes }, onSetEnd = { _, _ -> }, onDismiss = {}) }
        }
        compose.onNodeWithContentDescription(res.getString(R.string.moments_flag, "1:30")).performClick()
        compose.onNodeWithContentDescription(res.getString(R.string.moments_flag, "1:00")).performClick()
        compose.onNodeWithText(res.getString(R.string.moments_mark_here, "2:00")).performClick()
        position.longValue = 151_000 // just after a moment that was found: that one is meant
        compose.onNodeWithText(res.getString(R.string.moments_mark_here, "2:31")).performClick()
        shown.value = listOf(SongMoment(70_000, Kind.Maybe))
        compose.onNodeWithText(res.getString(R.string.moments_yes)).performClick()
        compose.onNodeWithText(res.getString(R.string.moments_no)).performClick()
        compose.runOnIdle {
            assertEquals(listOf(90_000L to false, 60_000L to true, 120_400L to true, 150_000L to true, 70_000L to true, 70_000L to false), said)
        }
    }

    @Test fun introAndOutroCanBeTakenAwayAndMoved() {
        val said = mutableListOf<Pair<Kind, Long?>>()
        val ends = listOf(SongMoment(20_000, Kind.Intro), SongMoment(160_000, Kind.Outro))
        compose.setContent {
            SonoraTheme { MomentsSheet(ends, MomentsStatus.Known, 30_000, onJump = {}, onSetDrop = { _, _ -> }, onSetEnd = { kind, at -> said += kind to at }, onDismiss = {}) }
        }
        compose.onNodeWithContentDescription(res.getString(R.string.moments_no_intro)).performClick()
        compose.onNodeWithContentDescription(res.getString(R.string.moments_no_outro)).performClick()
        compose.onNodeWithText(res.getString(R.string.moments_intro_here)).performClick()
        compose.onNodeWithText(res.getString(R.string.moments_outro_here)).performClick()
        compose.runOnIdle { assertEquals(listOf(Kind.Intro to null, Kind.Outro to null, Kind.Intro to 30_000L, Kind.Outro to 30_000L), said) }
    }

    @Test fun theListSaysWhyItIsEmpty() {
        val status = mutableStateOf(MomentsStatus.Known)
        compose.setContent { SonoraTheme { MomentsSheet(emptyList(), status.value, 0, onJump = {}, onSetDrop = { _, _ -> }, onSetEnd = { _, _ -> }, onDismiss = {}) } }
        for ((now, hint) in listOf(
            MomentsStatus.Known to R.string.moments_hint_no_drop, MomentsStatus.Analysing to R.string.moments_hint_analysing,
            MomentsStatus.Unreadable to R.string.moments_hint_unreadable, MomentsStatus.NotAnalysed to R.string.moments_hint_not_analysed,
        )) {
            status.value = now
            compose.onNodeWithText(res.getString(hint)).assertIsDisplayed()
        }
    }

    @Test fun notAnalysedFailedAndNothingFoundAreDifferentThings() {
        val quiet = SongShape(emptyList(), 1_000, ByteArray(3))
        assertEquals(MomentsStatus.NotAnalysed, momentsStatus(null, false))
        assertEquals(MomentsStatus.Analysing, momentsStatus(null, true))
        assertEquals(MomentsStatus.Analysing, momentsStatus(SongShape.Unreadable, true))
        assertEquals(MomentsStatus.Unreadable, momentsStatus(SongShape.Unreadable, false))
        assertEquals(MomentsStatus.Known, momentsStatus(quiet, false))
        var opened = 0
        compose.setContent { SonoraTheme { WavySeekBar(0, 180_000, false, {}, style = SeekbarStyle.Flat, onMoments = { opened++ }, noMoments = "why") } }
        compose.onNodeWithText("why").performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test fun waveformStyleWorksWithAndWithoutAnAnalysedSong() {
        compose.setContent {
            SonoraTheme {
                Column(Modifier.background(MaterialTheme.colorScheme.surface).padding(16.dp)) {
                    WavySeekBar(10_000, 180_000, true, {}, style = SeekbarStyle.Waveform)
                    WavySeekBar(80_000, 200_000, true, {}, style = SeekbarStyle.Waveform, moments = moments, waveform = ::sampleWaveform)
                }
            }
        }
        compose.onNodeWithText(label(R.string.moment_drop, "1:30")).assertIsDisplayed()
    }
}
