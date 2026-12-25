package de.yurtemre.sonora.shared.home

/**
 * The places of the Jukebox home screen. A place is a letter and a number; its index never depends on how many are
 * shown, so B2 stays B2 when the user switches between ten and twenty.
 */
object Jukebox {
    const val LETTERS = "ABCDE"
    const val NUMBERS = 4
    const val PLACES = 20
    private const val SEPARATOR = '\u001E'

    /** The places shown, letter by letter. */
    fun places(twenty: Boolean): List<Int> = (0 until PLACES).filter { twenty || it % NUMBERS < NUMBERS / 2 }

    fun numbers(twenty: Boolean): Int = if (twenty) NUMBERS else NUMBERS / 2

    fun code(place: Int): String = "${LETTERS[place / NUMBERS]}${place % NUMBERS + 1}"

    /** [numbers] counts from 0, like [letter]. */
    fun place(letter: Int, number: Int): Int = letter * NUMBERS + number

    /**
     * Puts something into every place of [shown]. What the user or an earlier call put there stays, so a code keeps its
     * music; a place that is empty or whose music left the library gets the next of [candidates] not in the box yet.
     * Null where there is nothing left to put. Places that are not shown are kept as they are.
     */
    fun stock(saved: List<String?>, shown: List<Int>, exists: (String) -> Boolean, candidates: Sequence<String>): List<String?> {
        val out = MutableList(PLACES) { saved.getOrNull(it)?.takeIf(exists) }
        val used = out.filterNotNullTo(HashSet())
        val next = candidates.filter { used.add(it) }.iterator()
        for (p in shown) if (out[p] == null && next.hasNext()) out[p] = next.next()
        return out
    }

    /** What an unattended box holds: the most played albums, then the rest of the library. */
    fun candidates(records: List<ShelfRecord>): Sequence<String> = records.filter { it.isKnown }
        .sortedWith(compareByDescending<ShelfRecord> { it.plays }.thenByDescending { it.album.songs.size }.thenBy { it.key }).asSequence().map { it.key }

    fun parse(raw: String?): List<String?> =
        if (raw.isNullOrEmpty()) emptyList() else raw.split(SEPARATOR).take(PLACES).map { it.ifEmpty { null } }

    fun serialize(places: List<String?>): String = places.joinToString(SEPARATOR.toString()) { it.orEmpty() }
}
