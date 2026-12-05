package de.yurtemre.sonora.shared.library.cue

import de.yurtemre.sonora.shared.model.Song

/**
 * Finds the library song a CUE sheet's FILE entry names. Only single-FILE sheets are matched (D-86).
 * Order: the FILE path next to the sheet, then the same name without extension in that folder (sheets
 * often say `.wav` for a `.flac`), then the sheet's own name without extension. Comparison ignores case and
 * the slash style; an ambiguous name matches nothing.
 */
class CueMatcher(songs: List<Song>) {
    private val byPath = HashMap<String, Song>()
    private val byDirAndStem = HashMap<String, MutableList<Song>>()

    init {
        for (s in songs) {
            val p = CueVirtualSongs.normalisePath(s.filePath)
            byPath[p] = s
            byDirAndStem.getOrPut(key(dirOf(p), stemOf(p))) { ArrayList() }.add(s)
        }
    }

    fun match(cuePath: String, sheet: CueSheet): Song? {
        if (!sheet.isSingleFile) return null
        val cue = CueVirtualSongs.normalisePath(cuePath)
        val dir = dirOf(cue)
        val file = sheet.files[0].name.replace('\\', '/').lowercase().trim()
        if (file.isNotEmpty()) {
            val full = resolve(dir, file)
            byPath[full]?.let { return it }
            unique(key(dirOf(full), stemOf(full)))?.let { return it }
        }
        return unique(key(dir, stemOf(cue)))
    }

    private fun unique(key: String): Song? = byDirAndStem[key]?.singleOrNull()

    private fun key(dir: String, stem: String) = "$dir\u0000$stem"

    private fun resolve(dir: String, relative: String): String {
        if (relative.startsWith("/")) return relative
        val parts = ArrayList<String>(dir.split('/').filter { it.isNotEmpty() })
        for (seg in relative.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts += seg
            }
        }
        return "/" + parts.joinToString("/")
    }

    private fun dirOf(p: String) = p.substringBeforeLast('/', "")
    private fun stemOf(p: String) = p.substringAfterLast('/').substringBeforeLast('.')
}
