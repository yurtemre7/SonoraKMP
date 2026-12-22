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
}
