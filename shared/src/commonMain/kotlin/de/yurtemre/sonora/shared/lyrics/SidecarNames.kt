package de.yurtemre.sonora.shared.lyrics

/**
 * LIB-24 sidecar lookup over one folder's file names, ignoring letter case: `Song.LRC` or `song.Lrc` belong to
 * `Song.mp3` also on a case-sensitive file system (SD cards, some SAF providers). Built once per folder from a listing
 * the caller already has, so a lookup costs no IO. Pure and never throws.
 *
 * Order: `<base>.lrc` before `<base>.txt` (any case); within one of them the exact spelling wins, else the smallest
 * name (stable across listings).
 */
class SidecarNames(names: Iterable<String>) {
    private val byLower: Map<String, List<String>> = names
        .filter { isSidecarName(it) }
        .groupBy { it.lowercase() }

    /** The sidecar file name for [audioFileName] (a name, not a path), or null. */
    fun pick(audioFileName: String): String? {
        if (byLower.isEmpty()) return null
        val dot = audioFileName.lastIndexOf('.')
        if (dot <= 0) return null
        val base = audioFileName.substring(0, dot)
        for (ext in EXTENSIONS) {
            val wanted = "$base.$ext"
            val found = byLower[wanted.lowercase()] ?: continue
            return if (wanted in found) wanted else found.min()
        }
        return null
    }

    companion object {
        private val EXTENSIONS = listOf("lrc", "txt")

        /** True for a `.lrc` / `.txt` file name in any letter case. */
        fun isSidecarName(name: String): Boolean {
            val dot = name.lastIndexOf('.')
            return dot > 0 && name.substring(dot + 1).lowercase() in EXTENSIONS
        }
    }
}
