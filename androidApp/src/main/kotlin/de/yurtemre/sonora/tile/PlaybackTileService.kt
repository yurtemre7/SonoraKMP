package de.yurtemre.sonora.tile

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import de.yurtemre.sonora.MainActivity
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.SonoraPlaybackService
import de.yurtemre.sonora.playback.togglePlayPauseFromButton
import de.yurtemre.sonora.widget.WidgetStateStore

/**
 * Quick Settings tile (ROADMAP 26): play or pause from the shade, the song title as the label while playing.
 *
 * The tile reads the snapshot the widget already persists ([WidgetStateStore]), so showing it never starts the
 * playback service. Only a tap binds a [MediaController] to [SonoraPlaybackService] (the same session the app and
 * the notification use); it is released again when the shade closes. With nothing loaded a tap opens the app.
 */
class PlaybackTileService : TileService() {
    private var controllerFuture: ListenableFuture<MediaController>? = null

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    override fun onStartListening() {
        super.onStartListening()
        getSharedPreferences(WidgetStateStore.PREFS_NAME, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(prefsListener)
        refresh()
    }

    override fun onStopListening() {
        getSharedPreferences(WidgetStateStore.PREFS_NAME, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(prefsListener)
        releaseController()
        super.onStopListening()
    }

    override fun onDestroy() {
        releaseController()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val model = currentModel()
        if (model.action == TileAction.OpenApp) openApp() else toggle()
    }

    private fun currentModel() = PlaybackTileModel.from(WidgetStateStore.load(this), getString(R.string.tile_label))

    private fun refresh() {
        val tile = qsTile ?: return
        val m = currentModel()
        tile.state = if (m.active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = m.label
        tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_playback)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = m.subtitle
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            tile.stateDescription = getString(if (m.active) R.string.tile_state_playing else R.string.tile_state_paused)
        }
        tile.updateTile()
    }

    private fun toggle() {
        val future = controllerFuture ?: run {
            val token = SessionToken(this, ComponentName(this, SonoraPlaybackService::class.java))
            MediaController.Builder(this, token).buildAsync().also { controllerFuture = it }
        }
        future.addListener({
            val controller = runCatching { future.get() }.getOrNull()
            if (controller == null) {
                // Could not reach the session: forget the failed future and fall back to opening the app.
                if (controllerFuture === future) controllerFuture = null
                openApp()
                return@addListener
            }
            when {
                // The session has nothing loaded yet (cold start still restoring): let the app take over.
                controller.mediaItemCount == 0 -> openApp()
                else -> controller.togglePlayPauseFromButton()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun releaseController() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
    }

    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val launch = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        val start = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
                )
            } else {
                startActivityAndCollapse(launch)
            }
        }
        if (isLocked) unlockAndRun { start() } else start()
    }
}
