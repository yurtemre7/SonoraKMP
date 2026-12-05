package de.yurtemre.sonora.ui.screens.settings.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.ArtistSplitRules
import de.yurtemre.sonora.shared.library.GenreSplitRules
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsHeader
import de.yurtemre.sonora.ui.sheets.TextInputDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Artist delimiters, never-split names and genre splitting. All of it applies while grouping, so a change
 * regroups the library at once and never rescans.
 */
fun LazyListScope.artistSplittingSection(
    settings: AppSettings,
    repo: SettingsRepository,
    scope: CoroutineScope,
    onAddDelimiter: () -> Unit,
    onAddException: () -> Unit,
) {
    settingsHeader("artist_split") { stringResource(R.string.settings_library_artists_header) }
    item(key = "artist_delims") {
        SettingsRow(
            title = stringResource(R.string.settings_library_artist_delims),
            subtitle = stringResource(R.string.settings_library_artist_delims_sub),
            icon = Icons.Rounded.Group,
        )
    }
    item(key = "artist_delim_chips") {
        FlowRow(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (d in settings.artistDelimiters.sorted()) {
                val shown = d.trim()
                InputChip(
                    selected = false,
                    onClick = { scope.launch { repo.setArtistDelimiters(settings.artistDelimiters - d) } },
                    label = { Text(shown) },
                    trailingIcon = {
                        Icon(Icons.Rounded.Close, stringResource(R.string.settings_library_delim_remove, shown))
                    },
                )
            }
            AssistChip(
                onClick = onAddDelimiter,
                label = { Text(stringResource(R.string.settings_library_delim_add)) },
                leadingIcon = { Icon(Icons.Rounded.Add, null) },
            )
        }
    }
    item(key = "artist_exceptions") {
        SettingsRow(
            title = stringResource(R.string.settings_library_artist_exceptions),
            subtitle = stringResource(R.string.settings_library_artist_exceptions_sub),
            icon = Icons.Rounded.Lock,
        )
    }
    items(settings.artistExceptions.sorted(), key = { "exception_$it" }) { name ->
        SettingsRow(
            title = name,
            trailing = {
                IconButton(onClick = { scope.launch { repo.setArtistExceptions(settings.artistExceptions - name) } }) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.settings_library_exception_remove, name))
                }
            },
        )
    }
    item(key = "exception_add") {
        SettingsRow(
            stringResource(R.string.settings_library_exception_add), icon = Icons.Rounded.Add,
            onClick = onAddException,
        )
    }
    item(key = "artist_reset") {
        SettingsRow(
            stringResource(R.string.settings_library_artist_reset), icon = Icons.Rounded.Restore,
            enabled = settings.artistDelimiters != ArtistSplitRules.DEFAULT_DELIMITERS ||
                settings.artistExceptions != ArtistSplitRules.DEFAULT_EXCEPTIONS,
            onClick = { scope.launch { repo.resetArtistSplitting() } },
        )
    }
    item(key = "genre_split") {
        SwitchRow(
            title = stringResource(R.string.settings_library_genre_split),
            checked = settings.genreSplitEnabled,
            onCheckedChange = { v -> scope.launch { repo.setGenreSplitEnabled(v) } },
            icon = Icons.Rounded.Sell,
            subtitle = stringResource(R.string.settings_library_genre_split_sub),
        )
    }
    if (settings.genreSplitEnabled) {
        items(GenreSplitRules.CHOICES, key = { "genre_delim_$it" }) { d ->
            SwitchRow(
                title = stringResource(R.string.settings_library_genre_delimiter, d),
                checked = d in settings.genreDelimiters,
                onCheckedChange = { on ->
                    scope.launch { repo.setGenreDelimiters(if (on) settings.genreDelimiters + d else settings.genreDelimiters - d) }
                },
            )
        }
    }
}

/** The two text dialogs behind the add buttons of [artistSplittingSection]. */
@Composable
fun ArtistSplittingDialogs(
    showDelimiter: Boolean,
    showException: Boolean,
    settings: AppSettings,
    repo: SettingsRepository,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
) {
    if (showDelimiter) {
        TextInputDialog(
            title = stringResource(R.string.settings_library_delim_add),
            label = stringResource(R.string.settings_library_delim_label),
            confirmLabel = stringResource(R.string.settings_library_dialog_add),
            supportingText = stringResource(R.string.settings_library_delim_hint),
            onSubmit = { text ->
                ArtistSplitRules.normalizeDelimiter(text)?.let { scope.launch { repo.setArtistDelimiters(settings.artistDelimiters + it) } }
            },
            onDismiss = onDismiss,
        )
    }
    if (showException) {
        TextInputDialog(
            title = stringResource(R.string.settings_library_exception_add),
            label = stringResource(R.string.settings_library_exception_label),
            confirmLabel = stringResource(R.string.settings_library_dialog_add),
            onSubmit = { text -> scope.launch { repo.setArtistExceptions(settings.artistExceptions + text) } },
            onDismiss = onDismiss,
        )
    }
}
