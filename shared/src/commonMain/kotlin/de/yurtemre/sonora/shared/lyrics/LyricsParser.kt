package de.yurtemre.sonora.shared.lyrics

import de.yurtemre.sonora.shared.model.LyricLine
import de.yurtemre.sonora.shared.model.LyricWord
import de.yurtemre.sonora.shared.model.Lyrics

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
        lines.firstNotNullOfOrNull { offsetTag.find(it) }?.let { offsetMs = it.groupValues[1].toLong() }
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
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3]
                val t = (stampMs(min, sec, frac) - offsetMs).coerceAtLeast(0)
                timed += LyricLine(t, text, words)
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

    private fun stampMs(min: Long, sec: Long, frac: String): Long {
        val fracMs = if (frac.isEmpty()) 0L else frac.take(3).padEnd(3, '0').toLong()
        return min * 60_000 + sec * 1000 + fracMs
    }

    /**
     * Splits [body] (line text still holding `<mm:ss.xx>` stamps) into timed words; empty when the line has no
     * word stamps. Text before the first stamp joins it at the first stamp's time; blank segments are folded into
     * the previous word so the texts concatenate to the line text. Start times are forced non-decreasing.
     */
    private fun parseWords(body: String, offsetMs: Long): List<LyricWord> {
        val ms = wordStamp.findAll(body).toList()
        if (ms.isEmpty()) return emptyList()
        val raw = ArrayList<Pair<Long, String>>()
        fun t(m: MatchResult) = (stampMs(m.groupValues[1].toLong(), m.groupValues[2].toLong(), m.groupValues[3]) - offsetMs).coerceAtLeast(0)
        val lead = body.substring(0, ms[0].range.first)
        if (lead.isNotBlank()) raw += t(ms[0]) to lead
        for ((i, m) in ms.withIndex()) {
            val end = if (i + 1 < ms.size) ms[i + 1].range.first else body.length
            val seg = body.substring(m.range.last + 1, end)
            if (seg.isNotBlank()) raw += t(m) to seg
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
