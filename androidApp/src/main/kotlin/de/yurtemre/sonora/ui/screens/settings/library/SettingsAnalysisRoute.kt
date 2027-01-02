package de.yurtemre.sonora.ui.screens.settings.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.loudness.LibraryAnalysis
import de.yurtemre.sonora.loudness.LibraryAnalysis.Run
import de.yurtemre.sonora.shared.audio.loudness.ScanPace
import de.yurtemre.sonora.shared.db.ScanCounts
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.SongMoment
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.ConfirmDialog
import de.yurtemre.sonora.ui.components.labelRes
import de.yurtemre.sonora.ui.screens.nowplaying.sheets.icon
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import de.yurtemre.sonora.ui.theme.tabular
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.math.ceil
import kotlin.math.roundToInt

/** What each kind of moment on Now playing means, in the order of a song. */
private val MomentsExplained = listOf(
    SongMoment.Kind.Intro to R.string.moment_intro_about,
    SongMoment.Kind.Rise to R.string.moment_rise_about,
    SongMoment.Kind.Part to R.string.moment_part_about,
    SongMoment.Kind.Break to R.string.moment_break_about,
    SongMoment.Kind.Drop to R.string.moment_drop_about,
    SongMoment.Kind.Maybe to R.string.moment_maybe_about,
    SongMoment.Kind.Outro to R.string.moment_outro_about,
)

/** Song analysis (D-171): how far it is, go on or pause, try failed songs again, start over, and whether it runs by itself. */
@Composable
fun SettingsAnalysisRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val analysis: LibraryAnalysis = koinInject()
    val settings by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val loaded by analysis.counts.collectAsStateWithLifecycle(null)
    val runFlow = remember(analysis) { analysis.run }
    val run by runFlow.collectAsStateWithLifecycle(Run.None)
    val current by analysis.current.collectAsStateWithLifecycle()
    val speed by analysis.speed.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirmStartOver by rememberSaveable { mutableStateOf(false) }
    val counts = loaded ?: ScanCounts(0, 0, 0)
    // Leaving the screen right after a tap must not stop it halfway.
    fun act(block: suspend LibraryAnalysis.() -> Unit) { scope.launch(NonCancellable) { analysis.block() } }

    SettingsScaffold(stringResource(R.string.settings_section_analysis), onBack) {
        settingsGroup("analysis_progress") {
            if (loaded != null) row("analysis_progress") { AnalysisProgress(counts, run, current, speed, settings.scanLoudness) }
            row("scan_loudness_now") {
                if (run == Run.Running || run == Run.Starting) {
                    SettingsRow(
                        stringResource(R.string.analysis_pause_title), icon = Icons.Rounded.Pause,
                        subtitle = stringResource(R.string.analysis_pause_subtitle), onClick = { act { pause() } },
                    )
                } else {
                    SettingsRow(
                        stringResource(R.string.settings_loudness_now_title), icon = Icons.Rounded.PlayArrow,
                        subtitle = stringResource(if (counts.waiting > 0) R.string.settings_loudness_now_subtitle else R.string.settings_loudness_now_none),
                        enabled = counts.waiting > 0, onClick = { act { start() } },
                    )
                }
            }
            row("analysis_retry") {
                SettingsRow(
                    stringResource(R.string.analysis_retry_title), icon = Icons.Rounded.Refresh,
                    subtitle = if (counts.failed > 0) pluralStringResource(R.plurals.analysis_retry_subtitle, counts.failed, counts.failed)
                    else stringResource(R.string.analysis_retry_none),
                    enabled = counts.failed > 0, onClick = { act { retryFailed() } },
                )
            }
            row("analysis_start_over") {
                SettingsRow(
                    stringResource(R.string.analysis_start_over_title), icon = Icons.Rounded.RestartAlt,
                    subtitle = stringResource(R.string.analysis_start_over_subtitle),
                    enabled = counts.total > 0, onClick = { confirmStartOver = true },
                )
            }
        }
        settingsGroup("analysis_automatic", note = { stringResource(R.string.settings_loudness_scan_subtitle) }) {
            row("scan_loudness") {
                SwitchRow(
                    stringResource(R.string.settings_loudness_scan_title), settings.scanLoudness, { on -> scope.launch { repo.setScanLoudness(on) } },
                    icon = Icons.Rounded.Speed,
                )
            }
        }
        settingsGroup("analysis_moments", { stringResource(R.string.analysis_moments_title) }, { stringResource(R.string.analysis_moments_note) }) {
            for ((kind, about) in MomentsExplained) row("moment_$kind") {
                SettingsRow(stringResource(kind.labelRes), icon = kind.icon, subtitle = stringResource(about))
            }
        }
    }
    if (confirmStartOver) {
        ConfirmDialog(
            title = stringResource(R.string.analysis_start_over_confirm_title),
            message = stringResource(R.string.analysis_start_over_confirm_message),
            confirmLabel = stringResource(R.string.analysis_start_over_title),
            onConfirm = { act { startOver() } },
            onDismiss = { confirmStartOver = false },
        )
    }
}

/** What the analysis does right now, and why it does not go on; [current] are the titles it works on. */
@Composable
internal fun AnalysisProgress(counts: ScanCounts, run: Run, current: List<String>, speed: ScanPace.Speed?, automatic: Boolean) {
    val (title, text) = when {
        run == Run.Running -> runningTitle(current.size) to speedText(speed, counts.waitingMs)
        run == Run.Starting -> stringResource(R.string.analysis_state_starting) to stringResource(R.string.analysis_state_starting_text)
        counts.total == 0 -> stringResource(R.string.analysis_state_empty) to null
        counts.waiting == 0 -> stringResource(R.string.analysis_state_done) to null
        automatic -> stringResource(R.string.analysis_state_charger) to stringResource(R.string.analysis_state_charger_text)
        else -> stringResource(R.string.analysis_state_paused) to stringResource(R.string.analysis_state_paused_text)
    }
    val share by animateFloatAsState(
        if (counts.total == 0) 0f else (counts.total - counts.waiting).toFloat() / counts.total, label = "analysisShare",
    )
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        SettingsRow(title, icon = Icons.Rounded.GraphicEq, subtitle = text)
        if (counts.total == 0) return@Column
        LinearProgressIndicator(
            progress = { share },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Text(
            listOfNotNull(
                stringResource(R.string.analysis_count_done, counts.done, counts.total),
                stringResource(R.string.analysis_count_waiting, counts.waiting).takeIf { counts.waiting > 0 },
                stringResource(R.string.analysis_count_failed, counts.failed).takeIf { counts.failed > 0 },
            ).joinToString(" · "),
            Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            style = MaterialTheme.typography.bodyMedium.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Always two lines: titles come and go every few seconds, and the rows below must stay where they are.
        if (run == Run.Running) Text(
            current.joinToString(" · "),
            Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun runningTitle(songs: Int): String =
    if (songs == 0) stringResource(R.string.analysis_state_running) else pluralStringResource(R.plurals.analysis_state_running_songs, songs, songs)

/** "24 songs per minute · about 12 min left". */
@Composable
private fun speedText(speed: ScanPace.Speed?, waitingMs: Long): String {
    if (speed == null) return stringResource(R.string.analysis_speed_unknown)
    val perMinute = if (speed.songsPerMinute >= 10) speed.songsPerMinute.roundToInt().toString()
    else String.format(LocalConfiguration.current.locales[0], "%.1f", speed.songsPerMinute)
    return listOfNotNull(stringResource(R.string.analysis_speed, perMinute), speed.msFor(waitingMs)?.let { leftText(it) }).joinToString(" · ")
}

@Composable
private fun leftText(ms: Long): String {
    val minutes = ceil(ms / 60_000.0).toInt()
    return when {
        minutes <= 1 -> stringResource(R.string.analysis_left_under_minute)
        minutes < 60 -> stringResource(R.string.analysis_left_minutes, minutes)
        // The minutes are a guess by then: in steps of ten.
        else -> (minutes / 10 * 10).let { stringResource(R.string.analysis_left_hours, it / 60, it % 60) }
    }
}
