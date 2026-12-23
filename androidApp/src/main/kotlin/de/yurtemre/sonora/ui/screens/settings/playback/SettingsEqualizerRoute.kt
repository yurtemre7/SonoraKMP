package de.yurtemre.sonora.ui.screens.settings.playback

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import org.koin.compose.koinInject

/** Equalizer: the parametric EQ editor (SET-04b) on its own page. */
@Composable
fun SettingsEqualizerRoute(onBack: () -> Unit) {
    val repo: SettingsRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val snackbar = remember { SnackbarHostState() }
    val eq = rememberParametricEqController(s, snackbar)
    SettingsScaffold(stringResource(R.string.settings_hub_equalizer_title), onBack, snackbar) { parametricEqSection(eq) }
}
