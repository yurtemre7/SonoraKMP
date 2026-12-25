package de.yurtemre.sonora.shared.home

import de.yurtemre.sonora.shared.library.DustOff
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot

/**
 * The sentence on the Page home screen that asks for music: "Play me [something calm] from [the 1990s] that
 * [I forgot about]". Each bracket is a word the user picks; the songs that fit all three are played.
 */
object WordMix {
    enum class Mood(val key: String) { Anything("any"), Calm("calm"), Lively("lively"), Short("short"), Long("long") }
    enum class Memory(val key: String) { Own("own"), Loved("loved"), Forgotten("forgotten"), Unheard("unheard"), Often("often") }

    /** [decade] is its first year (1990), null for any year. */
    data class Choice(val mood: Mood = Mood.Anything, val decade: Int? = null, val memory: Memory = Memory.Own) {
        fun serialize(): String = "${mood.key},${decade ?: ""},${memory.key}"

        companion object {
            fun parse(raw: String?): Choice? {
                val p = raw?.split(',')?.takeIf { it.size == 3 } ?: return null
                return Choice(
                    Mood.entries.firstOrNull { it.key == p[0] } ?: return null,
                    p[1].toIntOrNull(),
                    Memory.entries.firstOrNull { it.key == p[2] } ?: return null,
                )
            }
        }
    }

    /** A word on offer and how many songs would fit if it were picked now, the other two words staying as they are. */
    data class Option<T>(val value: T, val songs: Int)

    data class Result(
        val choice: Choice, val songs: List<Song>,
        val moods: List<Option<Mood>>, val decades: List<Option<Int?>>, val memories: List<Option<Memory>>,
    )

    const val SHORT_MS = 3 * 60_000L
    const val LONG_MS = 6 * 60_000L
    /** Too few analysed songs say nothing about what is calm in this library. */
    const val MIN_ANALYSED = 12
    /** A default word has to find at least this many songs. */
    const val MIN_DEFAULT = 5
    private const val OFTEN_PLAYS = 5
    private val YEARS = 1900..2100

    /** The library sorted into the words once; [result] then answers for any choice. */
    class Index(songs: List<Song>, stats: StatsSnapshot, favoriteIds: Set<Long>, nowMs: Long) {
        private class Entry(val song: Song, val moods: Int, val decade: Int?, val memories: Int)

        private val entries: List<Entry>
        private val decades: List<Int>

        init {
            // Calm and lively are the lower and upper third of this library, so both always mean something in it.
            val energies = songs.mapNotNull { s -> s.analysis.energy.takeIf { s.analysis.isDone } }.sorted()
            val enough = energies.size >= MIN_ANALYSED && energies.first() < energies.last()
            val calm = if (enough) energies[energies.size / 3] else -1.0
            val lively = if (enough) energies[energies.size * 2 / 3] else 2.0
            entries = songs.map { s ->
                val energy = s.analysis.energy.takeIf { s.analysis.isDone }
                val st = stats.songs[s.id]
                val last = st?.lastPlayedAtMs
                val plays = st?.plays ?: 0
                val loved = s.id in favoriteIds
                Entry(
                    s,
                    bits(
                        Mood.Anything to true, Mood.Calm to (energy != null && energy <= calm), Mood.Lively to (energy != null && energy >= lively),
                        Mood.Short to (s.durationMs in 1 until SHORT_MS), Mood.Long to (s.durationMs >= LONG_MS),
                    ),
                    s.year?.takeIf { it in YEARS }?.let { it / 10 * 10 },
                    bits(
                        Memory.Own to true, Memory.Loved to loved,
                        Memory.Forgotten to (last != null && nowMs - last >= DustOff.DORMANT_MS),
                        Memory.Unheard to (last == null && plays == 0), Memory.Often to (plays >= OFTEN_PLAYS),
                    ),
                )
            }
            decades = entries.mapNotNullTo(HashSet()) { it.decade }.sorted()
        }

        private fun bits(vararg flags: Pair<Enum<*>, Boolean>): Int = flags.fold(0) { acc, (e, on) -> if (on) acc or (1 shl e.ordinal) else acc }
        private fun Entry.fits(m: Mood) = moods and (1 shl m.ordinal) != 0
        private fun Entry.fits(m: Memory) = memories and (1 shl m.ordinal) != 0
        private fun Entry.fits(decade: Int?) = decade == null || this.decade == decade

        /** Something forgotten if there is any, else loved, else unheard, else anything. */
        val default: Choice by lazy {
            Choice(memory = listOf(Memory.Forgotten, Memory.Loved, Memory.Unheard).firstOrNull { m -> entries.count { it.fits(m) } >= MIN_DEFAULT } ?: Memory.Own)
        }

        /** [wanted] null = [default]. A decade that left the library reads as any year. */
        fun result(wanted: Choice?): Result {
            val c = (wanted ?: default).let { if (it.decade != null && it.decade !in decades) it.copy(decade = null) else it }
            val moods = IntArray(Mood.entries.size)
            val memories = IntArray(Memory.entries.size)
            val perDecade = HashMap<Int?, Int>()
            val songs = ArrayList<Song>()
            for (e in entries) {
                val mood = e.fits(c.mood)
                val decade = e.fits(c.decade)
                val memory = e.fits(c.memory)
                if (mood && decade && memory) songs += e.song
                if (decade && memory) for (m in Mood.entries) if (e.fits(m)) moods[m.ordinal]++
                if (mood && decade) for (m in Memory.entries) if (e.fits(m)) memories[m.ordinal]++
                if (mood && memory) {
                    perDecade[null] = (perDecade[null] ?: 0) + 1
                    if (e.decade != null) perDecade[e.decade] = (perDecade[e.decade] ?: 0) + 1
                }
            }
            // A word the library knows nothing about is left out, unless it is the one picked.
            return Result(
                c, songs,
                Mood.entries.filter { m -> m == c.mood || entries.any { it.fits(m) } }.map { Option(it, moods[it.ordinal]) },
                (listOf<Int?>(null) + decades).map { Option(it, perDecade[it] ?: 0) },
                Memory.entries.filter { m -> m == c.memory || entries.any { it.fits(m) } }.map { Option(it, memories[it.ordinal]) },
            )
        }
    }
}
