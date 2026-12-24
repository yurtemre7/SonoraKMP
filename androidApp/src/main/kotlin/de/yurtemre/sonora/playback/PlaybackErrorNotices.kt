package de.yurtemre.sonora.playback

import de.yurtemre.sonora.playback.SessionCommands.PlaybackErrorEvent

/**
 * Which playback errors the user is told about: the first of a run (a folder of broken files is one message, not
 * fifty) and the one that stopped playback. What happened before the app connected is no news any more.
 */
class PlaybackErrorNotices {
    private var seen: Long? = null

    /** The newest state of the session; returns [event] when it is to be shown. */
    fun next(event: PlaybackErrorEvent?): PlaybackErrorEvent? {
        val before = seen
        seen = event?.id ?: 0
        if (event == null || before == null || before == event.id) return null
        return event.takeIf { it.inARow == 1 || it.stopped }
    }
}
