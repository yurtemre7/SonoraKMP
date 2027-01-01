package de.yurtemre.sonora.shared.model

/** A place in a song worth jumping to (D-167): [positionMs] is file time. */
data class SongMoment(val positionMs: Long, val kind: Kind) {
    /** [code] is what the database stores. */
    enum class Kind(val code: Char) {
        /** The music comes back, or steps up, at full strength. */
        Drop('d'),
        /** Much of the music goes away. */
        Break('b'),
        /** The music gets fuller without being at its strongest. */
        Rise('r'),
        /** It changes without getting much fuller or emptier. */
        Part('p'),
        /** Perhaps a drop, but not clearly: only the user can tell ([DropMarks]). */
        Maybe('q'),
        /** Where the intro ends. Never stored with the moments, like [Outro]: both come from the level over time (D-172). */
        Intro('i'),
        /** Where the outro begins. */
        Outro('o'),
    }

    companion object {
        fun encode(moments: List<SongMoment>): String = moments.joinToString(",") { "${it.kind.code}${it.positionMs}" }

        /** Skips what it does not know, so an older app can read what a newer one wrote. */
        fun decode(text: String): List<SongMoment> = text.split(',').mapNotNull { item ->
            val kind = Kind.entries.firstOrNull { it.code == item.firstOrNull() } ?: return@mapNotNull null
            item.drop(1).toLongOrNull()?.let { SongMoment(it, kind) }
        }
    }
}
