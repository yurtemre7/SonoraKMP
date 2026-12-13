package de.yurtemre.sonora.ui.screens.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.diagnostics.DiagnosticsLog
import de.yurtemre.sonora.shared.diagnostics.LogEntry
import de.yurtemre.sonora.shared.diagnostics.LogLevel
import de.yurtemre.sonora.shared.diagnostics.SessionLogFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SessionTab { Current, Previous }
private enum class LevelFilter { All, Crashes, Errors, Warnings }

/**
 * Settings › Diagnostics & logs: inspect local errors, warnings, and uncaught crashes from the current and
 * previous app sessions, with one-tap copy and `.txt` export.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val res = LocalResources.current
    val currentEntries by DiagnosticsLog.currentEntries.collectAsStateWithLifecycle()
    val previousEntries by DiagnosticsLog.previousEntries.collectAsStateWithLifecycle()
    val defaultTab = remember {
        if (SessionLogFormat.summarize(previousEntries).hasCrash) SessionTab.Previous else SessionTab.Current
    }
    var selectedTab by rememberSaveable { mutableStateOf(defaultTab) }
    var filter by rememberSaveable { mutableStateOf(LevelFilter.All) }

    val activeEntries = if (selectedTab == SessionTab.Current) currentEntries else previousEntries
    val summary = remember(activeEntries) { SessionLogFormat.summarize(activeEntries) }
    val visibleEntries = remember(activeEntries, filter) {
        val filtered = when (filter) {
            LevelFilter.All -> activeEntries
            LevelFilter.Crashes -> activeEntries.filter { it.level == LogLevel.Crash }
            LevelFilter.Errors -> activeEntries.filter { it.level == LogLevel.Error || it.level == LogLevel.Crash }
            LevelFilter.Warnings -> activeEntries.filter { it.level != LogLevel.Info }
        }
        filtered.asReversed()
    }
    val sessionLabel = stringResource(
        if (selectedTab == SessionTab.Current) R.string.diagnostics_tab_current else R.string.diagnostics_tab_previous,
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.diagnostics_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.nav_back))
                    }
                },
                actions = {
                    IconButton(
                        enabled = activeEntries.isNotEmpty(),
                        onClick = {
                            val report = DiagnosticsLog.buildTextReport(sessionLabel, activeEntries)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText(res.getString(R.string.diagnostics_title), report))
                            Toast.makeText(context, res.getString(R.string.diagnostics_copied), Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Icon(Icons.Rounded.ContentCopy, stringResource(R.string.diagnostics_copy))
                    }
                    IconButton(
                        enabled = activeEntries.isNotEmpty(),
                        onClick = {
                            val ok = DiagnosticsLog.shareReport(
                                context,
                                sessionLabel,
                                activeEntries,
                                res.getString(R.string.diagnostics_share_title),
                            )
                            if (!ok) Toast.makeText(context, res.getString(R.string.diagnostics_share_failed), Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Icon(Icons.Rounded.Share, stringResource(R.string.diagnostics_share))
                    }
                    IconButton(
                        enabled = activeEntries.isNotEmpty(),
                        onClick = {
                            if (selectedTab == SessionTab.Current) DiagnosticsLog.clearCurrent()
                            else DiagnosticsLog.clearPrevious()
                        },
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.diagnostics_clear))
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            SingleChoiceSegmentedButtonRow(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                val prevHasCrash = SessionLogFormat.summarize(previousEntries).hasCrash
                SegmentedButton(
                    selected = selectedTab == SessionTab.Current,
                    onClick = { selectedTab = SessionTab.Current },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) {
                    Text(stringResource(R.string.diagnostics_tab_current))
                }
                SegmentedButton(
                    selected = selectedTab == SessionTab.Previous,
                    onClick = { selectedTab = SessionTab.Previous },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) {
                    Text(
                        if (prevHasCrash) stringResource(R.string.diagnostics_tab_previous_crash)
                        else stringResource(R.string.diagnostics_tab_previous),
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = filter == LevelFilter.All,
                    onClick = { filter = LevelFilter.All },
                    label = { Text(stringResource(R.string.diagnostics_filter_all, summary.total)) },
                )
                FilterChip(
                    selected = filter == LevelFilter.Crashes,
                    onClick = { filter = LevelFilter.Crashes },
                    label = { Text(stringResource(R.string.diagnostics_filter_crashes, summary.crashes)) },
                )
                FilterChip(
                    selected = filter == LevelFilter.Errors,
                    onClick = { filter = LevelFilter.Errors },
                    label = { Text(stringResource(R.string.diagnostics_filter_errors, summary.errors + summary.crashes)) },
                )
                FilterChip(
                    selected = filter == LevelFilter.Warnings,
                    onClick = { filter = LevelFilter.Warnings },
                    label = { Text(stringResource(R.string.diagnostics_filter_warnings, summary.warnings + summary.errors + summary.crashes)) },
                )
            }

            if (visibleEntries.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(R.string.diagnostics_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.diagnostics_empty_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            } else {
                val timeFmt = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    itemsIndexed(visibleEntries, key = { idx, e -> "${e.timestampMs}-${e.level.code}-$idx" }) { _, entry ->
                        LogEntryRow(entry, timeFmt.format(Date(entry.timestampMs)))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun LogEntryRow(entry: LogEntry, timeText: String) {
    var expanded by remember(entry.timestampMs, entry.message) { mutableStateOf(entry.level == LogLevel.Crash) }
    val cs = MaterialTheme.colorScheme
    val (badgeBg, badgeFg) = when (entry.level) {
        LogLevel.Crash -> cs.error to cs.onError
        LogLevel.Error -> cs.errorContainer to cs.onErrorContainer
        LogLevel.Warn -> cs.tertiaryContainer to cs.onTertiaryContainer
        LogLevel.Info -> cs.surfaceContainerHigh to cs.onSurfaceVariant
    }
    Column(
        Modifier.fillMaxWidth()
            .clickable(enabled = !entry.stackTrace.isNullOrBlank()) { expanded = !expanded }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(color = badgeBg, shape = MaterialTheme.shapes.extraSmall) {
                Text(
                    entry.level.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = badgeFg,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                entry.tag,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface,
            )
            Spacer(Modifier.weight(1f))
            Text(
                timeText,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = cs.onSurfaceVariant,
            )
        }
        Text(
            entry.message,
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurface,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (!entry.stackTrace.isNullOrBlank()) {
            if (expanded) {
                Surface(
                    color = cs.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Text(
                        entry.stackTrace.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            } else {
                Text(
                    stringResource(R.string.diagnostics_tap_trace),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary,
                )
            }
        }
    }
}
