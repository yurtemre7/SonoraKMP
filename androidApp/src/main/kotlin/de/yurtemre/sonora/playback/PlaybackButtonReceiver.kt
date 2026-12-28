package de.yurtemre.sonora.playback

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.PlaybackStateStore
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Play from a headset or a car while nothing runs (PLAY-23). Media3 starts the playback service in the foreground for
 * it, and the system crashes the app when nothing plays then. So the service only starts when it will find a queue to
 * go on with: the same conditions as [SonoraPlaybackService]'s restore.
 */
@OptIn(UnstableApi::class)
class PlaybackButtonReceiver : MediaButtonReceiver(), KoinComponent {
    private val settings: SettingsRepository by inject()
    private val store: PlaybackStateStore by inject()
    private val library: LibraryRepository by inject()

    /** The answer is needed at once; it takes the settings, the saved session and the library. Without one in time, nothing starts. */
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean = runBlocking {
        withTimeoutOrNull(READ_TIMEOUT_MS) {
            if (!settings.settings.first().restoreLastPlayedSong) return@withTimeoutOrNull false
            val last = store.load()?.songId ?: return@withTimeoutOrNull false
            library.allSongs.first().any { it.id == last } // not getSong: it also finds hidden songs, restore does not
        } ?: false
    }

    private companion object {
        const val READ_TIMEOUT_MS = 3_000L
    }
}
