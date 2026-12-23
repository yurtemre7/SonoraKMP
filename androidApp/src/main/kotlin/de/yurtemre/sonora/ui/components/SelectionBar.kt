package de.yurtemre.sonora.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.theme.SleeveColors

/** One action of a [SelectionBar]: an icon button, or a labelled row in the ⋮ menu when the bar is too narrow. */
class SelectionAction(val icon: ImageVector, val label: String, val destructive: Boolean = false, val onClick: () -> Unit)

private val ButtonSlot = 48.dp

/**
 * The bar shown while songs are selected: close, the count, then [actions] in order of importance. The actions that
 * don't fit (narrow phone, large text) move into a ⋮ menu, so none of them is ever squeezed out.
 */
@Composable
fun SelectionBar(count: Int, onClose: () -> Unit, actions: List<SelectionAction>, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        BoxWithConstraints(Modifier.padding(horizontal = 4.dp)) {
            // Close, one action and ⋮ always keep their place; a very long count wraps instead.
            val maxCountWidth = (maxWidth - ButtonSlot * 3).coerceAtLeast(ButtonSlot)
            Row(Modifier.heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.selection_close)) }
                Text(
                    pluralStringResource(R.plurals.selection_count, count, count),
                    color = SleeveColors.Ink,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .widthIn(max = maxCountWidth)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .background(SleeveColors.Label, MaterialTheme.shapes.small)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
                BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    val slots = (maxWidth / ButtonSlot).toInt()
                    val inline = if (actions.size <= slots) actions.size else (slots - 1).coerceAtLeast(0)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        actions.take(inline).forEach { ActionButton(it) }
                        if (inline < actions.size) OverflowMenu(actions.drop(inline))
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionButton(action: SelectionAction) {
    IconButton(onClick = action.onClick) {
        Icon(action.icon, action.label, tint = if (action.destructive) MaterialTheme.colorScheme.error else LocalContentColor.current)
    }
}

@Composable
private fun OverflowMenu(actions: List<SelectionAction>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.cd_more_options)) }
        AppDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { a ->
                AppMenuItem(a.icon, a.label, onClick = { open = false; a.onClick() }, destructive = a.destructive)
            }
        }
    }
}
