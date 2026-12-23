package de.yurtemre.sonora.ui.sheets

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.components.ConfirmDialog

/**
 * A full-height bottom sheet with a form in it. While [dirty], every way out (swipe, tap outside, back, and whatever
 * [content] runs through its `leave`) asks "Discard changes?" first; otherwise it closes at once. While [busy] it
 * can't be closed. A caller that is done (saved) just calls its own onDismiss, without `leave`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorBottomSheet(
    dirty: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.(leave: (then: () -> Unit) -> Unit) -> Unit,
) {
    // The way out that waits for the user's answer.
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val isDirty by rememberUpdatedState(dirty)
    val isBusy by rememberUpdatedState(busy)
    val dismiss by rememberUpdatedState(onDismiss)
    val leave: (() -> Unit) -> Unit = remember {
        { then ->
            when {
                isBusy -> Unit
                isDirty -> pending = then
                else -> then()
            }
        }
    }
    // One stable instance: the sheet state is keyed on it. Refusing Hidden springs the sheet back up.
    val confirmValueChange: (SheetValue) -> Boolean = remember {
        { target ->
            val stay = target == SheetValue.Hidden && (isBusy || isDirty)
            if (stay) leave { dismiss() }
            !stay
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = confirmValueChange)
    ModalBottomSheet(onDismissRequest = { leave { dismiss() } }, sheetState = sheetState) {
        // Ahead of the sheet's own predictive back, which would leave a refused sheet shrunk.
        BackHandler(enabled = dirty || busy) { leave { dismiss() } }
        content(leave)
    }
    pending?.let { then ->
        ConfirmDialog(
            title = stringResource(R.string.tag_edit_discard_title),
            message = stringResource(R.string.tag_edit_discard_message),
            onConfirm = then,
            onDismiss = { pending = null },
            confirmLabel = stringResource(R.string.tag_edit_discard_confirm),
            destructive = true,
            dismissLabel = stringResource(R.string.tag_edit_discard_keep),
        )
    }
}
