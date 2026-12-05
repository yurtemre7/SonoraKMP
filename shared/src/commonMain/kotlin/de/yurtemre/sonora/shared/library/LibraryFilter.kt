package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song

/**
 * What a scan leaves out of the library: whole folders, tracks shorter than [minDurationMs], and (when
 * [honourNomedia]) every file at or below a directory that holds a `.nomedia` file. Pure, so both scanners and
 * the unit tests share one set of rules. A song with an unknown duration (`<= 0`) is never dropped for being short.
 */
data class LibraryFilter(
    val excludedFolders: List<String> = emptyList(),
    val minDurationMs: Long = 0,
    val honourNomedia: Boolean = true,
) {
    private val excluded: List<String> = excludedFolders.map(::normalize).filter { it.isNotEmpty() }

    fun inExcludedFolder(path: String): Boolean {
        if (excluded.isEmpty()) return false
        val p = normalize(path)
        return excluded.any { p == it || p.startsWith("$it/") }
    }

    fun tooShort(durationMs: Long): Boolean = minDurationMs > 0 && durationMs > 0 && durationMs < minDurationMs

    /**
     * [path] sits at or below a directory of [noMediaDirs] (directories holding a `.nomedia` file). The [root] the
     * user picked as library, and everything above it, is ignored: that folder is theirs to scan.
     */
    fun hiddenByNomedia(path: String, noMediaDirs: Set<String>, root: String? = null): Boolean {
        if (!honourNomedia || noMediaDirs.isEmpty()) return false
        val dirs = noMediaDirs.mapTo(HashSet()) { normalize(it) }
        val rootKey = root?.let(::normalize)?.takeIf { it.isNotEmpty() }
        var dir = normalize(path).substringBeforeLast('/', "")
        while (dir.isNotEmpty()) {
            if (rootKey != null && (dir == rootKey || !dir.startsWith("$rootKey/"))) return false
            if (dir in dirs) return true
            dir = dir.substringBeforeLast('/', "")
        }
        return false
    }

    /** Folder, length and `.nomedia` rules for one file. */
    fun accepts(path: String, durationMs: Long, noMediaDirs: Set<String> = emptySet(), root: String? = null): Boolean =
        !inExcludedFolder(path) && !tooShort(durationMs) && !hiddenByNomedia(path, noMediaDirs, root)

    fun apply(songs: List<Song>, noMediaDirs: Set<String> = emptySet(), root: String? = null): List<Song> =
        songs.filter { accepts(it.filePath, it.durationMs, noMediaDirs, root) }

    companion object {
        /** No rule at all (the `.nomedia` switch is off too). */
        val None = LibraryFilter(honourNomedia = false)

        /**
         * One spelling per file: backslashes to slashes, no trailing slash, lower case, and the storage aliases
         * (`/sdcard`, `/storage/self/primary`) folded onto `/storage/emulated/0`.
         */
        fun normalize(path: String): String {
            val p = path.replace('\\', '/').trimEnd('/').lowercase()
            return when {
                p == "/sdcard" -> "/storage/emulated/0"
                p.startsWith("/sdcard/") -> "/storage/emulated/0" + p.removePrefix("/sdcard")
                p == "/storage/self/primary" -> "/storage/emulated/0"
                p.startsWith("/storage/self/primary/") -> "/storage/emulated/0" + p.removePrefix("/storage/self/primary")
                else -> p
            }
        }
    }
}
