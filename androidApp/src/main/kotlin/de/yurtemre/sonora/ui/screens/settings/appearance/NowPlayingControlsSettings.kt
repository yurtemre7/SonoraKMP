package de.yurtemre.sonora.ui.screens.settings.appearance

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.NowPlayingAction
import de.yurtemre.sonora.shared.model.NowPlayingActions
import de.yurtemre.sonora.shared.model.SeekbarStyle
import de.yurtemre.sonora.ui.screens.settings.ConnectedChoice
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow

/** Seek bar style: wavy or flat; the live preview above shows the result. */
@Composable
internal fun SeekbarStylePicker(selected: SeekbarStyle, onSelect: (SeekbarStyle) -> Unit) {
    Column {
        SettingsRow(stringResource(R.string.np_ctrl_seekbar_title), icon = Icons.Rounded.LinearScale)
        ConnectedChoice(
            options = SeekbarStyle.entries,
            selected = selected,
            onSelect = onSelect,
            label = { stringResource(it.labelRes) },
        )
        AnimatedContent(selected, label = "seekbarStyleDesc") { style ->
            SettingsNote(stringResource(style.descRes))
        }
    }
}

/** One row per action: a switch to show it, and (while shown) move up / down buttons for the order. */
@Composable
internal fun NowPlayingActionsEditor(shown: List<NowPlayingAction>, onChange: (List<NowPlayingAction>) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val upLabel = stringResource(R.string.home_layout_move_up)
    val downLabel = stringResource(R.string.home_layout_move_down)
    Column {
        SettingsRow(stringResource(R.string.np_ctrl_actions_title))
        SettingsNote(stringResource(R.string.np_ctrl_actions_explainer))
        NowPlayingActions.withHidden(shown).forEach { action ->
            val on = action in shown
            val index = shown.indexOf(action)
            val name = stringResource(action.labelRes)
            val state = stringResource(if (on) R.string.np_ctrl_action_shown else R.string.np_ctrl_action_hidden, name)
            SettingsRow(
                title = name,
                icon = action.icon,
                modifier = Modifier
                    .toggleable(value = on, role = Role.Switch) { checked ->
                        haptics.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                        onChange(if (checked) shown + action else shown - action)
                    }
                    .semantics { contentDescription = state },
                trailing = {
                    if (on) {
                        IconButton(onClick = { onChange(NowPlayingActions.move(shown, action, -1)) }, enabled = index > 0, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.ArrowUpward, upLabel)
                        }
                        IconButton(onClick = { onChange(NowPlayingActions.move(shown, action, 1)) }, enabled = index < shown.lastIndex, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.ArrowDownward, downLabel)
                        }
                    }
                    Switch(checked = on, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics { })
                },
            )
        }
        TextButton(onClick = { onChange(NowPlayingActions.default) }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(stringResource(R.string.np_ctrl_actions_reset))
        }
    }
}

internal val NowPlayingAction.icon: ImageVector get() = when (this) {
    NowPlayingAction.Favorite -> Icons.Filled.Favorite
    NowPlayingAction.Mfx -> Icons.Filled.GraphicEq
    NowPlayingAction.Output -> Icons.Filled.Speaker
    NowPlayingAction.Sleep -> Icons.Filled.Bedtime
}

internal val NowPlayingAction.labelRes: Int get() = when (this) {
    NowPlayingAction.Favorite -> R.string.np_favorite
    NowPlayingAction.Mfx -> R.string.np_mfx
    NowPlayingAction.Output -> R.string.np_output_switcher
    NowPlayingAction.Sleep -> R.string.np_sleep_timer
}

internal val SeekbarStyle.labelRes: Int get() = when (this) {
    SeekbarStyle.Wavy -> R.string.np_ctrl_seekbar_wavy
    SeekbarStyle.Flat -> R.string.np_ctrl_seekbar_flat
}

internal val SeekbarStyle.descRes: Int get() = when (this) {
    SeekbarStyle.Wavy -> R.string.np_ctrl_seekbar_wavy_desc
    SeekbarStyle.Flat -> R.string.np_ctrl_seekbar_flat_desc
}
