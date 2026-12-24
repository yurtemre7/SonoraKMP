package de.yurtemre.sonora.shared.lyrics

import de.yurtemre.sonora.shared.model.LyricLine
import de.yurtemre.sonora.shared.model.LyricWord
import de.yurtemre.sonora.shared.model.Lyrics
import kotlin.math.abs

/** LRC / plain lyrics parser (LIB-24, audit/data §8, FIX D-27 decimal fraction, FIX offset). */
object LyricsParser {
    private val stamp = Regex("""\[(\d+):(\d+)(?:\.(\d+))?\]""")
    private val offsetTag = Regex("""^\[offset:\s*([+-]?\d+)\s*\]""", RegexOption.IGNORE_CASE)
    /** Enhanced-LRC per-word stamps (`<00:12.50>`); kept as [LyricLine.words], lines still sync by their `[..]` stamp. */
    private val wordStamp = Regex("""<(\d+):(\d+)(?:\.(\d+))?>""")
    private val metaTag = Regex("""^\[(ti|ar|al|by|offset|re|ve|length):""", RegexOption.IGNORE_CASE)

    /** Sidecar candidates in lookup order: `<path-no-ext>.lrc`, then `.txt`; empty if no extension. */
    fun sidecarPaths(songPath: String): List<String> {
        val dot = songPath.lastIndexOf('.')
        val sep = maxOf(songPath.lastIndexOf('/'), songPath.lastIndexOf('\\'))
        if (dot <= sep) return emptyList()
        val base = songPath.substring(0, dot)
        return listOf("$base.lrc", "$base.txt")
    }

    /** Parses file content; null when nothing usable remains. */
    fun parse(content: String): Lyrics? {
        val lines = content.removePrefix("\uFEFF").lines().map { it.trim() }.filter { it.isNotEmpty() }
        var offsetMs = 0L
        lines.firstNotNullOfOrNull { offsetTag.find(it) }?.let { offsetMs = it.groupValues[1].toLongOrNull()?.takeIf { o -> abs(o) <= MAX_MS } ?: 0 }
        val timed = ArrayList<LyricLine>()
        var anyStamp = false
        for (line in lines) {
            val matches = stamp.findAll(line).toList()
            if (matches.isEmpty()) continue
            anyStamp = true
            val body = stamp.replace(line, "")
            val words = if (matches.size == 1) parseWords(body, offsetMs) else emptyList()
            val text = wordStamp.replace(body, "").trim()
            if (text.isEmpty()) continue
            for (m in matches) {
                val at = stampMs(m) ?: continue
                timed += LyricLine((at - offsetMs).coerceAtLeast(0), text, words)
            }
        }
        if (anyStamp) {
            if (timed.isEmpty()) return null
            return Lyrics(mergeSameTimestamp(timed.sortedBy { it.timeMs }), isSynchronized = true)
        }
        val plain = lines.filterNot { metaTag.containsMatchIn(it) }.map { LyricLine(0, it) }
        return if (plain.isEmpty()) null else Lyrics(plain, isSynchronized = false)
    }

    /** Groups bilingual/dual LRC lines sharing a timestamp: first line stays primary, later ones become [LyricLine.secondaryText]. */
    private fun mergeSameTimestamp(sorted: List<LyricLine>): List<LyricLine> {
        if (sorted.size < 2) return sorted
        val merged = ArrayList<LyricLine>(sorted.size)
        for (line in sorted) {
            val prev = merged.lastOrNull()
            if (prev != null && prev.timeMs == line.timeMs) {
                if (!prev.text.equals(line.text, ignoreCase = false)) {
                    val nextSecondary = if (prev.secondaryText.isNullOrEmpty()) line.text else "${prev.secondaryText}\n${line.text}"
                    merged[merged.lastIndex] = prev.copy(secondaryText = nextSecondary)
                }
            } else {
                merged += line
            }
        }
        return merged
    }

    /** The time of a [stamp] or [wordStamp]; null when it is no time a song can have (a broken or hostile file). */
    private fun stampMs(m: MatchResult): Long? {
        val (min, sec, frac) = m.destructured
        val minutes = min.toLongOrNull()?.takeIf { it <= MAX_MS / 60_000 } ?: return null
        val seconds = sec.toLongOrNull()?.takeIf { it <= MAX_MS / 1000 } ?: return null
        val fracMs = if (frac.isEmpty()) 0L else frac.take(3).padEnd(3, '0').toLong()
        return minutes * 60_000 + seconds * 1000 + fracMs
    }

    /** Far beyond any song, far below an overflow. */
    private const val MAX_MS = 1_000L * 3_600_000

    /**
     * Splits [body] (line text still holding `<mm:ss.xx>` stamps) into timed words; empty when the line has no
     * word stamps. Text before the first stamp joins it at the first stamp's time; blank segments are folded into
     * the previous word so the texts concatenate to the line text. Start times are forced non-decreasing.
     */
    private fun parseWords(body: String, offsetMs: Long): List<LyricWord> {
        val ms = wordStamp.findAll(body).toList()
        val at = ms.map { stampMs(it) ?: return emptyList() } // the line keeps its own time
        if (ms.isEmpty()) return emptyList()
        val raw = ArrayList<Pair<Long, String>>()
        fun t(i: Int) = (at[i] - offsetMs).coerceAtLeast(0)
        val lead = body.substring(0, ms[0].range.first)
        if (lead.isNotBlank()) raw += t(0) to lead
        for ((i, m) in ms.withIndex()) {
            val end = if (i + 1 < ms.size) ms[i + 1].range.first else body.length
            val seg = body.substring(m.range.last + 1, end)
            if (seg.isNotBlank()) raw += t(i) to seg
            else if (raw.isNotEmpty() && seg.isNotEmpty()) raw[raw.lastIndex] = raw.last().let { it.first to it.second + seg }
        }
        if (raw.isEmpty()) return emptyList()
        var prev = 0L
        val out = raw.mapIndexed { i, (start, seg) ->
            prev = maxOf(prev, start)
            val s = if (i == 0) seg.trimStart() else seg
            LyricWord(prev, if (i == raw.lastIndex) s.trimEnd() else s)
        }
        return out
    }
}
