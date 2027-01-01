package de.yurtemre.sonora.ui.screens.settings.appearance

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.SeekbarStyle
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.screens.nowplaying.ignoresBackdrop
import de.yurtemre.sonora.ui.screens.settings.SegmentedRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Now playing (UI-33): a live preview on top, then the look (style, background) and the controls it shows. */
@Composable
fun SettingsNowPlayingRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val settings by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    fun save(block: suspend SettingsRepository.() -> Unit) { scope.launch { repo.block() } }

    val art = rememberPreviewArt()
    // The full-screen style preview, opened from a card of the player style picker (with the card centre it grows from).
    var preview by remember { mutableStateOf<Pair<NowPlayingStyle, Offset>?>(null) }

    SettingsScaffold(stringResource(R.string.settings_section_now_playing), onBack) {
        item(key = "np_preview") {
            NowPlayingLivePreview(
                settings.playerBackdrop, settings.nowPlayingStyle, settings.showVisualizer, settings.seekbarStyle,
                onOpen = { origin -> preview = settings.nowPlayingStyle to origin },
            )
        }
        settingsGroup("np_look", { stringResource(R.string.settings_section_np_look) }) {
            row("np_style") {
                PlayerStylePicker(settings.nowPlayingStyle, settings.playerBackdrop, art, onPreview = { style, origin -> preview = style to origin })
            }
            // Styles that fill the screen with the cover have no background to choose.
            if (!settings.nowPlayingStyle.ignoresBackdrop) row("np_backdrop") {
                BackdropPicker(settings.playerBackdrop, art, onSelect = { save { setPlayerBackdrop(it) } })
            }
        }
        settingsGroup("np_controls", { stringResource(R.string.settings_section_np_controls) }) {
            row("seekbar_style") {
                SegmentedRow(
                    title = stringResource(R.string.np_ctrl_seekbar_title),
                    options = SeekbarStyle.entries,
                    selected = settings.seekbarStyle,
                    label = { stringResource(it.labelRes) },
                    onSelect = { save { setSeekbarStyle(it) } },
                    icon = Icons.Rounded.LinearScale,
                    subtitle = stringResource(settings.seekbarStyle.descRes),
                )
            }
            row("np_motion") {
                SwitchRow(
                    stringResource(R.string.settings_np_motion), settings.moveWithMusic, { save { setMoveWithMusic(it) } },
                    icon = Icons.Rounded.GraphicEq, subtitle = stringResource(R.string.settings_np_motion_subtitle),
                )
            }
            row("visualizer") {
                SwitchRow(
                    stringResource(R.string.settings_visualizer), settings.showVisualizer, { save { setShowVisualizer(it) } },
                    icon = Icons.Rounded.BarChart, subtitle = stringResource(R.string.settings_visualizer_subtitle),
                )
            }
            row("np_actions") {
                NowPlayingActionsEditor(settings.nowPlayingActions, onChange = { save { setNowPlayingActions(it) } })
            }
        }
    }

    preview?.let { (initial, origin) ->
        StyleFullPreview(
            initial = initial,
            origin = origin,
            saved = settings.nowPlayingStyle,
            savedBackdrop = settings.playerBackdrop,
            seekbarStyle = settings.seekbarStyle,
            showVisualizer = settings.showVisualizer,
            onDismiss = { preview = null },
            onUse = { style, backdrop ->
                save {
                    setNowPlayingStyle(style)
                    if (backdrop != settings.playerBackdrop) setPlayerBackdrop(backdrop)
                }
            },
        )
    }
}
