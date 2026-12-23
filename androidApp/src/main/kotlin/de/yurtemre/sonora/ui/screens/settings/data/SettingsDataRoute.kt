package de.yurtemre.sonora.ui.screens.settings.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.platform.AppWiper
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.ConfirmDialog
import de.yurtemre.sonora.ui.navigation.SettingsBackup
import de.yurtemre.sonora.ui.navigation.SettingsPrivacy
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.settingsHeader
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Privacy and data: permissions explained (SET-05), backup and restore (SET-06) and the danger zone (SET-08). */
@Composable
fun SettingsDataRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    var wiping by remember { mutableStateOf(false) }
    val wiper = AppWiper(
        context, koinInject(), repo, koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(), koinInject(),
    )

    SettingsScaffold(stringResource(R.string.settings_hub_data_title), onBack, snackbar) {
        item(key = "privacy") {
            SettingsRow(
                stringResource(R.string.settings_privacy_title), icon = Icons.Outlined.PrivacyTip,
                subtitle = stringResource(R.string.privacy_subtitle), chevron = true,
                onClick = { onNavigate(SettingsPrivacy) },
            )
        }
        item(key = "backup") {
            SettingsRow(
                stringResource(R.string.settings_backup_title), icon = Icons.Rounded.SettingsBackupRestore,
                subtitle = stringResource(R.string.settings_backup_subtitle), chevron = true,
                onClick = { onNavigate(SettingsBackup) },
            )
        }

        settingsHeader("danger") { stringResource(R.string.settings_section_danger) }
        item(key = "danger_card") {
            DangerZoneCard(busy = wiping, onHoldComplete = { confirmReset = true })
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
                wiping = true
                scope.launch {
                    val ok = runCatching { wiper.wipe() }.isSuccess
                    wiping = false
                    val activity = context.findActivity()
                    if (ok && activity != null) AppWiper.restart(activity)
                    else snackbar.showSnackbar(contextRes.getString(R.string.settings_reset_failed))
                }
            },
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
