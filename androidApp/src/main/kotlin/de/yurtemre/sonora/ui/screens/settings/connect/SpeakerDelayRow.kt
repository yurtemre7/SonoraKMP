package de.yurtemre.sonora.ui.screens.settings.connect

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.ui.screens.jam.SPEAKER_DELAY_STEP_MS
import de.yurtemre.sonora.ui.screens.jam.signedMs
import de.yurtemre.sonora.ui.screens.jam.snapSpeakerDelay
import de.yurtemre.sonora.ui.screens.jam.stepSpeakerDelay
import de.yurtemre.sonora.ui.screens.settings.SliderRow
import kotlin.math.roundToInt

private val Range = AppSettings.JAM_SPEAKER_DELAY_RANGE_MS

/** Jam speaker delay (−500..+500 ms, step 10, default 0; per device, not backed up). */
@Composable
internal fun SpeakerDelayRow(valueMs: Int, onChange: (Int) -> Unit) {
    SliderRow(
        title = stringResource(R.string.settings_speaker_delay),
        value = valueMs.toFloat(),
        range = Range.first.toFloat()..Range.last.toFloat(),
        step = SPEAKER_DELAY_STEP_MS.toFloat(),
        valueLabel = { stringResource(R.string.settings_speaker_delay_value, signedMs(it.roundToInt())) },
        onCommit = { onChange(it.roundToInt()) },
        lessLabel = stringResource(R.string.settings_speaker_delay_less),
        moreLabel = stringResource(R.string.settings_speaker_delay_more),
        icon = Icons.Rounded.Speaker,
        subtitle = stringResource(R.string.settings_speaker_delay_subtitle),
        snap = { snapSpeakerDelay(it).toFloat() },
        next = { value, direction -> stepSpeakerDelay(value.roundToInt(), direction).toFloat() },
    )
}
