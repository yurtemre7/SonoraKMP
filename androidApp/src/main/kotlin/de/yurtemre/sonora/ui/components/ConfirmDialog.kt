package de.yurtemre.sonora.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.theme.SonoraTheme

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = stringResource(R.string.confirm),
    destructive: Boolean = false,
    dismissLabel: String = stringResource(R.string.cancel),
) {
    SonoraDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirm = DialogAction(confirmLabel, destructive = destructive) { onConfirm(); onDismiss() },
        dismiss = DialogAction(dismissLabel, onClick = onDismiss),
    )
}

@Preview
@Composable
private fun ConfirmDialogPreview() = SonoraTheme {
    ConfirmDialog(
        stringResource(R.string.reset_application_confirm_title),
        stringResource(R.string.reset_application_confirm_message),
        {}, {}, destructive = true,
    )
}
