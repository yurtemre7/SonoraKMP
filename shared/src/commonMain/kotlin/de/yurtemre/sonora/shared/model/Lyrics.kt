package de.yurtemre.sonora.shared.model

/** Parsed lyrics (LIB-24, audit/data lyrics section). */
data class Lyrics(val lines: List<LyricLine>, val isSynchronized: Boolean)

/**
 * One lyric line. [words] is non-empty only for enhanced LRC (`<mm:ss.xx>` stamps); their [LyricWord.text]
 * values concatenate to exactly [text]. Empty means line-level sync only. [secondaryText] holds an optional
 * same-timestamp translation / secondary line from bilingual LRC files.
 */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val secondaryText: String? = null,
)

/** A word (or syllable) starting at [startMs]; [text] keeps its trailing space so segments concatenate to the line. */
data class LyricWord(val startMs: Long, val text: String)
