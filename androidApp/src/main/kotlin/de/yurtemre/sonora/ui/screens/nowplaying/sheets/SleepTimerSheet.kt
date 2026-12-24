package de.yurtemre.sonora.ui.screens.nowplaying.sheets

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.SleepTimerUiState
import de.yurtemre.sonora.shared.audio.SleepAlbumRun
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.format.DurationFormat
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject
import kotlin.math.roundToInt

private val PresetMinutes = AppSettings.SLEEP_TIMER_MINUTES_OPTIONS
private val PresetRows = PresetMinutes.chunked(3) // 6 presets: two rows of 3 so "60 min" never clips
private val TrackPresets = listOf(2, 3, 5, 10)
private val CustomRange = AppSettings.SLEEP_TIMER_CUSTOM_MINUTES
// Same choices as settings, so the saved default fade (incl. 60 s) is always selectable here.
private val FadeOptions = AppSettings.SLEEP_TIMER_FADE_OPTIONS

/** Sleep timer sheet (UI-19, PLAY-26/27): presets, custom duration, finish-song, fade, live countdown. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SleepTimerSheet(
    onDismiss: () -> Unit,
    connection: PlaybackConnection = koinInject(),
    settingsRepository: SettingsRepository = koinInject(),
) {
    val state by connection.sleepTimer.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    var fade by rememberSaveable { mutableIntStateOf(AppSettings().sleepTimerFadeOutSeconds) }
    var finishSong by rememberSaveable { mutableStateOfBool(false) }
    // null = no duration (finish-song only), -1 = custom slider value, otherwise preset minutes.
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    // Stop after this many songs (current one included); null = use the minutes selection instead.
    var selectedTracks by rememberSaveable { mutableStateOf<Int?>(null) }
    // Stop at the end of the current album run in the queue (runs as a track-count timer).
    var untilAlbum by rememberSaveable { mutableStateOfBool(false) }
    val queue by connection.queue.collectAsStateWithLifecycle()
    val albumLeft = remember(queue) { SleepAlbumRun.songsLeft(queue.items.map { it.song }, queue.currentIndex) }
    var customMin by rememberSaveable { mutableFloatStateOf(20f) }
    var defaultsApplied by rememberSaveable { mutableStateOfBool(false) }
    LaunchedEffect(Unit) {
        // Apply the saved defaults once per sheet; later recompositions (e.g. rotation) keep the user's edits.
        if (defaultsApplied) return@LaunchedEffect
        val d = settingsRepository.settings.first()
        finishSong = d.sleepTimerFinishSong
        val m = d.sleepTimerDefaultMinutes
        if (m in PresetMinutes) selected = m
        else if (m > 0) { customMin = m.coerceIn(CustomRange.first, CustomRange.last).toFloat(); selected = -1 }
        fade = AppSettings.nearestOption(FadeOptions, d.sleepTimerFadeOutSeconds)
        defaultsApplied = true
    }
    val minutes: Int? = when (val sel = selected) {
        null -> null
        -1 -> customMin.roundToInt()
        else -> sel
    }

    fun start() {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        val tracks = if (untilAlbum && albumLeft > 0) albumLeft else selectedTracks
        if (tracks != null) connection.startSleepTimerTracks(tracks, fade)
        else connection.startSleepTimer((minutes ?: 0) * 60_000L, finishSong, fade)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.sleep_sheet_title), style = MaterialTheme.typography.headlineSmall)
            AnimatedContent(targetState = state is SleepTimerUiState.Inactive, label = "sleep") { inactive ->
                if (!inactive) RunningSection(state, connection) else Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(stringResource(R.string.sleep_sheet_presets), style = MaterialTheme.typography.titleSmall)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { PresetRows.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                            row.forEachIndexed { i, m ->
                                ToggleButton(
                                    checked = selected == m,
                                    onCheckedChange = {
                                        selected = if (it) m else null
                                        if (it) { selectedTracks = null; untilAlbum = false }
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    },
                                    modifier = Modifier.weight(1f).height(56.dp),
                                    shapes = connectedShapes(i, row.size),
                                ) { Text(stringResource(R.string.sleep_preset_minutes, m), maxLines = 1) }
                            }
                        }
                    } }
                    Text(stringResource(R.string.sleep_custom_label, customMin.roundToInt()), style = MaterialTheme.typography.titleSmall)
                    val sliderName = stringResource(R.string.sleep_custom_slider)
                    val sliderValue = stringResource(R.string.sleep_preset_minutes, customMin.roundToInt())
                    Slider(
                        value = customMin,
                        onValueChange = {
                            if (it.roundToInt() != customMin.roundToInt()) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            customMin = it
                            selected = -1
                            selectedTracks = null
                            untilAlbum = false
                        },
                        valueRange = CustomRange.first.toFloat()..CustomRange.last.toFloat(),
                        steps = CustomRange.last - CustomRange.first - 1, // whole minutes
                        modifier = Modifier.semantics {
                            contentDescription = sliderName
                            stateDescription = sliderValue
                        },
                    )
                    Text(stringResource(R.string.sleep_tracks_label), style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                        TrackPresets.forEachIndexed { i, n ->
                            ToggleButton(
                                checked = selectedTracks == n,
                                onCheckedChange = {
                                    selectedTracks = if (it) n else null
                                    if (it) { selected = null; untilAlbum = false }
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                },
                                modifier = Modifier.weight(1f).height(48.dp),
                                shapes = connectedShapes(i, TrackPresets.size),
                            ) { Text(stringResource(R.string.sleep_tracks_option, n), maxLines = 1) }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .toggleable(finishSong, role = Role.Switch) { finishSong = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.sleep_finish_song), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.sleep2_finish_song_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = finishSong, onCheckedChange = null)
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .toggleable(untilAlbum && albumLeft > 0, enabled = albumLeft > 0, role = Role.Switch) {
                                untilAlbum = it
                                if (it) { selected = null; selectedTracks = null }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.sleep_album_end), style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (albumLeft > 0) pluralStringResource(R.plurals.sleep_album_end_left, albumLeft, albumLeft)
                                else stringResource(R.string.sleep_album_end_none),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = untilAlbum && albumLeft > 0, onCheckedChange = null, enabled = albumLeft > 0)
                    }
                    Text(
                        if (fade == 0) stringResource(R.string.sleep_fade_off) else stringResource(R.string.sleep_fade_label, fade),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                        FadeOptions.forEachIndexed { i, s ->
                            ToggleButton(
                                checked = fade == s,
                                onCheckedChange = { fade = s; haptics.performHapticFeedback(HapticFeedbackType.ToggleOn) },
                                modifier = Modifier.weight(1f).height(48.dp),
                                shapes = connectedShapes(i, FadeOptions.size),
                            ) { Text(if (s == 0) stringResource(R.string.sleep_fade_option_off) else stringResource(R.string.sleep_fade_option, s), maxLines = 1) }
                        }
                    }
                    Button(
                        onClick = { start(); onDismiss() },
                        enabled = minutes != null || finishSong || selectedTracks != null || (untilAlbum && albumLeft > 0),
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                    ) {
                        Text(
                            when {
                                untilAlbum && albumLeft > 0 -> stringResource(R.string.sleep_album_end)
                                selectedTracks != null -> stringResource(R.string.sleep_tracks_start, selectedTracks!!)
                                minutes != null -> stringResource(R.string.sleep_custom_start, minutes)
                                finishSong -> stringResource(R.string.sleep2_start_finish_only)
                                else -> stringResource(R.string.sleep2_start)
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RunningSection(state: SleepTimerUiState, connection: PlaybackConnection) {
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val fading = when (state) {
            is SleepTimerUiState.Countdown -> state.isFading
            is SleepTimerUiState.FinishSong -> state.isFading
            else -> false
        }
        when (state) {
            is SleepTimerUiState.Countdown -> {
                val progress = if (state.totalMs > 0) state.remainingMs.toFloat() / state.totalMs else 0f
                CircularWavyProgressIndicator(progress = { progress }, modifier = Modifier.size(160.dp))
                Text(stringResource(R.string.sleep_remaining), style = MaterialTheme.typography.labelLarge)
                Text(
                    DurationFormat.clockMs(state.remainingMs),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (state.finishSong) Text(stringResource(R.string.sleep2_then_finish), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is SleepTimerUiState.FinishSong -> Text(stringResource(R.string.sleep2_finishing_status), style = MaterialTheme.typography.titleLarge)
            is SleepTimerUiState.Tracks -> Text(
                pluralStringResource(R.plurals.sleep_tracks_remaining, state.remaining, state.remaining),
                style = MaterialTheme.typography.titleLarge,
            )
            SleepTimerUiState.Inactive -> Unit
        }
        if (fading) Text(stringResource(R.string.sleep_fading), color = MaterialTheme.colorScheme.primary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state !is SleepTimerUiState.Inactive) {
                FilledTonalButton(
                    onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); connection.extendSleepTimer(60_000L) },
                    modifier = Modifier.weight(1f).height(56.dp),
                ) {
                    Text(stringResource(if (state is SleepTimerUiState.Tracks) R.string.sleep_tracks_extend else R.string.sleep_extend))
                }
            }
            OutlinedButton(
                onClick = { haptics.performHapticFeedback(HapticFeedbackType.Reject); connection.cancelSleepTimer() },
                modifier = Modifier.weight(1f).height(56.dp),
            ) { Text(stringResource(R.string.sleep_end)) }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun connectedShapes(index: Int, count: Int) = when (index) {
    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
    count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
}

private fun mutableStateOfBool(v: Boolean) = androidx.compose.runtime.mutableStateOf(v)
