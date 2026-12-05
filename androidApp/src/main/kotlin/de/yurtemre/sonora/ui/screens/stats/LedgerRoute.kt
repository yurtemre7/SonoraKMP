package de.yurtemre.sonora.ui.screens.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.LedgerFinding
import de.yurtemre.sonora.shared.library.LedgerKind
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.EmptyState
import de.yurtemre.sonora.ui.components.SectionHeader
import de.yurtemre.sonora.ui.navigation.albumKeyOf
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private val LedgerKind.title: Int get() = when (this) {
    LedgerKind.Duplicates -> R.string.ledger_dup_title
    LedgerKind.SplitAlbums -> R.string.ledger_split_title
    LedgerKind.TrackGaps -> R.string.ledger_gap_title
    LedgerKind.MissingArtwork -> R.string.ledger_art_title
    LedgerKind.LowBitrate -> R.string.ledger_bitrate_title
    LedgerKind.NoReplayGain -> R.string.ledger_rg_title
}

private val LedgerKind.hint: Int get() = when (this) {
    LedgerKind.Duplicates -> R.string.ledger_dup_hint
    LedgerKind.SplitAlbums -> R.string.ledger_split_hint
    LedgerKind.TrackGaps -> R.string.ledger_gap_hint
    LedgerKind.MissingArtwork -> R.string.ledger_art_hint
    LedgerKind.LowBitrate -> R.string.ledger_bitrate_hint
    LedgerKind.NoReplayGain -> R.string.ledger_rg_hint
}

/**
 * Collector's ledger: a read-only library health report. Each finding offers Show (opens the song's album) and
 * Ignore (remembered per device in settings). The scan runs only while this screen is open.
 */
@Composable
fun LedgerRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val library: LibraryRepository = koinInject()
    val settings: SettingsRepository = koinInject()
    val vm = viewModel { LedgerViewModel(library, settings) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Expanded sections as a comma separated list of kind keys, so it survives rotation.
    var expandedRaw by rememberSaveable { mutableStateOf("") }
    val expanded = expandedRaw.split(',').filter { it.isNotEmpty() }.toSet()
    val ignoredMsg = stringResource(R.string.ledger_ignored_done)

    SettingsScaffold(stringResource(R.string.ledger_title), onBack, snackbar) {
        val report = ui.report
        when {
            report == null -> Unit
            report.songCount == 0 -> item(key = "empty") {
                EmptyState(
                    icon = Icons.Rounded.FactCheck,
                    title = stringResource(R.string.ledger_empty_title),
                    subtitle = stringResource(R.string.ledger_empty_subtitle),
                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                )
            }
            else -> {
                item(key = "lyrics") {
                    SettingsRow(
                        title = stringResource(R.string.ledger_lyrics_title),
                        subtitle = stringResource(R.string.ledger_lyrics_value, report.lyricsPercent, report.lyricsCount, report.songCount),
                        icon = Icons.Rounded.FactCheck,
                    )
                }
                if (report.computedGainCount > 0) item(key = "computed_gain") {
                    SettingsRow(
                        title = stringResource(R.string.ledger_computed_title),
                        subtitle = pluralStringResource(R.plurals.ledger_computed_value, report.computedGainCount, report.computedGainCount),
                        icon = Icons.Rounded.FactCheck,
                    )
                }
                if (report.total == 0) item(key = "clean") {
                    EmptyState(
                        icon = Icons.Rounded.FactCheck,
                        title = stringResource(R.string.ledger_clean_title),
                        subtitle = stringResource(R.string.ledger_clean_subtitle),
                        modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                    )
                }
                for (kind in LedgerKind.entries) {
                    val findings = report.of(kind)
                    if (findings.isEmpty()) continue
                    val open = kind.key in expanded
                    item(key = "section_${kind.key}", contentType = "section") {
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    val next = if (open) expanded - kind.key else expanded + kind.key
                                    expandedRaw = next.joinToString(",")
                                }
                                .padding(top = 8.dp),
                        ) {
                            Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                SectionHeader(stringResource(kind.title), Modifier.weight(1f), count = findings.size)
                                Icon(
                                    if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                stringResource(kind.hint),
                                Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (open) items(findings, key = { "f_${it.key}" }, contentType = { "finding" }) { f ->
                        FindingRow(
                            f,
                            onShow = { f.songs.firstOrNull()?.let { onNavigate(albumKeyOf(it)) } },
                            onIgnore = {
                                vm.ignore(f.key)
                                scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    snackbar.showSnackbar(ignoredMsg)
                                }
                            },
                        )
                    }
                }
                if (report.ignoredCount > 0) item(key = "restore") {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            pluralStringResource(R.plurals.ledger_ignored_count, report.ignoredCount, report.ignoredCount),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = vm::restoreIgnored) { Text(stringResource(R.string.ledger_restore)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FindingRow(f: LedgerFinding, onShow: () -> Unit, onIgnore: () -> Unit) {
    val subtitle = when (f.kind) {
        LedgerKind.Duplicates ->
            pluralStringResource(R.plurals.ledger_dup_sub, f.songs.size, f.artist, f.songs.size)
        LedgerKind.SplitAlbums -> stringResource(
            if (f.byFolder) R.string.ledger_split_sub_folders else R.string.ledger_split_sub_artists,
            f.details.joinToString(", "),
        )
        LedgerKind.TrackGaps -> stringResource(R.string.ledger_gap_sub, f.artist, f.details.joinToString(", "))
        LedgerKind.LowBitrate -> stringResource(R.string.ledger_bitrate_sub, f.artist, f.details.firstOrNull() ?: "")
        LedgerKind.MissingArtwork, LedgerKind.NoReplayGain -> f.artist
    }
    SettingsRow(
        title = f.subject,
        subtitle = subtitle,
        trailing = {
            IconButton(onClick = onShow) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.ledger_show_desc, f.subject))
            }
            IconButton(onClick = onIgnore) {
                Icon(Icons.Rounded.VisibilityOff, stringResource(R.string.ledger_ignore_desc, f.subject))
            }
        },
    )
}
