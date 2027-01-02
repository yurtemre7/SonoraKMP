package de.yurtemre.sonora.shared.model

import kotlin.math.abs

/**
 * What the user said about the drops of a file (D-167), in file time: [drops] are drops, [notDrops] are none. It counts
 * more than what the analysis found, and stays when the file is analysed again. The same goes for where the intro ends
 * ([introEnd]) and the outro begins ([outroStart]) (D-172): null = nothing said, [NONE] = the song has none.
 */
data class DropMarks(
    val drops: List<Long> = emptyList(),
    val notDrops: List<Long> = emptyList(),
    val introEnd: Long? = null,
    val outroStart: Long? = null,
) {
    val isEmpty: Boolean get() = this == DropMarks()

    /** Whether there is something to show for a song that was not analysed. */
    val hasPlaces: Boolean get() = drops.isNotEmpty() || (introEnd ?: NONE) >= 0 || (outroStart ?: NONE) >= 0

    /** A drop at [positionMs] replaces one marked close by, so marking again moves it. */
    fun withDrop(positionMs: Long): DropMarks =
        copy(drops = (drops.awayFrom(positionMs) + positionMs).sorted().takeLast(MAX), notDrops = notDrops.awayFrom(positionMs))

    fun withoutDrop(positionMs: Long): DropMarks =
        copy(drops = drops.awayFrom(positionMs), notDrops = (notDrops.awayFrom(positionMs) + positionMs).sorted().takeLast(MAX))

    /** [positionMs] null: the song has none. */
    fun withIntroEnd(positionMs: Long?): DropMarks = copy(introEnd = positionMs ?: NONE)
    fun withOutroStart(positionMs: Long?): DropMarks = copy(outroStart = positionMs ?: NONE)

    /** [found] as the user corrected it. What is no drop is still a place where the music comes in. */
    fun applyTo(found: List<SongMoment>): List<SongMoment> {
        if (drops.isEmpty() && notDrops.isEmpty()) return found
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

    /**
     * [moments] with the end of the intro and the start of the outro: where the user put them, else as found. A found one
     * moves to the change it belongs to, which was placed more exactly, and stands for it, unless that is a drop.
     *
     * What leads straight into a drop is its build-up and no intro (D-173): a found intro that ends at a drop ends where
     * the build-up starts instead, at the first place before it where the music gets fuller, and without one there is none.
     */
    fun withEnds(moments: List<SongMoment>, foundIntroEnd: Long?, foundOutroStart: Long?): List<SongMoment> {
        var all = moments
        fun add(kind: SongMoment.Kind, said: Long?, found: Long?, step: SongMoment.Kind) {
            val at = (if (said != null) said.takeIf { it >= 0 } else found) ?: return
            val same = all.filter { near(it.positionMs, at) && (it.kind in DROPS || it.kind == step || it.kind == SongMoment.Kind.Part) }
                .minByOrNull { abs(it.positionMs - at) }
            if (same != null && same.kind !in DROPS) all = all - same
            all = all + SongMoment(if (said != null || same == null) at else same.positionMs, kind)
        }
        val drop = foundIntroEnd?.let { at -> moments.firstOrNull { it.kind in DROPS && near(it.positionMs, at) } }
        val intro = if (drop == null) foundIntroEnd
        else moments.firstOrNull { it.kind == SongMoment.Kind.Rise && it.positionMs < drop.positionMs }?.positionMs
        add(SongMoment.Kind.Intro, introEnd, intro, SongMoment.Kind.Rise)
        add(SongMoment.Kind.Outro, outroStart, foundOutroStart, SongMoment.Kind.Break)
        // At the same time the drop comes first: it is the one to name.
        return all.sortedWith(compareBy({ it.positionMs }, { it.kind !in DROPS }))
    }

    fun encode(): String =
        (drops.map { "d$it" } + notDrops.map { "x$it" } + listOfNotNull(introEnd?.let { "i$it" }, outroStart?.let { "o$it" })).joinToString(",")

    /** Values a hand-edited file or another device may bring. */
    fun sanitized(): DropMarks {
        fun ok(list: List<Long>) = list.filter { it >= 0 }.distinct().sorted().take(MAX)
        return DropMarks(ok(drops), ok(notDrops), introEnd?.takeIf { it >= NONE }, outroStart?.takeIf { it >= NONE })
    }

    companion object {
        /** Closer than this, two positions mean the same place; the analysis keeps its moments 12 s apart. */
        const val NEAR_MS = 6_000L
        /** The user says that the song has no intro, or no outro. */
        const val NONE = -1L
        private const val MAX = 100
        private val DROPS = setOf(SongMoment.Kind.Drop, SongMoment.Kind.Maybe)

        private fun near(a: Long, b: Long) = abs(a - b) < NEAR_MS
        private fun List<Long>.awayFrom(position: Long) = filterNot { near(it, position) }

        /** Skips what it does not know. */
        fun decode(text: String): DropMarks {
            fun of(code: Char) = text.split(',').filter { it.firstOrNull() == code }.mapNotNull { it.drop(1).toLongOrNull() }
            return DropMarks(of('d'), of('x'), of('i').lastOrNull(), of('o').lastOrNull())
        }
    }
}
