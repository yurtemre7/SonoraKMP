package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util

/**
 * One tap on a play/pause button outside the app (widget, Quick Settings tile). Not just `playWhenReady`: that stays
 * true when the queue ends (the tap would only pause), and after an error the player must be prepared again.
 */
@OptIn(UnstableApi::class)
internal fun Player.togglePlayPauseFromButton() {
    Util.handlePlayPauseButtonAction(this)
}
