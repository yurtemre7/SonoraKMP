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
        if (isNormalized(path)) return path
        val parts = path.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        return if (parts.isEmpty()) "" else "/" + parts.joinToString("/")
    }

    /** Stored paths nearly always are, and every folder shown normalizes the path of every song. */
    private fun isNormalized(path: String): Boolean {
        if (path.isEmpty()) return true
        if (path[0] != '/' || path.last() == '/') return false
        for (i in path.indices) if (path[i] == '\\' || (path[i] == '/' && path[i + 1] == '/')) return false
        return true
    }

    /** Folder that holds the file at [filePath] (normalized); empty when it sits in the root. */
    fun parentOf(filePath: String): String = normalize(filePath).substringBeforeLast('/', "")

    /** Last segment of [path]; `/` for the filesystem root. */
    fun nameOf(path: String): String = normalize(path).substringAfterLast('/').ifEmpty { "/" }

    /** Deepest folder that contains every song, so browsing starts where the music is, not at `/storage/emulated/0`. */
    fun commonRoot(songs: List<Song>): String {
        var common = parentOf(songs.firstOrNull()?.filePath ?: return "")
        for (song in songs) {
            val file = normalize(song.filePath)
            while (common.isNotEmpty() && !file.startsWith("$common/")) common = common.substringBeforeLast('/', "")
            if (common.isEmpty()) break
        }
        return common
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
        val folderKeys = HashMap<String, String>()
        val inside = ArrayList<SortEntry>()
        for (song in songs) {
            val file = normalize(song.filePath)
            if (folder.isNotEmpty() && !file.startsWith("$folder/")) continue
            val parent = file.substringBeforeLast('/', "")
            inside += SortEntry(song, folderKeys.getOrPut(parent) { parent.lowercase() }, file.substringAfterLast('/').lowercase())
        }
        return inside.sortedWith(compareBy<SortEntry> { it.folder }.then(inFolderOrder)).map { it.song }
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

    /** A song with its sort keys, worked out once per song instead of once per comparison. */
    private class SortEntry(val song: Song, val folder: String, val fileName: String)

    private val inFolderOrder =
        compareBy<SortEntry> { it.song.discNumber ?: 0 }.thenBy { it.song.trackNumber ?: 0 }.thenBy { it.fileName }

    private fun sortSongs(songs: List<Song>): List<Song> =
        songs.map { SortEntry(it, "", nameOf(it.filePath).lowercase()) }.sortedWith(inFolderOrder).map { it.song }
}
