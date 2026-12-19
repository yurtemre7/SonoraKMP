package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.library.LibraryFilter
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

    /**
     * The one list of folder-art names (LIB-06), used by the directory scan, the MediaStore folder-cover pass, the
     * full-size cover loader, device sync and the file actions' shared-cover rule (`Sidecars`). Priority: base name
     * first (`folder` > `cover` > `front` > `album` > `albumart` > `albumartsmall`), then extension (`jpg` / `jpeg` >
     * `png` > `webp`). `folder` leads so the in-app *Save as folder.jpg* (`FolderCover`) wins and existing covers stay
     * what they were; Windows Media Player's `AlbumArt` / `AlbumArtSmall` come last (often small). Matching ignores
     * letter case (`Folder.JPG`, `COVER.png`).
     */
    val FOLDER_ART_BASE_NAMES: List<String> = listOf("folder", "cover", "front", "album", "albumart", "albumartsmall")
    val FOLDER_ART_EXTENSIONS: List<String> = listOf("jpg", "jpeg", "png", "webp")

    /** True for a [FOLDER_ART_BASE_NAMES] name + a [FOLDER_ART_EXTENSIONS] extension, case-insensitive. */
    fun isFolderArtName(name: String): Boolean = folderArtRank(name) != null

    /** Lower is better; null when [name] is not a folder-art name. */
    fun folderArtRank(name: String): Int? {
        val dot = name.lastIndexOf('.')
        if (dot <= 0) return null
        val base = FOLDER_ART_BASE_NAMES.indexOf(name.substring(0, dot).lowercase())
        val ext = FOLDER_ART_EXTENSIONS.indexOf(name.substring(dot + 1).lowercase())
        if (base < 0 || ext < 0) return null
        return base * FOLDER_ART_EXTENSIONS.size + ext
    }

    /** The best folder-art file name among [names] (see [FOLDER_ART_BASE_NAMES] for the order), or null. Ties keep the first. */
    fun pickFolderArt(names: Collection<String>): String? {
        var best: String? = null
        var bestRank = Int.MAX_VALUE
        for (n in names) {
            val r = folderArtRank(n) ?: continue
            if (r < bestRank) { best = n; bestRank = r }
        }
        return best
    }

    /** `Disc 2`, `CD1`, `disk-3`, `CD 2 - Live`, `Bonus`, `Bonus tracks`, `Extras`, `Side A`: a part of the album above it. */
    private val ALBUM_PART = Regex(
        """^(?:(?:disc|disk|cd)\s*[-_.]?\s*\d+(?:\W.*)?|bonus(?:\s+(?:tracks?|disc|cd))?|extras?|side\s*[-_]?\s*[ab12])$""",
        RegexOption.IGNORE_CASE,
    )

    /** True when the folder [name] is a disc or extras folder of the album in its parent (see [folderArtFor]). */
    fun isAlbumPartFolder(name: String): Boolean = ALBUM_PART.matches(name.trim())

    /**
     * Which folder image a song in [dir] takes (paths with `/`): the best image in [dir] itself always wins. Only when
     * [dir] has none, its parent's image is used, when the parent lies inside the library [root] (not the root itself,
     * which holds many unrelated albums; compared with [LibraryFilter.normalize]: letter case and `/sdcard` aliases
     * ignored) and either
     * - [dir] is a disc or extras folder of the album above it ([isAlbumPartFolder]: `Album/CD2`, `Album/Bonus`), or
     * - the parent looks like an artist folder: it holds no audio files of its own ([hasAudio] false), only album
     *   folders and art. So an album never takes a sibling's cover through a folder with songs.
     * [artIn] returns the chosen art path of a folder (or null); [root] null means no root limit.
     */
    fun folderArtFor(dir: String, root: String?, artIn: (String) -> String?, hasAudio: (String) -> Boolean): String? {
        artIn(dir)?.let { return it }
        val parent = dir.substringBeforeLast('/', "")
        if (parent.isEmpty()) return null
        if (root != null) {
            val r = LibraryFilter.normalize(root)
            val p = LibraryFilter.normalize(parent)
            if (p == r || !p.startsWith("$r/")) return null
        }
        if (!isAlbumPartFolder(dir.substringAfterLast('/')) && hasAudio(parent)) return null
        return artIn(parent)
    }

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

    /** True when a MediaStore row's `_data` column names [filePath] (so the row's id may be used for this song). */
    fun isSameFile(dataColumn: String?, filePath: String): Boolean =
        !dataColumn.isNullOrEmpty() && dataColumn == filePath
}
