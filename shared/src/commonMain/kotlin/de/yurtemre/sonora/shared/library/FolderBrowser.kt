package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song

/**
 * Folder tree derived from the library's song paths (UI-39). Pure: needs no storage permission, only the paths the
 * scan already stored. A folder path is absolute and normalized (`/` separators, no trailing slash); the empty
 * string is the filesystem root.
 */
object FolderBrowser {

    /** A direct subfolder with everything below it counted. */
    data class FolderEntry(val path: String, val name: String, val songCount: Int, val totalDurationMs: Long)

    /** One level of the tree: subfolders (A to Z) and the songs that sit directly in [path]. */
    data class Listing(val path: String, val folders: List<FolderEntry>, val songs: List<Song>)

    data class Crumb(val name: String, val path: String)

    /** Backslashes to slashes, duplicate and trailing slashes removed, leading slash kept. */
    fun normalize(path: String): String {
        val parts = path.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        return if (parts.isEmpty()) "" else "/" + parts.joinToString("/")
    }

    /** Folder that holds the file at [filePath] (normalized); empty when it sits in the root. */
    fun parentOf(filePath: String): String = normalize(filePath).substringBeforeLast('/', "")

    /** Last segment of [path]; `/` for the filesystem root. */
    fun nameOf(path: String): String = normalize(path).substringAfterLast('/').ifEmpty { "/" }

    /** Deepest folder that contains every song, so browsing starts where the music is, not at `/storage/emulated/0`. */
    fun commonRoot(songs: List<Song>): String {
        var common: List<String>? = null
        for (song in songs) {
            val dir = parentOf(song.filePath).split('/').filter { it.isNotEmpty() }
            val c = common
            common = if (c == null) dir else c.zip(dir).takeWhile { (a, b) -> a == b }.map { it.first }
            if (common.isEmpty()) break
        }
        return common.orEmpty().let { if (it.isEmpty()) "" else "/" + it.joinToString("/") }
    }

    /** True when [path] is [folder] or lies below it. */
    fun isInside(path: String, folder: String): Boolean {
        val p = normalize(path)
        val f = normalize(folder)
        return f.isEmpty() || p == f || p.startsWith("$f/")
    }

    /** Subfolders and direct songs of [folderPath]. Songs follow disc, track, then file name. */
    fun listing(songs: List<Song>, folderPath: String): Listing {
        val folder = normalize(folderPath)
        val prefix = "$folder/"
        val counts = LinkedHashMap<String, IntArray>()
        val durations = HashMap<String, Long>()
        val direct = ArrayList<Song>()
        for (song in songs) {
            val file = normalize(song.filePath)
            if (!file.startsWith(prefix)) continue
            val rest = file.substring(prefix.length)
            val slash = rest.indexOf('/')
            if (slash < 0) {
                direct += song
            } else {
                val name = rest.substring(0, slash)
                counts.getOrPut(name) { IntArray(1) }[0]++
                durations[name] = (durations[name] ?: 0L) + song.durationMs
            }
        }
        val folders = counts.map { (name, n) -> FolderEntry("$prefix$name", name, n[0], durations[name] ?: 0L) }
            .sortedWith(compareBy<FolderEntry> { it.name.lowercase() }.thenBy { it.name })
        return Listing(folder, folders, sortSongs(direct))
    }

    /** Every song in [folderPath] and below, in folder order (a folder's own songs, then each subfolder). */
    fun songsUnder(songs: List<Song>, folderPath: String): List<Song> {
        val folder = normalize(folderPath)
        val inside = songs.filter { isInside(parentOf(it.filePath), folder) }
        return inside.sortedWith(
            compareBy<Song> { parentOf(it.filePath).lowercase() }
                .thenBy { it.discNumber ?: 0 }.thenBy { it.trackNumber ?: 0 }
                .thenBy { nameOf(it.filePath).lowercase() },
        )
    }

    /** Path from [root] down to [folderPath]; a folder outside [root] gives just the root crumb. */
    fun breadcrumbs(root: String, folderPath: String): List<Crumb> {
        val r = normalize(root)
        val f = normalize(folderPath)
        val crumbs = mutableListOf(Crumb(nameOf(r), r))
        if (f.isEmpty() || f == r || !isInside(f, r)) return crumbs
        var current = r
        for (segment in f.substring(r.length).split('/').filter { it.isNotEmpty() }) {
            current = "$current/$segment"
            crumbs += Crumb(segment, current)
        }
        return crumbs
    }

    private fun sortSongs(songs: List<Song>): List<Song> = songs.sortedWith(
        compareBy<Song> { it.discNumber ?: 0 }.thenBy { it.trackNumber ?: 0 }.thenBy { nameOf(it.filePath).lowercase() },
    )
}
