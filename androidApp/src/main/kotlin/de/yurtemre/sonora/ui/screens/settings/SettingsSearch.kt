package de.yurtemre.sonora.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.SonoraInsets
import de.yurtemre.sonora.ui.screens.home.SearchField
import de.yurtemre.sonora.ui.theme.PillShape

/** Looks like a search field, opens [SettingsSearch]. */
@Composable
internal fun SettingsSearchButton(onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp).semantics { role = Role.Button },
        shape = PillShape,
        color = cs.surfaceContainerHigh,
    ) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant)
            Text(
                stringResource(R.string.settings_search_hint), Modifier.padding(start = 12.dp),
                style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant,
            )
        }
    }
}

/** Search over [SettingsIndex] (SET-13): each result names its page, a tap goes there. */
@Composable
internal fun SettingsSearch(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit, onNavigate: (NavKey) -> Unit) {
    BackHandler(onBack = onClose)
    val resources = LocalResources.current
    val results = remember(query, resources) { searchSettings(query) { resources.getString(it) } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(SonoraInsets.top).imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.fillMaxSize().widthIn(max = SettingsMaxWidth)) {
                SearchField(query, onQueryChange, onClose, hint = stringResource(R.string.settings_search_hint))
                if (query.isNotBlank() && results.isEmpty()) {
                    EmptyState(
                        Icons.Rounded.SearchOff, stringResource(R.string.songs_no_results_title),
                        subtitle = stringResource(R.string.songs_no_results_subtitle, query.trim()),
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                        settingsGroup("results") {
                            results.forEach { entry ->
                                row("${entry.title}@${entry.page}") {
                                    SettingsRow(
                                        stringResource(entry.title), subtitle = (entry.page ?: entry.description)?.let { stringResource(it) },
                                        chevron = true, onClick = { onNavigate(entry.opens) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
