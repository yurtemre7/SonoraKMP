package de.yurtemre.sonora.shared.backup

import de.yurtemre.sonora.shared.library.SmartRules
import de.yurtemre.sonora.shared.library.cue.CuePoints
import de.yurtemre.sonora.shared.library.cue.CueRange
import de.yurtemre.sonora.shared.library.cue.CueSource
import de.yurtemre.sonora.shared.library.notes.LinerNotes
import de.yurtemre.sonora.shared.model.DropMarks
import de.yurtemre.sonora.shared.model.SongEffects

/** A smart playlist; [rulesJson] is kept as text, so rules a newer app wrote survive a round trip. */
data class BackupSmartPlaylist(val name: String, val matchAll: Boolean, val rulesJson: String, val createdAtMs: Long)

/** Cue points the user set, or ([dismissed]) a suggestion the user turned down. */
data class BackupCue(val startMs: Long, val endMs: Long?, val dismissed: Boolean = false)

/** A liner note is recognised on another device by its song and the instant it was written. */
data class NoteKey(val songId: Long, val createdAtMs: Long)
data class BackupNote(val positionMs: Long, val text: String)

data class PlayKey(val songId: Long, val startedAtMs: Long)
data class BackupPlay(val endedAtMs: Long, val playedMs: Long, val endPositionMs: Long, val reason: Int)

/**
 * What the user created beyond the original (Flutter) v1 sections (BAK-07). Every section is optional and additive:
 * a missing one means "nothing to say" and never clears anything. Song ids are backup-local in a file and library ids
 * after [remap].
 */
data class BackupUserData(
    val ratings: Map<Long, Int> = emptyMap(),
    /** Sound effects saved for single songs. */
    val effects: Map<Long, SongEffects> = emptyMap(),
    /** By list id, in display order. */
    val smartPlaylists: Map<String, BackupSmartPlaylist> = emptyMap(),
    val cues: Map<Long, BackupCue> = emptyMap(),
    val notes: Map<NoteKey, BackupNote> = emptyMap(),
    val lyricsOffsets: Map<Long, Long> = emptyMap(),
    val hiddenSongs: Set<Long> = emptySet(),
    /** Files the user said are podcasts (true) or songs (false). */
    val podcasts: Map<Long, Boolean> = emptyMap(),
    /** What the user said about the drops of a song. */
    val dropMarks: Map<Long, DropMarks> = emptyMap(),
    /** The listening diary. */
    val plays: Map<PlayKey, BackupPlay> = emptyMap(),
) {
    val isEmpty: Boolean get() = this == EMPTY

    val songIds: Set<Long>
        get() = LinkedHashSet<Long>().apply {
            addAll(ratings.keys); addAll(effects.keys); addAll(cues.keys); notes.keys.mapTo(this) { it.songId }
            addAll(lyricsOffsets.keys); addAll(hiddenSongs); addAll(podcasts.keys); addAll(dropMarks.keys)
            plays.keys.mapTo(this) { it.songId }
        }

    /** Re-keys every song through [newId]; data of songs without a new id is dropped. */
    fun remap(newId: (Long) -> Long?): BackupUserData {
        fun <V> bySong(m: Map<Long, V>): Map<Long, V> = m.rekey(newId)
        return copy(
            ratings = bySong(ratings),
            effects = bySong(effects),
            cues = bySong(cues),
            notes = notes.rekey { k -> newId(k.songId)?.let { k.copy(songId = it) } },
            lyricsOffsets = bySong(lyricsOffsets),
            hiddenSongs = hiddenSongs.mapNotNullTo(LinkedHashSet()) { newId(it) },
            podcasts = bySong(podcasts),
            dropMarks = bySong(dropMarks),
            plays = plays.rekey { k -> newId(k.songId)?.let { k.copy(songId = it) } },
        )
    }

    /** Drops or repairs values the app itself would never store (hand-edited files, untrusted peers). */
    fun sanitized(): BackupUserData = copy(
        ratings = ratings.filterValues { it in 1..SmartRules.MAX_RATING },
        effects = effects.mapValues { it.value.sanitized() },
        cues = cues.mapNotNull { (id, c) ->
            if (c.dismissed) id to c
            else CuePoints.clipOf(CueRange(c.startMs, c.endMs), durationMs = 0)?.let { id to BackupCue(it.startMs, it.endMs) }
        }.toMap(),
        notes = notes.mapNotNull { (k, n) ->
            (LinerNotes.check(n.text, n.positionMs, durationMs = 0) as? LinerNotes.Check.Ok)?.let { k to BackupNote(it.positionMs, it.text) }
        }.toMap(),
        lyricsOffsets = lyricsOffsets.filterValues { it != 0L },
        dropMarks = dropMarks.mapValues { it.value.sanitized() }.filterValues { !it.isEmpty },
    )

    /**
     * What to write on a device holding [current]. Nothing is ever removed.
     *
     * [lastReceived] null = a restore: the backup wins where both have a value. Otherwise a device sync, where
     * [lastReceived] is what the same sender sent before (empty the first time): only what the sender added or changed
     * since then is taken, and only where this device has no value of its own, so nothing set, edited or deleted here
     * is overwritten or comes back.
     */
    fun changesFor(current: BackupUserData, lastReceived: BackupUserData?): BackupUserData {
        fun <K, V> pick(incoming: Map<K, V>, mine: Map<K, V>, last: Map<K, V>?): Map<K, V> = incoming.filter { (k, v) ->
            val own = mine[k]
            when {
                own == v -> false
                last == null -> true
                v == last[k] -> false
                else -> own == null || own == last[k]
            }
        }
        val last = lastReceived
        return BackupUserData(
            ratings = pick(ratings, current.ratings, last?.ratings),
            effects = pick(effects, current.effects, last?.effects),
            smartPlaylists = pick(smartPlaylists, current.smartPlaylists, last?.smartPlaylists),
            cues = pick(cues, current.cues, last?.cues),
            notes = pick(notes, current.notes, last?.notes),
            lyricsOffsets = pick(lyricsOffsets, current.lyricsOffsets, last?.lyricsOffsets),
            hiddenSongs = hiddenSongs - current.hiddenSongs - last?.hiddenSongs.orEmpty(),
            podcasts = pick(podcasts, current.podcasts, last?.podcasts),
            dropMarks = pick(dropMarks, current.dropMarks, last?.dropMarks),
            plays = pick(plays, current.plays, last?.plays),
        )
    }

    companion object {
        private val EMPTY = BackupUserData()

        fun cueSource(cue: BackupCue): CueSource = if (cue.dismissed) CueSource.Dismissed else CueSource.User
    }
}

private fun <K, V> Map<K, V>.rekey(key: (K) -> K?): Map<K, V> {
    val out = LinkedHashMap<K, V>()
    for ((k, v) in this) key(k)?.let { out[it] = v }
    return out
}
