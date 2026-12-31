package de.yurtemre.sonora.shared.repo.impl

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import de.yurtemre.sonora.shared.db.SongStatsEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.devicesync.PlayLedger

/**
 * Removing duplicates (D-140): what the user attached to a deleted copy goes to the copy that stays.
 *
 * Favorite, rating, saved effects, cue points, marked drops and the choice of podcast or song are copied, unless the kept song has its own; the deleted
 * file's rows stay, so it has them again when it is restored. Plays, the diary, notes and playlist places exist only once,
 * so they move; a playlist that holds both copies keeps the one entry of the kept song.
 */
class KeptCopyData(private val db: SonoraDatabase, private val ledger: PlayLedgerStore) {
    /** What one [moveToKept] changed, for [moveBack]. */
    class Moved internal constructor(internal val songs: List<MovedSong>, internal val ledger: Pair<PlayLedger, PlayLedger>?)

    internal class MovedSong(
        val path: String,
        val id: Long,
        val keptPath: String,
        val keptId: Long,
        val favorite: Boolean,
        val rating: Boolean,
        val effects: Boolean,
        val cue: Boolean,
        val podcastChoice: Boolean,
        val dropMarks: Boolean,
        val notes: List<Long>,
        val plays: List<Long>,
        val playlists: List<String>,
        val stats: SongStatsEntity?,
        /** The kept song's last play before the counters were added up, and after. */
        val keptLastPlayed: Pair<Long?, Long?>,
        val firstPlayed: Boolean,
    )

    private val relink = db.relinkDao()
    private val stats = db.statsDao()

    /** [deletedToKept]: path of each deleted file to the path of the copy that stays. Call it while both are in the library. */
    suspend fun moveToKept(deletedToKept: Map<String, String>): Moved {
        val songs = tx {
            val idByPath = relink.songPaths().associate { it.filePath to it.id }
            deletedToKept.mapNotNull { (path, keptPath) ->
                val id = idByPath[path]
                val keptId = idByPath[keptPath]
                if (id == null || keptId == null || id == keptId) null else move(id, path, keptId, keptPath)
            }
        }
        var ledgers: Pair<PlayLedger, PlayLedger>? = null
        if (songs.isNotEmpty()) {
            ledger.update { old -> old.renamed(songs.associate { it.path to it.keptPath }).also { ledgers = old to it } }
        }
        return Moved(songs, ledgers)
    }

    /**
     * Undoes [moved] for the files that are back: [restored] is their path before to their path now. Plays made since then
     * stay with the kept song. A library sync has to follow; it finds the id each file has now.
     */
    suspend fun moveBack(moved: Moved, restored: Map<String, String>) {
        val songs = moved.songs.filter { it.path in restored }
        if (songs.isEmpty()) return
        tx {
            val idByPath = relink.songPaths().associate { it.filePath to it.id }
            // Backwards: a song that came second may have added to what the first one brought.
            for (song in songs.asReversed()) giveBack(song, restored.getValue(song.path), idByPath[song.keptPath] ?: song.keptId)
        }
        // Only when every song is back and no sync wrote to it meanwhile; a merged entry can't be taken apart.
        moved.ledger?.takeIf { songs.size == moved.songs.size }?.let { (before, after) -> ledger.update { if (it == after) before else it } }
    }

    private suspend fun move(id: Long, path: String, keptId: Long, keptPath: String): MovedSong {
        val favorites = db.favoritesDao()
        val favorite = favorites.getSong(id)?.takeUnless { favorites.isFavorite(keptId) }
        favorite?.let { favorites.upsertSongs(listOf(it.copy(songId = keptId, filePath = keptPath))) }
        val ratings = db.ratingDao().getAll().associateBy { it.songId }
        val rating = ratings[id]?.takeIf { keptId !in ratings }
        rating?.let { db.ratingDao().upsert(it.copy(songId = keptId, filePath = keptPath)) }
        val effects = db.songEffectsDao().get(id)?.takeIf { db.songEffectsDao().get(keptId) == null }
        effects?.let { db.songEffectsDao().upsert(it.copy(songId = keptId, filePath = keptPath)) }
        val cue = db.cueDao().get(id)?.takeIf { db.cueDao().get(keptId) == null }
        cue?.let { db.cueDao().upsert(it.copy(songId = keptId, filePath = keptPath)) }

        val choice = db.podcastChoiceDao().get(path)?.takeIf { db.podcastChoiceDao().get(keptPath) == null }
        choice?.let { db.podcastChoiceDao().upsert(it.copy(filePath = keptPath)) }

        val marks = db.dropMarksDao().get(path)?.takeIf { db.dropMarksDao().get(keptPath) == null }
        marks?.let { db.dropMarksDao().upsert(it.copy(filePath = keptPath)) }

        val notes = relink.linerNoteIds(id)
        notes.chunked(CHUNK).forEach { relink.assignLinerNotes(it, keptId, keptPath) }
        val plays = relink.playEventIds(id)
        plays.chunked(CHUNK).forEach { relink.assignPlayEvents(it, keptId) }
        val playlists = relink.playlistsToMove(id, keptId)
        playlists.chunked(CHUNK).forEach { relink.movePlaylistEntries(id, keptId, keptPath, it) }

        val counters = stats.getSongStats(id)
        val keptBefore = stats.getSongStats(keptId)?.lastPlayedAtMs
        val firstPlayed = relink.firstPlayedSong() == id
        stats.moveSongStats(mapOf(id to keptId)) // the first played song goes along when there are counters
        if (firstPlayed) relink.relinkFirstPlayedSong(id, keptId)
        stats.getSongStats(keptId)?.let { stats.upsertSongStats(listOf(it.copy(filePath = keptPath))) }
        return MovedSong(
            path, id, keptPath, keptId, favorite != null, rating != null, effects != null, cue != null, choice != null, marks != null, notes, plays, playlists,
            counters, keptBefore to stats.getSongStats(keptId)?.lastPlayedAtMs, firstPlayed,
        )
    }

    private suspend fun giveBack(m: MovedSong, path: String, keptId: Long) {
        if (m.favorite) db.favoritesDao().deleteSongs(listOf(keptId))
        if (m.rating) db.ratingDao().delete(keptId)
        if (m.effects) db.songEffectsDao().delete(keptId)
        if (m.cue) db.cueDao().delete(keptId)
        if (m.podcastChoice) db.podcastChoiceDao().delete(m.keptPath)
        if (m.dropMarks) db.dropMarksDao().delete(m.keptPath)
        m.notes.chunked(CHUNK).forEach { relink.assignLinerNotes(it, m.id, path) }
        m.plays.chunked(CHUNK).forEach { relink.assignPlayEvents(it, m.id) }
        m.playlists.chunked(CHUNK).forEach { relink.movePlaylistEntries(keptId, m.id, path, it) }
        if (m.stats != null) {
            stats.getSongStats(keptId)?.let { now ->
                val (before, after) = m.keptLastPlayed
                val rest = (now - m.stats).copy(lastPlayedAtMs = if (now.lastPlayedAtMs == after) before else now.lastPlayedAtMs)
                if (rest == SongStatsEntity(keptId, rest.filePath)) stats.deleteSongStats(listOf(keptId))
                else stats.upsertSongStats(listOf(rest))
            }
            stats.upsertSongStats(listOf(m.stats.copy(filePath = path)))
        }
        if (m.firstPlayed) relink.relinkFirstPlayedSong(keptId, m.id)
    }

    private suspend fun <T> tx(block: suspend () -> T): T = db.useWriterConnection { c -> c.immediateTransaction { block() } }

    private companion object {
        const val CHUNK = 500

        operator fun SongStatsEntity.minus(o: SongStatsEntity): SongStatsEntity {
            fun less(a: Int, b: Int) = (a - b).coerceAtLeast(0)
            return copy(
                plays = less(plays, o.plays), skips = less(skips, o.skips), restarts = less(restarts, o.restarts),
                playsMorning = less(playsMorning, o.playsMorning), playsAfternoon = less(playsAfternoon, o.playsAfternoon),
                playsEvening = less(playsEvening, o.playsEvening), playsNight = less(playsNight, o.playsNight),
            )
        }
    }
}
