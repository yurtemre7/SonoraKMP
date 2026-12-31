package de.yurtemre.sonora.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.yurtemre.sonora.ui.theme.DialogSystemBarIcons

/** From this size on (tablets, unfolded foldables, desktop windows) a sheet is a dialog; a phone held sideways is too low. */
internal fun sheetsAreDialogs(widthDp: Int, heightDp: Int): Boolean = widthDp >= 600 && heightDp >= 480

/**
 * The sheet of the app (docs/DESIGN.md §6 "Sheets"); use it instead of Material's `ModalBottomSheet`. A bottom sheet on
 * phones and a centred dialog where there is room ([sheetsAreDialogs]).
 *
 * What it opened as stays until it closes: folding the device must not lose what was typed. [sheetState] only matters
 * for the bottom sheet, so a caller that refuses to close has to do that in [onDismissRequest] too.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SonoraSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val window = LocalConfiguration.current
    val asDialog = rememberSaveable { sheetsAreDialogs(window.screenWidthDp, window.screenHeightDp) }
    if (!asDialog) {
        ModalBottomSheet(onDismissRequest = onDismissRequest, sheetState = sheetState, content = content)
        return
    }
    val dismiss by rememberUpdatedState(onDismissRequest)
    // The window is as large as the screen, so that the dialog can move up for the keyboard.
    Dialog(onDismissRequest = { dismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogSystemBarIcons()
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { dismiss() } }.safeDrawingPadding().padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                // Taps between the controls stay in the dialog.
                Modifier.widthIn(max = 560.dp).fillMaxWidth().testTag("sheet_dialog").pointerInput(Unit) { detectTapGestures { } },
                shape = AlertDialogDefaults.shape,
                color = BottomSheetDefaults.ContainerColor,
            ) {
                Column(Modifier.padding(top = 24.dp, bottom = 8.dp), content = content)
            }
        }
    }
}
