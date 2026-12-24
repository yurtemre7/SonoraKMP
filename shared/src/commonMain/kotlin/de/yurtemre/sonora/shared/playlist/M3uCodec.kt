package de.yurtemre.sonora.shared.playlist

import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.text.composed

/** M3U export/import helpers (LIB-18, LIB-19, audit/data §4.3–4.4). */
object M3uCodec {
    private val illegal = Regex("""[\\/:*?"<>|]""")
    private val m3uExt = Regex("""\.m3u8?$""")

    /**
     * `#EXTM3U` + per song `#EXTINF:<floor sec>,<artist> - <title>` + path; `\n`-terminated. With [m3uDir] and
     * [musicRoot] set, paths are written by [entryPath] (relative when the file will live under the music root).
     */
    fun encode(songs: List<Song>, m3uDir: String? = null, musicRoot: String? = null): String = buildString {
        append("#EXTM3U\n")
        for (s in songs) {
            append("#EXTINF:").append(s.durationMs / 1000).append(',')
                .append(s.artist).append(" - ").append(s.title).append('\n')
            append(entryPath(s.filePath, m3uDir, musicRoot)).append('\n')
        }
    }

    /**
     * The path written for a song. Relative to [m3uDir] (with `../` where needed, `/` separators) when both [m3uDir]
     * and [musicRoot] are known, the playlist file lives under the music root and the song path is absolute;
     * otherwise [songPath] unchanged (absolute). Directory arguments may carry a trailing `/`.
     */
    fun entryPath(songPath: String, m3uDir: String?, musicRoot: String?): String {
        if (m3uDir == null || musicRoot == null) return songPath
        if (!songPath.startsWith("/") || !m3uDir.startsWith("/") || !musicRoot.startsWith("/")) return songPath
        if (!isUnder(m3uDir, musicRoot)) return songPath
        val dir = segments(m3uDir)
        val song = segments(songPath)
        var common = 0
        while (common < dir.size && common < song.size - 1 && dir[common] == song[common]) common++
        return (List(dir.size - common) { ".." } + song.drop(common)).joinToString("/")
    }

    /** True when [path] is [dir] itself or inside it (whole path segments, so `/Music2` is not under `/Music`). */
    internal fun isUnder(path: String, dir: String): Boolean {
        val d = segments(dir)
        val p = segments(path)
        return p.size >= d.size && d.indices.all { p[it] == d[it] }
    }

    private fun segments(path: String): List<String> = path.split('/').filter { it.isNotEmpty() && it != "." }

    /** An entry reduced to its meaningful tail: `\` as `/`, `.` dropped, leading `..` dropped, `a/../b` folded. */
    private fun relativeTail(path: String): List<String> {
        val out = ArrayList<String>()
        for (seg in path.replace('\\', '/').split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (out.isNotEmpty()) out.removeAt(out.lastIndex)
                else -> out += seg
            }
        }
        return out
    }

    /** Path lines: trimmed, non-empty, not starting with `#`. */
    fun decodePaths(content: String): List<String> =
        content.removePrefix("\uFEFF").lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

    /**
     * Exact path → else the song whose path ends with the longest matching folder tail of the entry (folders
     * disambiguate equal file names, including for absolute paths written on another device or OS) → else
     * case-insensitive equal (URL-decoded) file name, first in library order. Duplicates kept.
     * Letters written with separate marks (macOS) equal the composed ones.
     */
    fun match(paths: List<String>, library: List<Song>): List<Song> {
        val byPath = HashMap<String, Song>()
        val byName = HashMap<String, Song>()
        val allByName = HashMap<String, MutableList<Song>>()
        for (s in library) {
            byPath.getOrPut(composed(s.filePath)) { s }
            val name = composed(fileName(s.filePath)).lowercase()
            byName.getOrPut(name) { s }
            allByName.getOrPut(name) { ArrayList() } += s
        }
        return paths.mapNotNull { entry ->
            val p = composed(entry)
            byPath[p] ?: byFolderTail(p, allByName)
                ?: byName[composed(percentDecode(fileName(p))).lowercase()] ?: byName[fileName(p).lowercase()]
        }
    }

    private fun byFolderTail(entry: String, allByName: Map<String, List<Song>>): Song? {
        val tail = relativeTail(composed(percentDecode(entry))).map { it.lowercase() }
        if (tail.size < 2) return null
        val candidates = allByName[tail.last()] ?: return null
        val normalizedPaths = candidates.map { composed(it.filePath).replace('\\', '/').lowercase() }
        // Longest tail first, so a foreign absolute path (another device or OS) still matches on as many
        // trailing folders as the local library shares with it; at least folder + file name must match.
        for (start in 0..tail.size - 2) {
            val suffix = "/" + tail.drop(start).joinToString("/")
            val index = normalizedPaths.indexOfFirst { it.endsWith(suffix) }
            if (index >= 0) return candidates[index]
        }
        return null
    }

    fun sanitizeFileName(name: String): String = illegal.replace(name, "_")

    fun exportFileName(playlistName: String): String = sanitizeFileName(playlistName) + ".m3u"

    fun isM3uFile(fileName: String): Boolean = fileName.lowercase().let { it.endsWith(".m3u") || it.endsWith(".m3u8") }

    /** Playlist name = file name minus `\.m3u8?$`. */
    fun playlistNameFromFile(fileName: String): String = m3uExt.replace(fileName(fileName), "")

    internal fun fileName(path: String): String = path.substring(maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1)

    /** UTF-8 percent decoding; malformed input returned unchanged. */
    internal fun percentDecode(s: String): String {
        if ('%' !in s) return s
        val out = ArrayList<Byte>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16) ?: return s
                out += v.toByte(); i += 3
            } else if (c == '%') return s
            else { out.addAll(c.toString().encodeToByteArray().toList()); i++ }
        }
        return out.toByteArray().decodeToString()
    }
}
