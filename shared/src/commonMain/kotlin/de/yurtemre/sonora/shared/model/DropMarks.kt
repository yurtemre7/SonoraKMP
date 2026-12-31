package de.yurtemre.sonora.shared.model

import kotlin.math.abs

/**
 * What the user said about the drops of a file (D-167), in file time: [drops] are drops, [notDrops] are none. It counts
 * more than what the analysis found, and stays when the file is analysed again.
 */
data class DropMarks(val drops: List<Long> = emptyList(), val notDrops: List<Long> = emptyList()) {
    val isEmpty: Boolean get() = drops.isEmpty() && notDrops.isEmpty()

    /** A drop at [positionMs] replaces one marked close by, so marking again moves it. */
    fun withDrop(positionMs: Long): DropMarks =
        DropMarks((drops.awayFrom(positionMs) + positionMs).sorted().takeLast(MAX), notDrops.awayFrom(positionMs))

    fun withoutDrop(positionMs: Long): DropMarks =
        DropMarks(drops.awayFrom(positionMs), (notDrops.awayFrom(positionMs) + positionMs).sorted().takeLast(MAX))

    /** [found] as the user corrected it. What is no drop is still a place where the music comes in. */
    fun applyTo(found: List<SongMoment>): List<SongMoment> {
        if (isEmpty) return found
        val kept = found.filter { m -> drops.none { near(it, m.positionMs) } }.map { m ->
            val no = when (m.kind) {
                SongMoment.Kind.Drop -> notDrops.any { near(it, m.positionMs) }
                SongMoment.Kind.Maybe -> drops.isNotEmpty() || notDrops.any { near(it, m.positionMs) }
                else -> false
            }
            if (no) m.copy(kind = SongMoment.Kind.Rise) else m
        }
        return (kept + drops.map { SongMoment(it, SongMoment.Kind.Drop) }).sortedBy { it.positionMs }
    }

    fun encode(): String = (drops.map { "d$it" } + notDrops.map { "x$it" }).joinToString(",")

    /** Values a hand-edited file or another device may bring. */
    fun sanitized(): DropMarks {
        fun ok(list: List<Long>) = list.filter { it >= 0 }.distinct().sorted().take(MAX)
        return DropMarks(ok(drops), ok(notDrops))
    }

    companion object {
        /** Closer than this, two positions mean the same place; the analysis keeps its moments 12 s apart. */
        const val NEAR_MS = 6_000L
        private const val MAX = 100

        private fun near(a: Long, b: Long) = abs(a - b) < NEAR_MS
        private fun List<Long>.awayFrom(position: Long) = filterNot { near(it, position) }

        /** Skips what it does not know. */
        fun decode(text: String): DropMarks {
            fun of(code: Char) = text.split(',').filter { it.firstOrNull() == code }.mapNotNull { it.drop(1).toLongOrNull() }
            return DropMarks(of('d'), of('x'))
        }
    }
}
