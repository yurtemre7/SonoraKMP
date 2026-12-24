package de.yurtemre.sonora.ui.sheets

import de.yurtemre.sonora.jam.JamGuardedPlayback
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.QueueItemUi
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The queue entries that left with a deleted or hidden song, for Undo; see [takeOutOfQueue]. */
internal class QueueRemoval(
    private val playback: PlaybackConnection,
    private val before: List<QueueItemUi>,
    private val removed: Set<Long>,
) {
    /** Waits until the queue has let go of them (a moment, as the player takes edits one by one). */
    suspend fun await() {
        if (removed.isEmpty()) return
        withTimeoutOrNull(APPLIED_WITHIN_MS) { playback.queue.first { q -> q.items.none { it.entryUid in removed } } }
    }

    /** Puts them back while the queue is otherwise unchanged. [songOf]: the song now, null when it did not come back. */
    suspend fun undo(songOf: suspend (Song) -> Song?) {
        val rest = before.map { it.entryUid }.filterNot { it in removed }
        if (removed.isEmpty() || playback.queue.value.items.map { it.entryUid } != rest) return
        before.forEachIndexed { index, item ->
            if (item.entryUid in removed) songOf(item.song)?.let { playback.insertQueueItem(it.id, index) }
        }
    }

    private companion object {
        const val APPLIED_WITHIN_MS = 2_000L
    }
}

/** The app's own queue; empty for a Jam guest, whose queue mirrors the host's and is left alone. */
internal fun PlaybackConnection.ownQueueItems(): List<QueueItemUi> =
    if ((this as? JamGuardedPlayback)?.holdsOwnPlayback == true) emptyList() else queue.value.items

/** Removes every entry of [items] whose file is in [paths] (all tracks of a CUE album share one). */
internal fun PlaybackConnection.takeOutOfQueue(paths: Set<String>, items: List<QueueItemUi> = ownQueueItems()): QueueRemoval {
    val removed = items.filter { it.song.filePath in paths }.mapTo(LinkedHashSet()) { it.entryUid }
    removed.forEach(::removeFromQueue)
    return QueueRemoval(this, items, removed)
}
