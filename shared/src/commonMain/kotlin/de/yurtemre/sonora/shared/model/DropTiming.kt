package de.yurtemre.sonora.shared.model

/**
 * Where playback stands between the drops of a song (D-169). Only depends on the position, so it is right after a seek,
 * while paused and at any speed. Only real drops count: a *Drop?* is a question to the user, and a burst that comes at the
 * wrong place is worse than none.
 */
class DropTiming(moments: List<SongMoment>) {
    private val drops = moments.filter { it.kind == SongMoment.Kind.Drop }.map { it.positionMs }.sorted().toLongArray()

    /** 0 far from a drop, rising to 1 over the last [BUILD_UP_MS] before one. */
    fun buildUp(positionMs: Long): Float {
        val next = drops.firstOrNull { it > positionMs } ?: return 0f
        return (1f - (next - positionMs).toFloat() / BUILD_UP_MS).coerceIn(0f, 1f)
    }

    /** Time heard since the last drop at playback [speed], in ms; null when there was none within [BURST_MS]. */
    fun sinceDrop(positionMs: Long, speed: Float = 1f): Float? {
        val last = drops.lastOrNull { it <= positionMs } ?: return null
        return ((positionMs - last) / speed.coerceAtLeast(0.1f)).takeIf { it < BURST_MS }
    }

    companion object {
        /** In the song's own time: four bars at 120 BPM. */
        const val BUILD_UP_MS = 8_000L

        /** In real time. */
        const val BURST_MS = 1_800f
    }
}
