package de.yurtemre.sonora.playback

import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession

/** What an app without any right to control media may do: what the buttons of a remote do, never pick what plays. */
private val TRANSPORT = intArrayOf(
    Player.COMMAND_PLAY_PAUSE,
    Player.COMMAND_PREPARE,
    Player.COMMAND_STOP,
    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
    Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
    Player.COMMAND_SEEK_BACK,
    Player.COMMAND_SEEK_FORWARD,
    Player.COMMAND_SEEK_TO_NEXT,
    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
    Player.COMMAND_SEEK_TO_PREVIOUS,
    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
)

/**
 * The player commands of a controller (D-138). [trusted] ([MediaSession.ControllerInfo.isTrusted]) is the app itself,
 * the system (Bluetooth, lock screen, assistant) and apps with notification access, such as those of a watch. Every
 * installed app can connect; the others only get to read the state and the [TRANSPORT] commands. Before Android 9
 * the system does not say who calls, so the lock screen and Bluetooth get those too.
 */
@OptIn(UnstableApi::class)
fun controllerPlayerCommands(trusted: Boolean): Player.Commands =
    if (trusted) MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
    else MediaSession.ConnectionResult.DEFAULT_UNTRUSTED_PLAYER_COMMANDS.buildUpon().addAll(*TRANSPORT).build()

/**
 * Below Android 13, Media3's notification buttons start the exported service with this intent, and Media3 runs the
 * command as the app itself. Any app can send one, with any command.
 */
private const val NOTIFICATION_ACTION = "androidx.media3.session.CUSTOM_NOTIFICATION_ACTION"
private const val NOTIFICATION_COMMAND = "androidx.media3.session.EXTRAS_KEY_CUSTOM_NOTIFICATION_ACTION"

/** False for a notification button intent with a command that no button has ([NotificationButtons]). */
fun isAllowedStart(intent: Intent?): Boolean =
    intent?.action != NOTIFICATION_ACTION || intent.getStringExtra(NOTIFICATION_COMMAND) in NotificationButtons.COMMANDS
