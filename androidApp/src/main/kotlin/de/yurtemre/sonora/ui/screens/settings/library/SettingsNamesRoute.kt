package de.yurtemre.sonora.ui.screens.settings.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBox
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.GroupRemove
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.ArtistSplitRules
import de.yurtemre.sonora.shared.library.GenreSplitRules
import de.yurtemre.sonora.shared.library.TitleFormatter
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.displayTitle
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import de.yurtemre.sonora.ui.sheets.TextInputDialog
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Titles, artists and genres: how names from the tags are split and shown (SET-03). All of it applies while grouping or
 * drawing, so a change shows at once and never rescans.
 */
@Composable
fun SettingsNamesRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }
    var showDelimiterDialog by remember { mutableStateOf(false) }
    var showExceptionDialog by remember { mutableStateOf(false) }
    val sampleTitle = stringResource(R.string.settings_formatting_sample_title)
    val sampleArtist = stringResource(R.string.settings_formatting_sample_artist)

    if (showDelimiterDialog) {
        TextInputDialog(
            title = stringResource(R.string.settings_library_delim_add),
            label = stringResource(R.string.settings_library_delim_label),
            confirmLabel = stringResource(R.string.settings_library_dialog_add),
            supportingText = stringResource(R.string.settings_library_delim_hint),
            onSubmit = { text -> ArtistSplitRules.normalizeDelimiter(text)?.let { save { setArtistDelimiters(s.artistDelimiters + it) } } },
            onDismiss = { showDelimiterDialog = false },
        )
    }
    if (showExceptionDialog) {
        TextInputDialog(
            title = stringResource(R.string.settings_library_exception_add),
            label = stringResource(R.string.settings_library_exception_label),
            confirmLabel = stringResource(R.string.settings_library_dialog_add),
            onSubmit = { text -> save { setArtistExceptions(s.artistExceptions + text) } },
            onDismiss = { showExceptionDialog = false },
        )
    }

    SettingsScaffold(stringResource(R.string.settings_library_artists_header), onBack) {
        settingsGroup("titles", { stringResource(R.string.settings_formatting_title) }) {
            row("title_preview") {
                val shown = TitleFormatter.displayTitle(sampleTitle, sampleArtist, s.filterTitleFeatures, s.filterTitleArtist, s.filterTitleVideoTags)
                TitlePreview(sampleTitle, shown)
            }
            row("filter_features") {
                SwitchRow(
                    stringResource(R.string.settings_filter_features), s.filterTitleFeatures, { save { setFilterTitleFeatures(it) } },
                    icon = Icons.Rounded.GroupRemove, subtitle = stringResource(R.string.settings_filter_features_subtitle),
                )
            }
            row("filter_artist") {
                SwitchRow(
                    stringResource(R.string.settings_filter_artist), s.filterTitleArtist, { save { setFilterTitleArtist(it) } },
                    icon = Icons.Rounded.PersonOff, subtitle = stringResource(R.string.settings_filter_artist_subtitle),
                )
            }
            row("filter_video_tags") {
                SwitchRow(
                    stringResource(R.string.settings_filter_video_tags), s.filterTitleVideoTags, { save { setFilterTitleVideoTags(it) } },
                    icon = Icons.Rounded.VideocamOff, subtitle = stringResource(R.string.settings_filter_video_tags_subtitle),
                )
            }
        }
        settingsGroup("artists", { stringResource(R.string.settings_tab_artists) }) {
            row("artist_delims") {
                EditableChips(
                    title = stringResource(R.string.settings_library_artist_delims),
                    subtitle = stringResource(R.string.settings_library_artist_delims_sub),
                    icon = Icons.Rounded.Group,
                    values = s.artistDelimiters.sorted(),
                    label = { it.trim() },
                    removeLabel = R.string.settings_library_delim_remove,
                    addLabel = R.string.settings_library_delim_add,
                    onRemove = { save { setArtistDelimiters(s.artistDelimiters - it) } },
                    onAdd = { showDelimiterDialog = true },
                )
            }
            row("artist_exceptions") {
                EditableChips(
                    title = stringResource(R.string.settings_library_artist_exceptions),
                    subtitle = stringResource(R.string.settings_library_artist_exceptions_sub),
                    icon = Icons.Rounded.Lock,
                    values = s.artistExceptions.sorted(),
                    label = { it },
                    removeLabel = R.string.settings_library_exception_remove,
                    addLabel = R.string.settings_library_exception_add,
                    onRemove = { save { setArtistExceptions(s.artistExceptions - it) } },
                    onAdd = { showExceptionDialog = true },
                )
            }
            row("artist_reset") {
                SettingsRow(
                    stringResource(R.string.settings_library_artist_reset), icon = Icons.Rounded.Restore,
                    enabled = s.artistDelimiters != ArtistSplitRules.DEFAULT_DELIMITERS ||
                        s.artistExceptions != ArtistSplitRules.DEFAULT_EXCEPTIONS,
                    onClick = { save { resetArtistSplitting() } },
                )
            }
            row("local_images") {
                SwitchRow(
                    stringResource(R.string.settings_local_artist_images), s.preferLocalArtistImages, { save { setPreferLocalArtistImages(it) } },
                    icon = Icons.Outlined.AccountBox, subtitle = stringResource(R.string.settings_local_artist_images_subtitle),
                )
            }
        }
        settingsGroup("genres", { stringResource(R.string.settings_section_genres) }) {
            row("genre_split") {
                SwitchRow(
                    stringResource(R.string.settings_library_genre_split), s.genreSplitEnabled, { save { setGenreSplitEnabled(it) } },
                    icon = Icons.Rounded.Sell, subtitle = stringResource(R.string.settings_library_genre_split_sub),
                )
            }
            if (s.genreSplitEnabled) row("genre_delims") {
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GenreSplitRules.CHOICES.forEach { d ->
                        val on = d in s.genreDelimiters
                        FilterChip(
                            selected = on,
                            onClick = { save { setGenreDelimiters(if (on) s.genreDelimiters - d else s.genreDelimiters + d) } },
                            label = { Text(stringResource(R.string.settings_library_genre_delimiter, d)) },
                            leadingIcon = if (on) { { Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) } } else null,
                            shape = CircleShape,
                        )
                    }
                }
            }
        }
    }
}

/** A list the user edits: one removable chip per value and an Add chip at the end. */
@Composable
private fun EditableChips(
    title: String,
    subtitle: String,
    icon: ImageVector,
    values: List<String>,
    label: (String) -> String,
    removeLabel: Int,
    addLabel: Int,
    onRemove: (String) -> Unit,
    onAdd: () -> Unit,
) {
    Column(Modifier.padding(bottom = 12.dp)) {
        SettingsRow(title, subtitle = subtitle, icon = icon)
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            values.forEach { value ->
                val shown = label(value)
                InputChip(
                    selected = false,
                    onClick = { onRemove(value) },
                    label = { Text(shown) },
                    trailingIcon = { Icon(Icons.Rounded.Close, stringResource(removeLabel, shown), Modifier.size(18.dp)) },
                    shape = CircleShape,
                    border = null,
                    colors = InputChipDefaults.inputChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, labelColor = MaterialTheme.colorScheme.onSurface,
                    ),
                )
            }
            AssistChip(
                onClick = onAdd,
                label = { Text(stringResource(addLabel)) },
                leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)) },
                shape = CircleShape,
            )
        }
    }
}

@Composable
private fun TitlePreview(original: String, shown: String) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.settings_formatting_original), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
        Text(
            original,
            style = MaterialTheme.typography.bodyLarge,
            color = cs.onSurfaceVariant,
            textDecoration = if (original != shown) TextDecoration.LineThrough else null,
        )
        Text(
            stringResource(R.string.settings_formatting_displayed),
            style = MaterialTheme.typography.labelLarge,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        AnimatedContent(shown, label = "displayed") { text ->
            Text(
                text,
                style = MaterialTheme.typography.titleMedium,
                color = cs.primary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
