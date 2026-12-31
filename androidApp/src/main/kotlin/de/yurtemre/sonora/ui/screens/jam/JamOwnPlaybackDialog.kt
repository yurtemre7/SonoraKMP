package de.yurtemre.sonora.ui.screens.jam

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.jam.JamController
import de.yurtemre.sonora.jam.JamPlaybackGuard
import de.yurtemre.sonora.jam.JamUiState
import de.yurtemre.sonora.ui.components.DialogAction
import de.yurtemre.sonora.ui.components.SonoraDialog
import org.koin.compose.koinInject

/**
 * "Leave the Jam to play your own music?" for a guest's held own playback ([JamPlaybackGuard.pending]): Leave and
 * play, or Stay; for play next / add to queue while the host allows adds, "Add to the Jam queue" comes first.
 * Placed once in the app shell; [onSentToJam] confirms an add that went to the host.
 */
@Composable
fun JamOwnPlaybackDialog(onSentToJam: (sent: Int) -> Unit = {}) {
    val guard: JamPlaybackGuard = koinInject()
    val controller: JamController = koinInject()
    val pending by guard.pending.collectAsStateWithLifecycle()
    val state by controller.state.collectAsStateWithLifecycle()
    val p = pending ?: return
    val joined = state as? JamUiState.Joined
    val addable = guard.canAddToJam(p)
    val leave = DialogAction(stringResource(R.string.jam_own_leave), onClick = guard::leaveAndPlay)
    SonoraDialog(
        onDismissRequest = guard::stay,
        title = { Text(stringResource(R.string.jam_own_title)) },
        text = {
            Text(
                if (addable) stringResource(R.string.jam_own_body_add)
                else stringResource(R.string.jam_own_body, joined?.hostName.orEmpty()),
            )
        },
        confirm = if (addable) DialogAction(stringResource(R.string.jam_own_add)) { onSentToJam(guard.addToJam()) } else leave,
        other = leave.takeIf { addable },
        dismiss = DialogAction(stringResource(R.string.jam_own_stay), onClick = guard::stay),
    )
}
