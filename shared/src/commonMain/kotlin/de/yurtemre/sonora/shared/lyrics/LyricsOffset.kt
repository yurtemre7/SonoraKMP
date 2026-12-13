package de.yurtemre.sonora.shared.lyrics

import kotlin.math.abs

/** Pure per-song lyrics sync offset helpers (`filePath -> offsetMs`, positive = lyrics appear earlier). */
object LyricsOffset {
    const val MIN_OFFSET_MS: Long = -30_000L
    const val MAX_OFFSET_MS: Long = 30_000L
    const val STEP_SMALL_MS: Long = 100L
    const val STEP_LARGE_MS: Long = 500L
    const val MAX_ENTRIES: Int = 500

    fun clamp(offsetMs: Long): Long = offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)

    /** Applies [offsetMs] to live playback [positionMs] for lyric line matching. */
    fun adjustedPosition(positionMs: Long, offsetMs: Long): Long = (positionMs + offsetMs).coerceAtLeast(0L)

    /** Converts a tapped lyric line's [lineTimeMs] back to the player seek position. */
    fun seekPositionForLine(lineTimeMs: Long, offsetMs: Long): Long = (lineTimeMs - offsetMs).coerceAtLeast(0L)

    fun formatTenths(offsetMs: Long): String {
        val tenths = (offsetMs / 100L).toInt()
        val sign = when {
            tenths > 0 -> "+"
            tenths < 0 -> "−"
            else -> ""
        }
        val whole = abs(tenths) / 10
        val frac = abs(tenths) % 10
        return "$sign$whole.$frac"
    }

    fun parseMap(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Long>()
        for (line in raw.lines()) {
            val idx = line.lastIndexOf('\t')
            if (idx <= 0) continue
            val path = line.substring(0, idx)
            val ms = line.substring(idx + 1).toLongOrNull() ?: continue
            if (ms != 0L) out[path] = clamp(ms)
        }
        return out
    }

    fun serializeMap(map: Map<String, Long>): String =
        map.entries
            .filter { it.value != 0L }
            .toList()
            .takeLast(MAX_ENTRIES)
            .joinToString("\n") { (k, v) -> "${k.replace('\t', ' ').replace('\n', ' ')}\t${clamp(v)}" }
}
