package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song

/**
 * Ranks duplicate copies of a track so the highest-quality file is kept by default and lower-quality copies are
 * pre-selected for deletion.
 */
object DuplicatePicker {
    // The one lossless-format set for the app: SearchFilters delegates here so the duplicate picker and the
    // Lossless search chip can never disagree about a format.
    private val losslessFormats =
        setOf("flac", "alac", "wav", "aiff", "aif", "aifc", "pcm", "ape", "wv", "dsf", "dff")

    /** True when [format] is a lossless audio format (case-insensitive). */
    fun isLossless(format: String?): Boolean {
        val normalized = format?.trim()?.trimStart('.')?.lowercase().orEmpty()
        return normalized in losslessFormats
    }

    /** Explicit [Song.format] when present, falling back to the filename extension. */
    private fun effectiveFormat(song: Song): String? =
        song.format?.takeIf { it.isNotBlank() }
            ?: song.filePath.substringAfterLast('/', song.filePath)
                .substringAfterLast('.', "")
                .takeIf { it.isNotBlank() }

    /** Normalises MediaStore bps (e.g. 320_000) and tag kbps (e.g. 320) to a common bps scale. */
    private fun normalizedBitrateBps(bitrate: Int?): Int {
        val b = bitrate ?: return 0
        if (b <= 0) return 0
        return if (b < 10_000) b * 1000 else b
    }

    private val bestFirstComparator: Comparator<Song> =
        compareByDescending<Song> { isLossless(effectiveFormat(it)) }
            .thenByDescending { normalizedBitrateBps(it.bitrate) }
            .thenByDescending { it.sampleRate ?: 0 }
            .thenByDescending { it.fileSize ?: 0L }
            .thenBy { it.filePath }

    /** Orders [songs] from highest quality to lowest quality, with [Song.filePath] ascending as a stable tie-breaker. */
    fun sortedBestFirst(songs: List<Song>): List<Song> = songs.sortedWith(bestFirstComparator)

    /** The copy recommended to keep, or null when [songs] is empty. */
    fun recommendedKeep(songs: List<Song>): Song? = sortedBestFirst(songs).firstOrNull()

    /** Song IDs pre-selected for deletion: all copies except [recommendedKeep], or empty if fewer than 2 copies. */
    fun defaultDeleteIds(songs: List<Song>): Set<Long> {
        if (songs.size < 2) return emptySet()
        val keepId = recommendedKeep(songs)?.id ?: return emptySet()
        return songs.mapNotNullTo(LinkedHashSet()) { song -> song.id.takeIf { it != keepId } }
    }

    /** Bulk pre-selection across duplicate [groups]: every group's lower-quality copies. */
    fun bulkDefaultDeleteIds(groups: List<List<Song>>): Set<Long> =
        groups.flatMapTo(LinkedHashSet()) { defaultDeleteIds(it) }

    /** For each copy in [deleteIds], the best copy of its group that stays; copies of a group that goes entirely are left out. */
    fun keptCopies(groups: List<List<Song>>, deleteIds: Set<Long>): Map<Song, Song> = buildMap {
        for (group in groups) {
            val (deleted, staying) = group.partition { it.id in deleteIds }
            val kept = recommendedKeep(staying) ?: continue
            for (song in deleted) if (song !in this) put(song, kept)
        }
    }

    /**
     * True when [songId] is the only copy of its group not selected for deletion, so selecting it would
     * leave nothing kept. Bulk selection keeps at least one copy of every group.
     */
    fun isLastKeptCopy(group: List<Song>, selectedIds: Set<Long>, songId: Long): Boolean =
        songId !in selectedIds && group.any { it.id == songId } &&
            group.all { it.id == songId || it.id in selectedIds }

    /**
     * Toggles [songId] in a bulk [selectedIds] selection over duplicate [groups]. Unchecking always works;
     * checking is refused (selection returned unchanged) when it would select every copy of a group, and
     * for ids that belong to no group.
     */
    fun toggleBulkSelection(groups: List<List<Song>>, selectedIds: Set<Long>, songId: Long): Set<Long> {
        if (songId in selectedIds) return selectedIds - songId
        val group = groups.firstOrNull { g -> g.any { it.id == songId } } ?: return selectedIds
        if (isLastKeptCopy(group, selectedIds, songId)) return selectedIds
        return selectedIds + songId
    }
}
