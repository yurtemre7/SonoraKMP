package de.yurtemre.sonora.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.NotificationAction
import de.yurtemre.sonora.shared.model.RepeatMode
import de.yurtemre.sonora.ui.format.withAppLocale

/**
 * Media notification & lock-screen extra button preferences:
 * while a sleep timer runs, shows "+1 min" and "End timer"; otherwise shows the user's chosen [NotificationAction].
 */
@OptIn(UnstableApi::class)
object NotificationButtons {
    /** Every command a button can have; the service runs no other one for a notification ([isAllowedStart]). */
    val COMMANDS = setOf(
        SessionCommands.SLEEP_EXTEND, SessionCommands.SLEEP_STOP, SessionCommands.CLOSE_PLAYER,
        SessionCommands.TOGGLE_FAVORITE, SessionCommands.CYCLE_REPEAT, SessionCommands.TOGGLE_SHUFFLE,
    )

    fun build(
        baseContext: Context,
        timerActive: Boolean,
        action: NotificationAction = NotificationAction.Close,
        isFavorite: Boolean = false,
        repeat: RepeatMode = RepeatMode.Off,
        isShuffled: Boolean = false,
    ): List<CommandButton> {
        val context = baseContext.withAppLocale()
        if (timerActive) {
            return listOf(
                button(CommandButton.ICON_PLUS, context.getString(R.string.sleep_timer_action_extend), SessionCommands.SLEEP_EXTEND),
                button(CommandButton.ICON_BLOCK, context.getString(R.string.sleep_timer_action_end), SessionCommands.SLEEP_STOP),
            )
        }
        return when (action) {
            NotificationAction.Close -> listOf(
                button(CommandButton.ICON_STOP, context.getString(R.string.notification_close_player), SessionCommands.CLOSE_PLAYER),
            )
            NotificationAction.Favorite -> listOf(
                button(
                    if (isFavorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED,
                    context.getString(R.string.notification_action_favorite),
                    SessionCommands.TOGGLE_FAVORITE,
                ),
            )
            NotificationAction.Repeat -> listOf(
                button(
                    when (repeat) {
                        RepeatMode.Off -> CommandButton.ICON_REPEAT_OFF
                        RepeatMode.All -> CommandButton.ICON_REPEAT_ALL
                        RepeatMode.One -> CommandButton.ICON_REPEAT_ONE
                    },
                    context.getString(R.string.notification_action_repeat),
                    SessionCommands.CYCLE_REPEAT,
                ),
            )
            NotificationAction.Shuffle -> listOf(
                button(
                    if (isShuffled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF,
                    context.getString(R.string.notification_action_shuffle),
                    SessionCommands.TOGGLE_SHUFFLE,
                ),
            )
            NotificationAction.None -> emptyList()
        }
    }

    private fun button(icon: Int, label: String, action: String) = CommandButton.Builder(icon)
        .setDisplayName(label)
        .setSessionCommand(SessionCommands.command(action))
        .setSlots(CommandButton.SLOT_OVERFLOW)
        .build()
}
