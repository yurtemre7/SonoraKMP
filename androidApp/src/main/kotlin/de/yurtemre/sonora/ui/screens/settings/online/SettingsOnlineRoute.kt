package de.yurtemre.sonora.ui.screens.settings.online

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.ConfirmDialog
import de.yurtemre.sonora.ui.navigation.SettingsUpdates
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsHeader
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** The extras that have a switch on this page (the update check lives on the Updates page). */
private val extras = listOf(
    OnlineFeature.Lyrics, OnlineFeature.MetadataLookup, OnlineFeature.CoverArt, OnlineFeature.ListenBrainz,
)

private fun OnlineFeature.icon(): ImageVector = when (this) {
    OnlineFeature.Lyrics -> Icons.Rounded.MusicNote
    OnlineFeature.MetadataLookup -> Icons.Rounded.Search
    OnlineFeature.CoverArt -> Icons.Rounded.Image
    OnlineFeature.ListenBrainz -> Icons.Rounded.Sync
    OnlineFeature.UpdateCheck -> Icons.Rounded.SystemUpdate
}

@Composable
private fun OnlineFeature.title(): String = stringResource(
    when (this) {
        OnlineFeature.UpdateCheck -> R.string.online_updates_title
        OnlineFeature.Lyrics -> R.string.online_lyrics_title
        OnlineFeature.MetadataLookup -> R.string.online_metadata_title
        OnlineFeature.CoverArt -> R.string.online_cover_art_title
        OnlineFeature.ListenBrainz -> R.string.online_listenbrainz_title
    },
)

@Composable
private fun OnlineFeature.sentNote(): String = stringResource(
    when (this) {
        OnlineFeature.UpdateCheck -> R.string.online_updates_sent
        OnlineFeature.Lyrics -> R.string.online_lyrics_sent
        OnlineFeature.MetadataLookup -> R.string.online_metadata_sent
        OnlineFeature.CoverArt -> R.string.online_cover_art_sent
        OnlineFeature.ListenBrainz -> R.string.online_listenbrainz_sent
    },
)

/** Number of enabled extras, for the hub's live line. */
fun AppSettings.enabledOnlineExtras(): Int = extras.count { onlineFeatureEnabled(it) }

/**
 * Settings > Online features (ROADMAP §3.2): disclosure, the global switch (off by default; turning it on asks once
 * more with the disclosure text) and one switch per feature, disabled while the global switch is off, each with a
 * line saying what is sent where. The update check keeps its own switch on the Updates page.
 */
@Composable
fun SettingsOnlineRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    var confirmGlobal by remember { mutableStateOf(false) }

    SettingsScaffold(stringResource(R.string.online_title), onBack) {
        item(key = "disclosure") { SettingsNote(stringResource(R.string.online_disclosure)) }
        item(key = "global") {
            SwitchRow(
                stringResource(R.string.online_global_title), s.onlineFeaturesEnabled,
                { on -> if (on) confirmGlobal = true else scope.launch { repo.setOnlineFeaturesEnabled(false) } },
                icon = Icons.Rounded.Language, subtitle = stringResource(R.string.online_global_subtitle),
            )
        }

        settingsHeader("extras") { stringResource(R.string.online_section_extras) }
        if (!s.onlineFeaturesEnabled) {
            item(key = "needs_global") { SettingsNote(stringResource(R.string.online_needs_global)) }
        }
        extras.forEach { feature ->
            item(key = "feature_${feature.storageName}") {
                SwitchRow(
                    feature.title(), s.onlineFeatureEnabled(feature),
                    { v -> scope.launch { repo.setOnlineFeatureEnabled(feature, v) } },
                    icon = feature.icon(), subtitle = feature.sentNote(), enabled = s.onlineFeaturesEnabled,
                )
            }
        }
        settingsHeader("listenbrainz") { stringResource(R.string.lb_section) }
        item(key = "listenbrainz_account") {
            ListenBrainzSection(active = s.onlineFeaturesEnabled && s.onlineFeatureEnabled(OnlineFeature.ListenBrainz))
        }
        item(key = "not_yet") { SettingsNote(stringResource(R.string.online_not_yet)) }

        item(key = "update_check") {
            SettingsRow(
                OnlineFeature.UpdateCheck.title(), icon = OnlineFeature.UpdateCheck.icon(),
                subtitle = OnlineFeature.UpdateCheck.sentNote(), chevron = true,
                onClick = { onNavigate(SettingsUpdates) },
            )
        }
    }

    if (confirmGlobal) {
        ConfirmDialog(
            title = stringResource(R.string.online_confirm_title),
            message = stringResource(R.string.online_disclosure),
            onConfirm = { scope.launch { repo.setOnlineFeaturesEnabled(true) } },
            onDismiss = { confirmGlobal = false },
            confirmLabel = stringResource(R.string.online_confirm_turn_on),
        )
    }
}
