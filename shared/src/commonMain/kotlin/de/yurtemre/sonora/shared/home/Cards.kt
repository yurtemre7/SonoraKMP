package de.yurtemre.sonora.shared.home

/** Which card stands where on the Cards home screen. Pure. */
object Cards {
    /** Takes a row of its own, however wide the screen is. */
    const val WHOLE_ROW = Int.MAX_VALUE

    /**
     * Puts [cards] into rows of [room] places without changing their order; [size] says how many places a card would like.
     * A row that is not full is stretched by the UI, so a card whose neighbour is missing becomes a wide one.
     */
    fun <T> rows(cards: List<T>, room: Int, size: (T) -> Int): List<List<T>> {
        val out = ArrayList<MutableList<T>>()
        var left = 0
        for (card in cards) {
            val places = size(card).coerceIn(1, room.coerceAtLeast(1))
            if (places > left) {
                out += mutableListOf(card)
                left = room - places
            } else {
                out.last() += card
                left -= places
            }
        }
        return out
    }

    /** Another order for each [day], the same all day long. The first card stays: it is what the user put on top. */
    fun <T> orderOfTheDay(cards: List<T>, day: Long, key: (T) -> String): List<T> =
        cards.take(1) + cards.drop(1).sortedBy { DayPick.hash(day, key(it)) }
}
