package de.yurtemre.sonora.ui.screens.stats

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.DIARY_DAY_LIMIT
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.shared.stats.ListeningDiary
import de.yurtemre.sonora.shared.stats.PlayEndReason
import de.yurtemre.sonora.ui.components.ConfirmDialog
import de.yurtemre.sonora.ui.format.DurationFormat
import de.yurtemre.sonora.ui.format.currentLocale
import de.yurtemre.sonora.ui.format.timeText
import de.yurtemre.sonora.ui.screens.settings.ConnectedChoice
import de.yurtemre.sonora.ui.theme.SleeveColors
import de.yurtemre.sonora.ui.theme.SleeveRowShape
import de.yurtemre.sonora.ui.theme.SleeveShape
import de.yurtemre.sonora.ui.theme.tabular
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.koin.compose.koinInject
import java.text.NumberFormat
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val CellSize = 12.dp
private val CellGap = 3.dp

/**
 * Listening diary (roadmap rank 37): a year heat grid, streaks, the plays of one day, "on this day", forget-this-day,
 * the history retention setting and a local CSV/JSON export. Everything is read from `play_events` on this device.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiaryRoute(onBack: () -> Unit) {
    val library: LibraryRepository = koinInject()
    val stats: StatsRepository = koinInject()
    val settings: SettingsRepository = koinInject()
    val vm = viewModel { DiaryViewModel(library, stats, settings) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val res = LocalResources.current
    val locale = currentLocale()
    var forgetDate by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRetention by rememberSaveable { mutableStateOf<Int?>(null) }
    var exporting by remember { mutableStateOf(false) }

    fun export(uri: android.net.Uri?, format: DiaryExportFormat) {
        if (uri == null) return
        exporting = true
        scope.launch {
            val msg = try {
                val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("no stream")
                val n = out.use { vm.export(it, format) }
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                res.getQuantityString(R.plurals.diary_export_done, n, n)
            } catch (_: Exception) {
                res.getString(R.string.diary_export_failed)
            }
            exporting = false
            snackbar.showSnackbar(msg)
        }
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DiaryExportFormat.Csv.mime)) {
        export(it, DiaryExportFormat.Csv)
    }
    val jsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DiaryExportFormat.Json.mime)) {
        export(it, DiaryExportFormat.Json)
    }
    fun launchExport(format: DiaryExportFormat) {
        val name = "sonora-diary-${java.time.LocalDate.now()}.${format.extension}"
        try {
            if (format == DiaryExportFormat.Csv) csvLauncher.launch(name) else jsonLauncher.launch(name)
        } catch (_: ActivityNotFoundException) {
            scope.launch { snackbar.showSnackbar(res.getString(R.string.diary_export_no_picker)) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.diary_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.nav_back)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val grid = ui.grid
        val today = ui.today
        val selected = ui.selected
        if (!ui.loaded || grid == null || today == null || selected == null) {
            Box(Modifier.fillMaxWidth().padding(padding))
            return@Scaffold
        }
        val cs = MaterialTheme.colorScheme
        LazyColumn(
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "streaks") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tile(
                        pluralStringResource(R.plurals.diary_days, ui.streaks.current, ui.streaks.current),
                        stringResource(R.string.diary_streak_current), cs.primary, cs.onPrimary, Modifier.weight(1f),
                    )
                    Tile(
                        pluralStringResource(R.plurals.diary_days, ui.streaks.longest, ui.streaks.longest),
                        stringResource(R.string.diary_streak_longest), cs.surfaceContainerHigh, cs.onSurface, Modifier.weight(1f),
                    )
                }
            }
            item(key = "year") {
                Column(Modifier.fillMaxWidth().background(cs.surfaceContainerHigh, SleeveShape).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.selectYear(ui.year - 1) }, enabled = ui.year > ui.firstYear) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.diary_year_prev))
                        }
                        Text(
                            ui.year.toString(),
                            style = MaterialTheme.typography.headlineMedium.tabular(),
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        IconButton(onClick = { vm.selectYear(ui.year + 1) }, enabled = ui.year < today.year) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.diary_year_next))
                        }
                    }
                    Text(
                        stringResource(R.string.diary_year_summary, count(grid.totalPlays), count(grid.activeDays), grid.year.toString()),
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    HeatGridView(grid, selected, scrollToEnd = grid.year == today.year, onPick = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); vm.selectDate(it) })
                    Spacer(Modifier.height(8.dp))
                    HeatLegend()
                }
            }
            item(key = "day-header") {
                val javaDate = java.time.LocalDate.parse(selected.toString())
                val label = remember(selected, locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(javaDate) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.selectDate(selected.minus(DatePeriod(days = 1))) }) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.diary_day_prev))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                        Text(
                            pluralStringResource(R.plurals.diary_day_plays, ui.dayPlays.size, ui.dayPlays.size),
                            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { vm.selectDate(selected.plus(DatePeriod(days = 1))) }, enabled = selected < today) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.diary_day_next))
                    }
                }
            }
            if (ui.dayPlays.isEmpty()) item(key = "day-empty") {
                Text(
                    stringResource(R.string.diary_day_empty), style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                items(ui.dayPlays, key = { "play-${it.id}" }) { p -> PlayRow(p) }
                if (ui.dayPlays.size >= DIARY_DAY_LIMIT) item(key = "day-cap") {
                    Text(
                        stringResource(R.string.diary_day_cap, count(DIARY_DAY_LIMIT)),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                }
                item(key = "forget") {
                    OutlinedButton(
                        onClick = { forgetDate = selected.toString() },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.diary_forget))
                    }
                }
            }
            item(key = "otd-title") {
                Text(
                    stringResource(R.string.diary_on_this_day), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 16.dp).semantics { heading() },
                )
            }
            if (ui.onThisDay.isEmpty()) item(key = "otd-empty") {
                Text(stringResource(R.string.diary_on_this_day_empty), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
            } else items(ui.onThisDay, key = { "otd-${it.date}" }) { y -> OnThisDayCard(y) }

            item(key = "retention") {
                Column(Modifier.padding(top = 16.dp)) {
                    Text(stringResource(R.string.diary_retention_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                    Text(
                        stringResource(R.string.diary_retention_summary), style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp),
                    )
                    ConnectedChoice(
                        options = AppSettings.PLAY_EVENT_RETENTION_OPTIONS,
                        selected = ui.retentionMonths,
                        onSelect = { m -> if (vm.wouldPrune(m)) pendingRetention = m else vm.setRetention(m) },
                        label = { retentionLabel(it) },
                    )
                }
            }
            item(key = "export") {
                Column(Modifier.padding(top = 16.dp)) {
                    Text(stringResource(R.string.diary_export_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                    Text(
                        stringResource(R.string.diary_export_summary), style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { launchExport(DiaryExportFormat.Csv) }, enabled = !exporting, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(if (exporting) R.string.diary_export_busy else R.string.diary_export_csv))
                        }
                        Button(onClick = { launchExport(DiaryExportFormat.Json) }, enabled = !exporting, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.diary_export_json))
                        }
                    }
                }
            }
        }
    }

    forgetDate?.let { iso ->
        val date = LocalDate.parse(iso)
        val label = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(java.time.LocalDate.parse(iso))
        ConfirmDialog(
            title = stringResource(R.string.diary_forget_title, label),
            message = stringResource(R.string.diary_forget_message),
            confirmLabel = stringResource(R.string.diary_forget_confirm),
            destructive = true,
            onConfirm = {
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                vm.forgetDay(date)
                scope.launch { snackbar.showSnackbar(res.getString(R.string.diary_forgot)) }
            },
            onDismiss = { forgetDate = null },
        )
    }
    pendingRetention?.let { months ->
        ConfirmDialog(
            title = stringResource(R.string.diary_retention_confirm_title),
            message = if (months == 12) stringResource(R.string.diary_retention_confirm_message_year)
                else stringResource(R.string.diary_retention_confirm_message, retentionLabel(months)),
            confirmLabel = stringResource(R.string.diary_retention_confirm),
            destructive = true,
            onConfirm = { vm.setRetention(months) },
            onDismiss = { pendingRetention = null },
        )
    }
}

@Composable
private fun retentionLabel(months: Int): String = stringResource(
    when (months) {
        3 -> R.string.diary_retention_3
        12 -> R.string.diary_retention_12
        36 -> R.string.diary_retention_36
        else -> R.string.diary_retention_forever
    },
)

@Composable
private fun count(n: Int): String {
    val locale = currentLocale()
    return remember(n, locale) { NumberFormat.getIntegerInstance(locale).format(n) }
}

@Composable
private fun Tile(value: String, label: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.background(container, SleeveShape).padding(16.dp).clearAndSetSemantics { contentDescription = "$value $label" },
    ) {
        Text(value, style = MaterialTheme.typography.displaySmall.tabular(), color = content, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelLarge, color = content.copy(alpha = 0.8f), maxLines = 2)
    }
}

/** Colour for a heat level: surface at 0, Cobalt (theme primary) at 4. */
@Composable
private fun heatColors(): List<Color> {
    val cs = MaterialTheme.colorScheme
    val base = cs.surfaceContainerHighest
    return listOf(base, lerp(base, cs.primary, 0.3f), lerp(base, cs.primary, 0.5f), lerp(base, cs.primary, 0.75f), cs.primary)
}

@Composable
private fun HeatGridView(
    grid: ListeningDiary.HeatGrid, selected: LocalDate, scrollToEnd: Boolean, onPick: (LocalDate) -> Unit,
) {
    val colors = heatColors()
    val outline = MaterialTheme.colorScheme.onSurface
    val density = LocalDensity.current
    val cell = with(density) { CellSize.toPx() }
    val gap = with(density) { CellGap.toPx() }
    val pitch = cell + gap
    val scroll = rememberScrollState()
    val description = stringResource(R.string.diary_heat_cd, grid.year.toString())
    LaunchedEffect(grid.year, scroll.maxValue) {
        // Show the newest weeks of the current year; older years start at January.
        scroll.scrollTo(if (scrollToEnd) scroll.maxValue else 0)
    }
    Box(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
        Canvas(
            Modifier
                .width(CellSize * grid.weeks.size + CellGap * (grid.weeks.size - 1))
                .height(CellSize * 7 + CellGap * 6)
                .semantics { contentDescription = description }
                .pointerInput(grid) {
                    detectTapGestures { o ->
                        val col = (o.x / pitch).toInt()
                        val row = (o.y / pitch).toInt()
                        grid.weeks.getOrNull(col)?.getOrNull(row)?.let { onPick(it.date) }
                    }
                },
        ) {
            grid.weeks.forEachIndexed { c, week ->
                week.forEachIndexed { r, hc ->
                    if (hc != null) {
                        val topLeft = Offset(c * pitch, r * pitch)
                        drawRoundRect(colors[hc.level], topLeft, Size(cell, cell), CornerRadius(3.dp.toPx()))
                        if (hc.date == selected) {
                            drawRoundRect(outline, topLeft, Size(cell, cell), CornerRadius(3.dp.toPx()), style = Stroke(2.dp.toPx()))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatLegend() {
    val colors = heatColors()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.diary_heat_legend_less), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        colors.forEach { Box(Modifier.size(CellSize).background(it, SleeveRowShape)) }
        Text(stringResource(R.string.diary_heat_legend_more), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun songTitle(song: Song?): String = song?.title ?: stringResource(R.string.diary_unknown_song)

@Composable
private fun PlayRow(p: DiaryPlayUi) {
    val cs = MaterialTheme.colorScheme
    val time = timeText(Instant.ofEpochMilli(p.startedAtMs))
    val played = DurationFormat.clockMs(p.playedMs)
    val reason = when (p.reason) {
        PlayEndReason.Completed -> stringResource(R.string.diary_reason_completed)
        PlayEndReason.Skipped -> stringResource(R.string.diary_reason_skipped)
        PlayEndReason.Seeked -> stringResource(R.string.diary_reason_seeked)
        null -> null
    }
    val detail = listOfNotNull(p.song?.artist, reason, stringResource(R.string.diary_play_detail, played)).joinToString(" · ")
    val title = songTitle(p.song)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).background(cs.surfaceContainer, SleeveShape).padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time, style = MaterialTheme.typography.labelLarge.tabular(), color = cs.onSurfaceVariant, modifier = Modifier.width(64.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun OnThisDayCard(y: OnThisDayUi) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(cs.surfaceContainerHigh, SleeveShape).padding(16.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                y.date.year.toString(),
                style = MaterialTheme.typography.headlineMedium.tabular(), color = SleeveColors.Ink,
                modifier = Modifier.background(SleeveColors.Label, SleeveRowShape).padding(horizontal = 10.dp, vertical = 2.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                pluralStringResource(R.plurals.diary_day_plays, y.plays, y.plays),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        y.top.forEach { t ->
            Text(
                stringResource(R.string.diary_on_this_day_top, songTitle(t.song), t.plays.toString()),
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
