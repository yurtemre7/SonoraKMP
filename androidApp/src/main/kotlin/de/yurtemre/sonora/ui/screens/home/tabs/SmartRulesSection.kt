package de.yurtemre.sonora.ui.screens.home.tabs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.SmartPlaylist
import de.yurtemre.sonora.ui.screens.smartlist.SmartRuleItem

/**
 * The user's rule-based playlists under the built-in smart list chips: a header with a "new" button and one row per
 * list with its live song count. [items] null (still loading) draws nothing.
 */
@Composable
fun SmartRulesSection(
    items: List<SmartRuleItem>?,
    onOpen: (SmartPlaylist) -> Unit,
    onNew: () -> Unit,
    onEdit: (SmartPlaylist) -> Unit,
    onDelete: (SmartPlaylist) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items == null) return
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.rules_section_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            IconButton(onClick = onNew) { Icon(Icons.Rounded.Add, stringResource(R.string.rules_new)) }
        }
        items.forEach { item -> SmartRuleRow(item, onOpen, onEdit, onDelete) }
    }
}

@Composable
private fun SmartRuleRow(
    item: SmartRuleItem,
    onOpen: (SmartPlaylist) -> Unit,
    onEdit: (SmartPlaylist) -> Unit,
    onDelete: (SmartPlaylist) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        ListItem(
            modifier = Modifier.clickable(role = Role.Button) { onOpen(item.list) },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            leadingContent = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            headlineContent = { Text(item.list.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(pluralStringResource(R.plurals.song_count, item.count, item.count), maxLines = 1) },
            trailingContent = {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.cd_more_options)) }
            },
        )
        Box(Modifier.align(Alignment.TopEnd)) {
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.rules_edit)) },
                    onClick = { menu = false; onEdit(item.list) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.library_delete), color = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; onDelete(item.list) },
                )
            }
        }
    }
}
