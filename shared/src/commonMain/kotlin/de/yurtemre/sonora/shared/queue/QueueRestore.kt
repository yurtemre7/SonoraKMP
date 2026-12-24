package de.yurtemre.sonora.shared.queue

import de.yurtemre.sonora.shared.model.QueueEntry
import de.yurtemre.sonora.shared.model.QueueState
import de.yurtemre.sonora.shared.settings.SavedPlaybackState

/**
 * PLAY-24: the queue of the last session, without the songs that are no longer in the library ([known] ids). The play
 * order is always the saved one: it differs from the original order after a shuffle, and also after sorting by hand.
 */
fun QueueState.restored(saved: SavedPlaybackState, known: Set<Long>): QueueState {
    val ids = saved.queueIds.filter { it in known }.ifEmpty { listOf(saved.songId) }
    val base = load(saved.originalQueueIds.filter { it in known }.ifEmpty { ids }, playlistContext = saved.playlistContext)
    val byId = HashMap<Long, ArrayDeque<QueueEntry>>()
    base.original.forEach { byId.getOrPut(it.songId) { ArrayDeque() }.addLast(it) }
    var uid = base.nextUid
    val entries = ids.map { id -> byId[id]?.removeFirstOrNull() ?: QueueEntry(uid++, id) }
    // The same song can be queued twice. Older versions saved no index: then it is the first one.
    val current = saved.currentIndex?.takeIf { saved.queueIds.getOrNull(it) == saved.songId && saved.songId in known }
        ?.let { at -> saved.queueIds.take(at).count { it in known } }
        ?: entries.indexOfFirst { it.songId == saved.songId }.coerceAtLeast(0)
    return base.copy(entries = entries, currentIndex = current, isShuffled = saved.isShuffled, nextUid = uid)
}
