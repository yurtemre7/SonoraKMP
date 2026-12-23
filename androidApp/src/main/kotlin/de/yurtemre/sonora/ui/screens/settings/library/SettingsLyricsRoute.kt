package de.yurtemre.sonora.ui.screens.settings.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.allowsOnline
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.SettingsOnline
import de.yurtemre.sonora.ui.screens.settings.SettingsScaffold
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import org.koin.compose.koinInject

/** Lyrics: download missing ones from LRCLIB (D-128) and bring back lyrics removed from the lyrics view. */
@Composable
fun SettingsLyricsRoute(onBack: () -> Unit, onNavigate: (NavKey) -> Unit = {}) {
    val repo: SettingsRepository = koinInject()
    val library: LibraryRepository = koinInject()
    val s by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val songs by library.songs.collectAsStateWithLifecycle(emptyList())

    SettingsScaffold(stringResource(R.string.settings_library_lyrics_header), onBack) {
        settingsGroup("lyrics") {
            row("batch_lyrics") {
                BatchLyricsRow(
                    songs = songs,
                    onlineLyricsAllowed = s.allowsOnline(OnlineFeature.Lyrics),
                    onOpenOnlineSettings = { onNavigate(SettingsOnline) },
                )
            }
            row("hidden_lyrics") { HiddenLyricsRow(songs) }
        }
    }
}
