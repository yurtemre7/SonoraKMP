package de.yurtemre.sonora.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * The app's overflow menu: an opaque surfaceContainerHigh card with the large rounded shape, a soft shadow and a
 * 200 dp minimum width. Anchor it inside the same Box as the button that opens it; M3's default enter/exit
 * animation and anchoring apply.
 */
@Composable
fun AppDropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = Modifier.defaultMinSize(minWidth = 200.dp),
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        content = content,
    )
}

/** A menu row with a leading icon, bodyLarge label in onSurface (or error when [destructive]). */
@Composable
fun AppMenuItem(icon: ImageVector, label: String, onClick: () -> Unit, destructive: Boolean = false) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.bodyLarge, color = tint) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = if (destructive) tint else MaterialTheme.colorScheme.onSurfaceVariant) },
        onClick = onClick,
        colors = MenuDefaults.itemColors(textColor = tint),
    )
}

/** Small labelMedium group title inside a menu. */
@Composable
fun AppMenuSectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp).semantics { heading() },
    )
}
