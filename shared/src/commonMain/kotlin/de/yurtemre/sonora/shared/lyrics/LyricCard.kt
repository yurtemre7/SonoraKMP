package de.yurtemre.sonora.shared.lyrics

import de.yurtemre.sonora.shared.model.LyricLine

/**
 * What a shared lyric card shows (ROADMAP row 24). Always exactly one line: copyright is the reason a whole lyric
 * is never shared, so everything here enforces "one line, short". [creditLrclib] puts the LRCLIB credit in the footer.
 */
data class LyricCardContent(
    val title: String,
    val artist: String,
    val line: String,
    val creditLrclib: Boolean,
)

object LyricCard {
    const val MAX_LINE_CHARS = 140
    const val FILE_PREFIX = "lyric-card-"
    const val FILE_SUFFIX = ".png"

    /** Narrowest FileProvider scope: a subfolder of the existing `cacheDir/share/` entry. */
    const val CACHE_SUBDIR = "share/lyric-cards"

    /**
     * The card for line [index] of [lines], or null when [index] is out of range or the line is blank. A line that
     * itself spans several rows (an embedded newline) is cut to its first non-blank row; the result is whitespace
     * collapsed and capped at [MAX_LINE_CHARS] characters with an ellipsis.
     */
    fun contentFor(lines: List<LyricLine>, index: Int, title: String, artist: String, fromLrclib: Boolean): LyricCardContent? {
        val raw = lines.getOrNull(index)?.text ?: return null
        val line = singleLine(raw)
        if (line.isEmpty()) return null
        return LyricCardContent(title.trim(), artist.trim(), line, fromLrclib)
    }

    /** First non-blank row of [text], inner whitespace collapsed, capped to [MAX_LINE_CHARS]. */
    fun singleLine(text: String): String {
        val first = text.split('\n', '\r').map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return ""
        val collapsed = first.split(' ', '\t').filter { it.isNotEmpty() }.joinToString(" ")
        if (collapsed.length <= MAX_LINE_CHARS) return collapsed
        return collapsed.take(MAX_LINE_CHARS - 1).trimEnd() + "…"
    }

    /**
     * `lyric-card-<slug>-<seconds>.png`: ASCII letters and digits of the title only (a card never encodes the lyric
     * in its name), at most 32 slug characters, so it is safe on any file system and in a share sheet.
     */
    fun fileName(title: String, timeMs: Long): String {
        val slug = buildString {
            for (c in title.lowercase()) {
                if (c in 'a'..'z' || c in '0'..'9') append(c) else if (isNotEmpty() && last() != '-') append('-')
            }
        }.trim('-').take(32).trim('-').ifEmpty { "song" }
        return "$FILE_PREFIX$slug-${(timeMs / 1000).coerceAtLeast(0)}$FILE_SUFFIX"
    }

    /** True for a file this feature wrote (and so may delete). */
    fun isCardFile(name: String): Boolean = name.startsWith(FILE_PREFIX) && name.endsWith(FILE_SUFFIX)

    /** Names in the card cache folder to delete before writing the next card: every earlier card, never anything else. */
    fun staleFiles(existing: List<String>): List<String> = existing.filter(::isCardFile)
}
