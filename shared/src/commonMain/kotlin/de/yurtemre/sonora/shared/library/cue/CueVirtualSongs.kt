package de.yurtemre.sonora.shared.library.cue

import de.yurtemre.sonora.shared.db.CueTrackEntity
import de.yurtemre.sonora.shared.model.Song

/** A CUE sheet the platform found next to the audio files; [text] is already decoded. */
data class FoundCue(val cuePath: String, val text: String)

/**
 * Pure rules for CUE sheet "virtual tracks" (roadmap rank 46, PR 5d): which library song a sheet describes, the stored
 * rows, the negative id space and the songs that replace the parent file in the library.
 */
object CueVirtualSongs {
    const val SOURCE_CUE = "cue"

    private val YEAR = Regex("""(\d{4})""")

    /**
     * Stable id of a virtual track, always negative so it can never meet a MediaStore/scanner id (those are positive).
     * 62 bits of an FNV-1a hash of the parent path and track number; the path is compared case-insensitively.
     */
    fun virtualId(parentPath: String, trackNo: Int): Long {
        var h = -3750763034362895579L // FNV-1a 64-bit offset basis
        for (c in "${normalisePath(parentPath)}#$trackNo") {
            h = (h xor c.code.toLong()) * 1099511628211L
        }
        return -((h and 0x3FFFFFFFFFFFFFFFL) + 1)
    }

    fun isVirtual(songId: Long): Boolean = songId < 0

    /**
     * How a backup names a virtual track: the parent's path plus the track number. Never a real path, so an app version
     * that does not know CUE tracks cannot take it for the whole file.
     */
    fun backupPath(parentPath: String, trackNo: Int): String = "$parentPath#$trackNo"

    /** Rows for every usable track of [sheet] in the file of [parent]; empty for multi-FILE sheets or unknown length. */
    fun rowsFor(parent: Song, cuePath: String, sheet: CueSheet): List<CueTrackEntity> {
        if (parent.durationMs <= 0 || !sheet.isSingleFile) return emptyList()
        val sheetYear = sheet.rem["DATE"]?.let(::yearOf)
        return sheet.toTracks(parent.durationMs).filter { it.endMs > it.startMs }.map { t ->
            CueTrackEntity(
                virtualId = virtualId(parent.filePath, t.no),
                filePath = parent.filePath,
                cuePath = cuePath,
                trackNo = t.no,
                title = t.title,
                artist = t.performer,
                album = sheet.title,
                albumArtist = sheet.performer,
                genre = t.track.genre ?: sheet.rem["GENRE"],
                year = t.track.date?.let(::yearOf) ?: sheetYear,
                startMs = t.startMs,
                // The last track runs to the end of the file; the file's length may be corrected later, so it is not stored.
                endMs = t.endMs.takeIf { it < parent.durationMs },
                source = SOURCE_CUE,
            )
        }
    }

    /**
     * Parses every found sheet, matches it to its audio file (see [CueMatcher]) and builds the rows. Sheets are
     * handled in path order and a file keeps the first sheet that describes it. Never throws.
     */
    fun index(found: List<FoundCue>, songs: List<Song>): List<CueTrackEntity> {
        if (found.isEmpty() || songs.isEmpty()) return emptyList()
        val matcher = CueMatcher(songs)
        val claimed = HashSet<String>()
        val out = ArrayList<CueTrackEntity>()
        for (f in found.sortedBy { it.cuePath }) {
            val sheet = CueParser.parse(f.text)
            val parent = matcher.match(f.cuePath, sheet) ?: continue
            if (parent.filePath in claimed) continue
            val rows = rowsFor(parent, f.cuePath, sheet)
            if (rows.isNotEmpty()) {
                claimed += parent.filePath
                out += rows
            }
        }
        return out.distinctBy { it.virtualId }
    }

    /**
     * [songs] with every parent file that has [rows] replaced by its virtual tracks, in track order at the parent's
     * position. Songs without rows, and rows whose parent is gone, are left alone. Virtual songs are not favorites
     * (the caller joins favorites by their own id).
     */
    fun apply(songs: List<Song>, rows: List<CueTrackEntity>): List<Song> {
        if (rows.isEmpty()) return songs
        val byPath = rows.groupBy { it.filePath }
        val out = ArrayList<Song>(songs.size + rows.size)
        for (s in songs) {
            val mine = byPath[s.filePath]
            if (mine == null) {
                out += s
            } else {
                val virtual = mine.sortedBy { it.trackNo }.mapNotNull { toSong(s, it) }
                if (virtual.isEmpty()) out += s else out += virtual
            }
        }
        return out
    }

    /** The virtual song of [row] inside [parent], or null when its range no longer fits the parent file. */
    fun toSong(parent: Song, row: CueTrackEntity): Song? {
        val end = (row.endMs ?: parent.durationMs).let { if (parent.durationMs > 0) minOf(it, parent.durationMs) else it }
        if (parent.durationMs > 0 && row.startMs >= parent.durationMs) return null
        if (end <= row.startMs) return null
        return parent.copy(
            id = row.virtualId,
            title = row.title?.takeIf { it.isNotBlank() } ?: "Track ${row.trackNo.toString().padStart(2, '0')}",
            artist = row.artist?.takeIf { it.isNotBlank() } ?: parent.artist,
            album = row.album?.takeIf { it.isNotBlank() } ?: parent.album,
            albumArtist = row.albumArtist?.takeIf { it.isNotBlank() } ?: parent.albumArtist,
            genre = row.genre ?: parent.genre,
            year = row.year ?: parent.year,
            trackNumber = row.trackNo,
            durationMs = end - row.startMs,
            durationVerified = true,
            // Tempo / energy describe the whole file, not this slice: a virtual track has none.
            analysis = de.yurtemre.sonora.shared.model.AnalysisInfo(),
            isFavorite = false,
            favoriteDateMs = null,
            // Always an explicit end so the clip length (the player's duration) is exact for the last track too.
            clipStartMs = row.startMs.takeIf { it > 0 },
            clipEndMs = end,
        )
    }

    /** Lower-case, forward slashes: SAF document ids and cue sheets disagree on both. */
    internal fun normalisePath(path: String): String = path.replace('\\', '/').lowercase()

    private fun yearOf(s: String): Int? = YEAR.find(s)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1000..2999 }
}
