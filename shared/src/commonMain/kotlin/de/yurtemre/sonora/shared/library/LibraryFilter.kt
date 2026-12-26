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

    fun inExcludedFolder(path: String): Boolean = inExcludedFolderNormalized(normalize(path))

    private fun inExcludedFolderNormalized(p: String): Boolean =
        excluded.isNotEmpty() && excluded.any { p == it || p.startsWith("$it/") }

    fun tooShort(durationMs: Long): Boolean = minDurationMs > 0 && durationMs > 0 && durationMs < minDurationMs

    /**
     * [path] sits at or below a directory of [noMediaDirs] (directories holding a `.nomedia` file). The [root] the
     * user picked as library, and everything above it, is ignored: that folder is theirs to scan.
     *
     * One-shot convenience: checking many paths against the same [noMediaDirs] should go through [prepare], which
     * normalizes the set once instead of on every call.
     */
    fun hiddenByNomedia(path: String, noMediaDirs: Set<String>, root: String? = null): Boolean =
        prepare(noMediaDirs, root).hiddenByNomedia(path)

    /** Folder, length and `.nomedia` rules for one file. See [prepare] for checking a whole scan. */
    fun accepts(path: String, durationMs: Long, noMediaDirs: Set<String> = emptySet(), root: String? = null): Boolean =
        prepare(noMediaDirs, root).accepts(path, durationMs)

    fun apply(songs: List<Song>, noMediaDirs: Set<String> = emptySet(), root: String? = null): List<Song> {
        val check = prepare(noMediaDirs, root)
        return songs.filter { check.accepts(it.filePath, it.durationMs) }
    }

    /**
     * This filter bound to one scan's [noMediaDirs] and [root], normalized once up front. Checking every song of a
     * scan through the one-shot calls rebuilt the normalized `.nomedia` set per song — quadratic in library size
     * times `.nomedia` count. A [Prepared] is immutable after construction, so one instance is safe to share
     * across threads.
     */
    fun prepare(noMediaDirs: Set<String> = emptySet(), root: String? = null): Prepared = Prepared(noMediaDirs, root)

    inner class Prepared(noMediaDirs: Set<String>, root: String?) {
        private val dirs: Set<String> =
            if (honourNomedia) noMediaDirs.mapTo(HashSet()) { normalize(it) } else emptySet()
        private val rootKey: String? = root?.let(::normalize)?.takeIf { it.isNotEmpty() }

        fun inExcludedFolder(path: String): Boolean = inExcludedFolderNormalized(normalize(path))

        /** [path] sits at or below a `.nomedia` directory (the library root and above it never count). */
        fun hiddenByNomedia(path: String): Boolean = hiddenByNomediaNormalized(normalize(path))

        private fun hiddenByNomediaNormalized(path: String): Boolean {
            if (dirs.isEmpty()) return false
            var dir = path.substringBeforeLast('/', "")
            while (dir.isNotEmpty()) {
                if (rootKey != null && (dir == rootKey || !dir.startsWith("$rootKey/"))) return false
                if (dir in dirs) return true
                dir = dir.substringBeforeLast('/', "")
            }
            return false
        }

        /** The path-only rules (excluded folder or `.nomedia` tree), normalizing [path] once for both. */
        fun dropsPath(path: String): Boolean {
            val p = normalize(path)
            return isPutAside(p) || inExcludedFolderNormalized(p) || hiddenByNomediaNormalized(p)
        }

        /** Folder, length and `.nomedia` rules for one file, normalizing [path] once. */
        fun accepts(path: String, durationMs: Long): Boolean {
            val p = normalize(path)
            return !isPutAside(p) && !inExcludedFolderNormalized(p) && !tooShort(durationMs) && !hiddenByNomediaNormalized(p)
        }
    }

    companion object {
        /** No rule at all (the `.nomedia` switch is off too). */
        val None = LibraryFilter(honourNomedia = false)

        /**
         * Android's own names for files that are no music right now, whatever the rules say: moved to the trash by another
         * app (`.trashed-<time>-Song.opus`, in the same folder) or still being written (`.pending-<time>-Song.opus`).
         */
        private fun isPutAside(normalizedPath: String): Boolean =
            normalizedPath.substringAfterLast('/').let { it.startsWith(".trashed-") || it.startsWith(".pending-") }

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
