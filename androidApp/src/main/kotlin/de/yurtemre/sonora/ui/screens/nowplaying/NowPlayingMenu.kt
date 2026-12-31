package de.yurtemre.sonora.ui.screens.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.components.AppDropdownMenu
import de.yurtemre.sonora.ui.components.AppMenuItem
import de.yurtemre.sonora.ui.screens.jam.JamMenuItems
import de.yurtemre.sonora.ui.screens.jam.JamPlayerUi

/**
 * Now Playing's single "More options" menu: Song info, Driving mode, A-B loop and Moments (each only when a song is
 * playing; the last two also only when seeking is allowed, Moments not for a podcast), a divider, then the Jam group. The button uses
 * LocalContentColor (readable on cover-led styles); the popup itself uses the real app theme.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingMenu(
    ui: JamPlayerUi,
    hasSong: Boolean,
    onSongInfo: () -> Unit,
    onDrivingMode: () -> Unit,
    onAbLoop: () -> Unit,
    onMoments: (() -> Unit)?,
    onJamStart: () -> Unit,
    onJamJoin: () -> Unit,
    onJamOpen: () -> Unit,
    onJamLeave: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        val label = stringResource(R.string.cd_more_options)
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
            tooltip = { PlainTooltip { Text(label) } },
            state = rememberTooltipState(),
        ) {
            IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, label) }
        }
        // The popup opens outside the cover theme's translucent glass containers: use the real app theme.
        AppThemedPopup {
            AppDropdownMenu(open, onDismissRequest = { open = false }) {
                if (hasSong) {
                    AppMenuItem(Icons.Outlined.Info, stringResource(R.string.song_info), { open = false; onSongInfo() })
                    AppMenuItem(Icons.Rounded.DirectionsCar, stringResource(R.string.driving_mode_open), { open = false; onDrivingMode() })
                    if (ui.showSeek) AppMenuItem(Icons.Rounded.Repeat, stringResource(R.string.ab_loop_open), { open = false; onAbLoop() })
                    if (ui.showSeek && onMoments != null) AppMenuItem(Icons.Rounded.Flag, stringResource(R.string.moments_title), { open = false; onMoments() })
                    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
                JamMenuItems(ui, onItemClick = { open = false }, onStart = onJamStart, onJoin = onJamJoin, onOpen = onJamOpen, onLeave = onJamLeave)
            }
        }
    }
}
