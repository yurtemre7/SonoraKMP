package de.yurtemre.sonora.ui.screens.settings.data

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.platform.DataJobs
import de.yurtemre.sonora.ui.components.ConfirmDialog
import de.yurtemre.sonora.ui.navigation.SettingsPrivacy
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import de.yurtemre.sonora.ui.screens.settings.settingsHeader
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Privacy and data: permissions explained (SET-05) and the danger zone (SET-08). */
@Composable
fun SettingsDataRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val jobs: DataJobs = koinInject()
    val contextRes = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    val running by jobs.running.collectAsStateWithLifecycle()
    val wipeEnd by jobs.wipeEnd.collectAsStateWithLifecycle()
    // After a finished wipe the gate starts the app over, from whatever screen (GateHost).
    LaunchedEffect(wipeEnd) {
        if (wipeEnd != DataJobs.WipeEnd.Failed) return@LaunchedEffect
        scope.launch { snackbar.showSnackbar(contextRes.getString(R.string.settings_reset_failed)) }
        jobs.wipeEndShown(DataJobs.WipeEnd.Failed)
    }

    SettingsScaffold(stringResource(R.string.settings_hub_data_title), onBack, snackbar) {
        settingsGroup("privacy_group") {
            row("privacy") {
                SettingsRow(
                    stringResource(R.string.settings_privacy_title), icon = Icons.Outlined.PrivacyTip,
                    subtitle = stringResource(R.string.privacy_subtitle), chevron = true,
                    onClick = { onNavigate(SettingsPrivacy) },
                )
            }
        }

        settingsHeader("danger") { stringResource(R.string.settings_section_danger) }
        item(key = "danger_card") {
            DangerZoneCard(busy = running == DataJobs.Job.Wiping, onHoldComplete = { confirmReset = true })
        }
    }

    if (confirmReset) {
        ConfirmDialog(
            title = stringResource(R.string.settings_reset_confirm_title),
            message = stringResource(R.string.settings_reset_confirm_body),
            confirmLabel = stringResource(R.string.settings_reset_action),
            destructive = true,
            onDismiss = { confirmReset = false },
            onConfirm = {
                confirmReset = false
                jobs.wipe()
            },
        )
    }
}
