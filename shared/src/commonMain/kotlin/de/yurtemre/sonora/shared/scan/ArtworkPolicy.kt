package de.yurtemre.sonora.shared.scan

import kotlin.math.max

/** Where a cover can come from. */
enum class ArtSource { Embedded, FolderFile, MediaStore }

/**
 * Pure rules of the artwork pipeline (no Android types, unit-testable): which source wins, which folder
 * image counts as cover art, how big thumbnails and on-demand full-size covers may get and what keys them.
 */
object ArtworkPolicy {
    /** Longest side of a stored list thumbnail. */
    const val THUMB_SIZE = 512
    const val THUMB_QUALITY = 88

    /** Longest side an on-demand full-size cover is decoded at (bounds memory; ~16 MB as ARGB_8888). */
    const val FULL_MAX_SIDE = 2048

    /** Bounded size of the on-demand cover disk cache. */
    const val FULL_DISK_CACHE_BYTES = 200L * 1024 * 1024

    /**
     * Source order: the original embedded picture first, then a folder image, and the system's already
     * compressed MediaStore thumbnail only as the last resort.
     */
    val SOURCE_ORDER: List<ArtSource> = listOf(ArtSource.Embedded, ArtSource.FolderFile, ArtSource.MediaStore)

    /** The first source in [order] for which [load] yields a value, with that value; null when none does. */
    inline fun <T : Any> firstAvailable(order: List<ArtSource> = SOURCE_ORDER, load: (ArtSource) -> T?): Pair<ArtSource, T>? {
        for (source in order) {
            val value = load(source) ?: continue
            return source to value
        }
        return null
    }

    private val FOLDER_BASE_NAMES = listOf("folder", "cover", "front")
    private val FOLDER_EXTENSIONS = listOf("jpg", "jpeg", "png", "webp")

    /** True for `folder|cover|front` + `.jpg|.jpeg|.png|.webp`, case-insensitive. */
    fun isFolderArtName(name: String): Boolean = folderArtRank(name) != null

    private fun folderArtRank(name: String): Int? {
        val dot = name.lastIndexOf('.')
        if (dot <= 0) return null
        val base = FOLDER_BASE_NAMES.indexOf(name.substring(0, dot).lowercase())
        val ext = FOLDER_EXTENSIONS.indexOf(name.substring(dot + 1).lowercase())
        if (base < 0 || ext < 0) return null
        return base * FOLDER_EXTENSIONS.size + ext
    }

    /** The best folder-art file name among [names] (folder before cover before front, then jpg before png), or null. */
    fun pickFolderArt(names: Collection<String>): String? =
        names.mapNotNull { n -> folderArtRank(n)?.let { it to n } }.minByOrNull { it.first }?.second

    /** [width] x [height] scaled down so the longest side is at most [maxSide]; never scaled up. */
    fun fitWithin(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
        val longest = max(width, height)
        if (longest <= maxSide || longest <= 0) return width to height
        // Integer maths: no floating-point surprises like 511.99999 for an exact 512.
        return max(1, (width.toLong() * maxSide / longest).toInt()) to max(1, (height.toLong() * maxSide / longest).toInt())
    }

    /**
     * Largest power-of-two `inSampleSize` that still leaves both sides at or above [target] (1 when the
     * source is not at least twice as large), so the decoder never produces a bitmap below the target.
     */
    fun sampleSize(width: Int, height: Int, target: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= target && height / (sample * 2) >= target) sample *= 2
        return sample
    }

    private const val FULL_KEY_VERSION = 1

    /**
     * Cache key of a song's full-size cover: the file's path, modification time and size, so editing the
     * file (new embedded picture) yields a new key and the old entry just ages out of the caches.
     */
    fun fullKey(filePath: String, lastModifiedMs: Long?, fileSize: Long?): String =
        "fullart:v$FULL_KEY_VERSION:${lastModifiedMs ?: 0}:${fileSize ?: 0}:$filePath"

    /**
     * Coil cache key of a stored thumbnail: path plus modification time and size, so a thumbnail regenerated
     * in the background at the same path is not served from the old cache entry.
     */
    fun thumbKey(path: String, lastModifiedMs: Long, length: Long): String = "thumb:$lastModifiedMs:$length:$path"
}
