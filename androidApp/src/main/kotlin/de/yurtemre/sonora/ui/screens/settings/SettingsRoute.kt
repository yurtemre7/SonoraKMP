package de.yurtemre.sonora.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.ArtTrack
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.BuildConfig
import de.yurtemre.sonora.R
import de.yurtemre.sonora.alarm.AlarmStore
import de.yurtemre.sonora.diagnostics.DiagnosticsLog
import de.yurtemre.sonora.shared.diagnostics.SessionLogFormat
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.DebugCaches
import de.yurtemre.sonora.ui.navigation.Diagnostics
import de.yurtemre.sonora.ui.navigation.SettingsAnalysis
import de.yurtemre.sonora.ui.navigation.SettingsAppearance
import de.yurtemre.sonora.ui.navigation.SettingsBackup
import de.yurtemre.sonora.ui.navigation.SettingsCleanup
import de.yurtemre.sonora.ui.navigation.SettingsConnect
import de.yurtemre.sonora.ui.navigation.SettingsData
import de.yurtemre.sonora.ui.navigation.SettingsEqualizer
import de.yurtemre.sonora.ui.navigation.SettingsGeneral
import de.yurtemre.sonora.ui.navigation.SettingsHeadphones
import de.yurtemre.sonora.ui.navigation.SettingsInfo
import de.yurtemre.sonora.ui.navigation.SettingsLibrary
import de.yurtemre.sonora.ui.navigation.SettingsLyrics
import de.yurtemre.sonora.ui.navigation.SettingsNames
import de.yurtemre.sonora.ui.navigation.SettingsNowPlaying
import de.yurtemre.sonora.ui.navigation.SettingsOnline
import de.yurtemre.sonora.ui.navigation.SettingsPlayback
import de.yurtemre.sonora.ui.navigation.SettingsSound
import de.yurtemre.sonora.ui.navigation.SettingsTimers
import de.yurtemre.sonora.ui.navigation.SettingsUpdates
import de.yurtemre.sonora.ui.navigation.Stats
import de.yurtemre.sonora.ui.screens.nowplaying.ignoresBackdrop
import de.yurtemre.sonora.ui.screens.settings.appearance.labelRes
import de.yurtemre.sonora.ui.screens.settings.online.enabledOnlineExtras
import de.yurtemre.sonora.ui.screens.settings.playback.nextAlarmTime
import org.koin.compose.koinInject

/**
 * Settings hub (SET-01, DESIGN §6c): one row per topic, in six cards. Every topic is one screen away, there are no hubs
 * inside the hub. The tile colour marks the card a topic belongs to; rows show the current value where one line can
 * hold it. [onNavigate] pushes a destination.
 */
@Composable
fun SettingsRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val settingsRepository: SettingsRepository = koinInject()
    val libraryRepository: LibraryRepository = koinInject()
    val alarmStore: AlarmStore = koinInject()
    val s by settingsRepository.settings.collectAsStateWithLifecycle(AppSettings())
    val songs by libraryRepository.songs.collectAsStateWithLifecycle(emptyList())
    val alarms by alarmStore.data.collectAsStateWithLifecycle()
    val nextAlarm = nextAlarmTime(alarms)
    val cs = MaterialTheme.colorScheme

    // Kept while a result's page is open, so going back returns to the results.
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    if (searching) {
        SettingsSearch(query, { query = it }, onClose = { searching = false; query = "" }, onNavigate = onNavigate)
        return
    }

    SettingsScaffold(stringResource(R.string.nav_title_settings), onBack) {
        item(key = "search") { SettingsSearchButton { searching = true } }
        settingsGroup("app", { stringResource(R.string.settings_hub_section_app) }) {
            val tone = Tone(cs.primary, cs.onPrimary)
            row("appearance") {
                HubRow(R.string.settings_appearance_title, Icons.Rounded.Palette, tone, "${stringResource(s.themeMode.labelRes)} · ${stringResource(s.themeColorSource.labelRes)}") {
                    onNavigate(SettingsAppearance)
                }
            }
            row("now_playing") {
                HubRow(R.string.settings_section_now_playing, Icons.Rounded.ArtTrack, tone, nowPlayingSummary(s)) {
                    onNavigate(SettingsNowPlaying)
                }
            }
            row("general") {
                HubRow(R.string.settings_section_general, Icons.Rounded.Tune, tone, stringResource(R.string.settings_hub_general_subtitle)) {
                    onNavigate(SettingsGeneral)
                }
            }
        }
        settingsGroup("listening", { stringResource(R.string.settings_hub_section_listening) }) {
            val tone = Tone(cs.inverseSurface, cs.inverseOnSurface)
            row("playback") {
                HubRow(R.string.playback, Icons.Rounded.PlayArrow, tone, stringResource(R.string.settings_hub_playback_subtitle)) { onNavigate(SettingsPlayback) }
            }
            row("sound") {
                HubRow(R.string.settings_hub_sound_title, Icons.AutoMirrored.Rounded.VolumeUp, tone, stringResource(R.string.settings_hub_sound_subtitle)) { onNavigate(SettingsSound) }
            }
            row("equalizer") {
                HubRow(
                    R.string.settings_hub_equalizer_title, Icons.Rounded.Equalizer, tone,
                    stringResource(if (s.parametricEqEnabled) R.string.settings_hub_on else R.string.settings_off),
                ) { onNavigate(SettingsEqualizer) }
            }
            row("headphones") {
                HubRow(R.string.settings_section_headphones, Icons.Rounded.Headset, tone, stringResource(R.string.settings_hub_headphones_subtitle)) { onNavigate(SettingsHeadphones) }
            }
            row("timers") {
                HubRow(
                    R.string.settings_hub_timers_title, Icons.Rounded.Alarm, tone,
                    nextAlarm?.let { stringResource(R.string.settings_hub_value, stringResource(R.string.alarm_title), it) } ?: stringResource(R.string.alarm_hub_off),
                ) { onNavigate(SettingsTimers) }
            }
        }
        settingsGroup("collection", { stringResource(R.string.settings_hub_section_collection) }) {
            val tone = Tone(cs.tertiary, cs.onTertiary)
            row("library") {
                HubRow(
                    R.string.settings_section_library, Icons.Rounded.LibraryMusic, tone,
                    if (s.scanFolderPath == null) stringResource(R.string.settings_library_no_folder)
                    else pluralStringResource(R.plurals.settings_library_song_count, songs.size, songs.size),
                ) { onNavigate(SettingsLibrary) }
            }
            row("names") {
                HubRow(R.string.settings_library_artists_header, Icons.Rounded.Sell, tone, stringResource(R.string.settings_hub_names_subtitle)) { onNavigate(SettingsNames) }
            }
            row("lyrics") {
                HubRow(R.string.settings_library_lyrics_header, Icons.Rounded.Lyrics, tone, stringResource(R.string.settings_hub_lyrics_subtitle)) { onNavigate(SettingsLyrics) }
            }
            row("analysis") {
                HubRow(R.string.settings_section_analysis, Icons.Rounded.GraphicEq, tone, stringResource(R.string.settings_hub_analysis_subtitle)) { onNavigate(SettingsAnalysis) }
            }
            row("cleanup") {
                HubRow(R.string.settings_hub_cleanup_title, Icons.Rounded.CleaningServices, tone, stringResource(R.string.settings_hub_cleanup_subtitle)) { onNavigate(SettingsCleanup) }
            }
            row("stats") {
                HubRow(R.string.settings_stats_title, Icons.Rounded.Insights, tone, stringResource(R.string.view_statistics_subtitle)) { onNavigate(Stats) }
            }
        }
        settingsGroup("connections", { stringResource(R.string.settings_hub_section_connections) }) {
            val tone = Tone(cs.secondary, cs.onSecondary)
            row("connect") {
                HubRow(R.string.settings_hub_connect_title, Icons.Rounded.Devices, tone, stringResource(R.string.settings_hub_connect_subtitle)) { onNavigate(SettingsConnect) }
            }
            row("online") {
                HubRow(
                    R.string.online_title, Icons.Rounded.Cloud, tone,
                    if (!s.onlineFeaturesEnabled) stringResource(R.string.online_hub_subtitle_off)
                    else stringResource(R.string.online_hub_subtitle_on, s.enabledOnlineExtras()),
                ) { onNavigate(SettingsOnline) }
            }
        }
        settingsGroup("data", { stringResource(R.string.settings_section_data) }) {
            val tone = Tone(cs.primaryContainer, cs.onPrimaryContainer)
            row("backup") {
                HubRow(R.string.settings_backup_title, Icons.Rounded.SettingsBackupRestore, tone, stringResource(R.string.settings_hub_backup_subtitle)) { onNavigate(SettingsBackup) }
            }
            row("privacy") {
                HubRow(R.string.settings_hub_data_title, Icons.Rounded.PrivacyTip, tone, stringResource(R.string.settings_hub_data_subtitle)) { onNavigate(SettingsData) }
            }
        }
        settingsGroup("about", { stringResource(R.string.settings_section_about) }) {
            val tone = Tone(cs.surfaceContainerHighest, cs.onSurface)
            row("updates") {
                HubRow(R.string.settings_updates_title, Icons.Rounded.SystemUpdate, tone, stringResource(R.string.settings_updates_subtitle)) { onNavigate(SettingsUpdates) }
            }
            row("info") {
                HubRow(R.string.settings_info_title, Icons.Rounded.Info, tone, stringResource(R.string.settings_hub_about_subtitle)) { onNavigate(SettingsInfo) }
            }
            row("diagnostics") {
                val previous by DiagnosticsLog.previousEntries.collectAsStateWithLifecycle()
                val crashed = remember(previous) { SessionLogFormat.summarize(previous).hasCrash }
                HubRow(
                    R.string.diagnostics_title, Icons.Rounded.BugReport, tone,
                    stringResource(if (crashed) R.string.diagnostics_settings_crashed else R.string.diagnostics_settings_subtitle),
                ) { onNavigate(Diagnostics) }
            }
            if (BuildConfig.DEBUG) row("debug") {
                HubRow(R.string.settings_debug_title, Icons.Rounded.DeveloperMode, tone, stringResource(R.string.settings_debug_subtitle)) { onNavigate(DebugCaches) }
            }
        }
    }
}

/** The player style, with the background where the style shows one. */
@Composable
private fun nowPlayingSummary(s: AppSettings): String {
    val style = stringResource(s.nowPlayingStyle.labelRes)
    return if (s.nowPlayingStyle.ignoresBackdrop) style else "$style · ${stringResource(s.playerBackdrop.labelRes)}"
}

/** Flat colour pair of a hub tile. */
private class Tone(val container: Color, val content: Color)

@Composable
private fun HubRow(title: Int, icon: ImageVector, tone: Tone, subtitle: String, onClick: () -> Unit) {
    SettingsRow(
        stringResource(title), subtitle = subtitle, chevron = true, onClick = onClick,
        iconTile = {
            Box(Modifier.size(40.dp).background(tone.container, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(24.dp), tint = tone.content)
            }
        },
    )
}
