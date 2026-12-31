package de.yurtemre.sonora.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.ui.theme.SonoraTheme

/** One button of a [SonoraDialog] or of an [ActionButtons] row. Its look comes from its role, never from the caller. */
class DialogAction(
    val label: String,
    val enabled: Boolean = true,
    /** Deletes, overwrites or ends something: drawn in the error colour. */
    val destructive: Boolean = false,
    val modifier: Modifier = Modifier,
    val onClick: () -> Unit,
)

/**
 * The dialog of the app (docs/DESIGN.md §6 "Dialogs"); use it instead of Material's `AlertDialog`.
 *
 * [confirm] is what the dialog is for, [dismiss] leaves without doing it and [other] is a real second choice.
 * A dialog that only shows something or closes with a pick has [dismiss] alone.
 */
@Composable
fun SonoraDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    dismiss: DialogAction?,
    confirm: DialogAction? = null,
    other: DialogAction? = null,
    icon: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        icon = icon,
        title = title,
        text = text,
        confirmButton = { ActionButtons(confirm = confirm, dismiss = dismiss, other = other) },
    )
}

/**
 * The buttons that end a dialog or an editor sheet: [confirm] filled at the end, [dismiss] as plain text before it,
 * [other] outlined at the start. When they do not fit on one line all of them become full width, one below the other:
 * [confirm], [other], [dismiss].
 */
@Composable
fun ActionButtons(
    confirm: DialogAction?,
    dismiss: DialogAction?,
    modifier: Modifier = Modifier,
    other: DialogAction? = null,
) {
    val cs = MaterialTheme.colorScheme
    Layout(
        modifier = modifier,
        contents = listOf(
            {
                if (confirm != null) Button(
                    onClick = confirm.onClick,
                    modifier = confirm.modifier,
                    enabled = confirm.enabled,
                    colors = if (confirm.destructive) ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError)
                    else ButtonDefaults.buttonColors(),
                ) { Text(confirm.label, textAlign = TextAlign.Center) }
            },
            {
                if (other != null) OutlinedButton(
                    onClick = other.onClick,
                    modifier = other.modifier,
                    enabled = other.enabled,
                    colors = if (other.destructive) ButtonDefaults.outlinedButtonColors(contentColor = cs.error)
                    else ButtonDefaults.outlinedButtonColors(contentColor = cs.primary),
                    border = BorderStroke(1.dp, if (other.enabled) cs.outline else cs.outlineVariant),
                ) { Text(other.label, textAlign = TextAlign.Center) }
            },
            {
                if (dismiss != null) TextButton(
                    onClick = dismiss.onClick,
                    modifier = dismiss.modifier,
                    enabled = dismiss.enabled,
                    colors = if (dismiss.destructive) ButtonDefaults.textButtonColors(contentColor = cs.error)
                    else ButtonDefaults.textButtonColors(),
                ) { Text(dismiss.label, textAlign = TextAlign.Center) }
            },
        ),
    ) { (confirms, others, dismisses), constraints ->
        val gap = 8.dp.roundToPx()
        val all = confirms + others + dismisses
        val wanted = all.sumOf { it.maxIntrinsicWidth(constraints.maxHeight) } + gap * (all.size - 1).coerceAtLeast(0)
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        if (wanted <= constraints.maxWidth) {
            val main = confirms.map { it.measure(loose) }
            val third = others.map { it.measure(loose) }
            val cancel = dismisses.map { it.measure(loose) }
            // With a third action the row spans the dialog, so that it stands apart from the pair at the end.
            val width = if (third.isNotEmpty() && constraints.hasBoundedWidth) constraints.maxWidth else maxOf(wanted, constraints.minWidth)
            val height = (main + third + cancel).maxOfOrNull { it.height } ?: 0
            layout(width, height) {
                third.forEach { it.placeRelative(0, (height - it.height) / 2) }
                var end = width
                (main + cancel).forEach {
                    it.placeRelative(end - it.width, (height - it.height) / 2)
                    end -= it.width + gap
                }
            }
        } else {
            val full = loose.copy(minWidth = constraints.maxWidth)
            val column = all.map { it.measure(full) }
            // The buttons bring their own room: 40 dp drawn inside a 48 dp touch target.
            layout(constraints.maxWidth, column.sumOf { it.height }) {
                var y = 0
                column.forEach {
                    it.placeRelative(0, y)
                    y += it.height
                }
            }
        }
    }
}

@Preview
@Composable
private fun SonoraDialogPreview() = SonoraTheme {
    SonoraDialog(
        onDismissRequest = {},
        title = { Text("Edit note") },
        text = { Text("The solo starts here.") },
        confirm = DialogAction("Save") {},
        dismiss = DialogAction("Cancel") {},
        other = DialogAction("Delete", destructive = true) {},
    )
}
