package de.yurtemre.sonora.shared.home

import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.model.AlbumRef
import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.HomeShelf
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.PlayEventRecord
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.stats.PlayEndReason
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeLogicTest {
    private val minute = 60_000L
    private val day = 24 * 60 * minute
    private val now = 1_800_000_000_000L

    /** [n] songs of 4 minutes; ids are firstId, firstId + 1, ... */
    private fun album(name: String, firstId: Long, n: Int, edit: (Song) -> Song = { it }) = (0 until n).map {
        edit(Song(firstId + it, "$name $it", "Artist", name, 4 * minute, "/m/${firstId + it}.mp3", trackNumber = it + 1, dateAddedMs = firstId))
    }

    private fun event(songId: Long, at: Long, playedMs: Long = 4 * minute, reason: PlayEndReason = PlayEndReason.Completed) =
        PlayEventRecord(at, songId, at, at + playedMs, playedMs, playedMs, reason.code)

    // ---- bookmarks ----

    private val six = AlbumGrouper.build(album("Six", 1, 6) + album("Other", 100, 6))
    private val key = six.first { it.name == "Six" }.key()
    private fun mark(vararg events: PlayEventRecord) = Bookmarks.find(events.toList(), six)[key]

    @Test fun remembersTheSongAndTheTimeAnAlbumWasLeftAt() {
        val m = mark(event(1, 0), event(2, 4 * minute), event(3, 8 * minute, playedMs = 2 * minute, reason = PlayEndReason.Seeked))
        assertEquals(2 to 2 * minute, m?.let { it.trackIndex to it.positionMs })
    }

    @Test fun goesOnWithTheNextSongWhenTheLastOneWasHeard() {
        assertEquals(2 to 0L, mark(event(1, 0), event(2, 4 * minute))?.let { it.trackIndex to it.positionMs })
    }

    @Test fun anAlbumHeardToTheEndHasNoBookmark() =
        assertNull(mark(*(1L..6L).map { event(it, it * 4 * minute) }.toTypedArray()))

    @Test fun shuffledOrSingleSongsAreNoBookmark() {
        assertNull(mark(event(5, 0), event(1, 4 * minute), event(6, 8 * minute)))
        assertNull(mark(event(2, 0)))
        assertNull(mark(event(1, 0), event(100, 4 * minute), event(2, 8 * minute)))
    }

    @Test fun goingOnAnotherDayMovesTheBookmark() {
        assertEquals(3, mark(event(1, 0), event(2, 4 * minute), event(3, day))?.trackIndex)
        // One song played in between, on its own, does not lose the place.
        assertEquals(2, mark(event(1, 0), event(2, 4 * minute), event(100, day), event(6, 2 * day, 10_000, PlayEndReason.Skipped))?.trackIndex)
    }

    // ---- shelves ----

    @Test fun albumsStandOnTheShelvesTheyBelongTo() {
        val songs = album("Recent", 1, 3) + album("Loved long ago", 10, 3) + album("Never", 20, 3) + album("", 30, 2)
        val stats = StatsSnapshot(
            mapOf(1L to SongStats(plays = 1, lastPlayedAtMs = now - day), 10L to SongStats(plays = 6, lastPlayedAtMs = now - 100 * day)),
        )
        val records = Shelves.records(AlbumGrouper.build(songs), stats, emptyMap())
        val shelves = Shelves.sort(records, emptySet(), listOf(AlbumRef("never", "artist"), AlbumRef("gone", "x")), now, 1)
        fun names(s: HomeShelf) = shelves[s]?.map { it.album.name }
        assertEquals(listOf("Recent", "Loved long ago"), names(HomeShelf.GoOn))
        assertEquals(listOf("Loved long ago"), names(HomeShelf.Forgotten))
        assertEquals(listOf("Never"), names(HomeShelf.Unheard))
        assertEquals(listOf("Never"), names(HomeShelf.Handpicked))
        assertEquals(listOf("Never", "Loved long ago", "Recent", AlbumGrouper.UNKNOWN_ALBUM), names(HomeShelf.NewHere))
        assertEquals(3, names(HomeShelf.Colours)?.size)
    }

    @Test fun emptyShelvesAreLeftOut() {
        assertEquals(emptyMap(), Shelves.sort(emptyList(), emptySet(), emptyList(), now, 1))
        val one = Shelves.sort(Shelves.records(AlbumGrouper.build(album("A", 1, 2)), StatsSnapshot(), emptyMap()), emptySet(), emptyList(), now, 1)
        assertEquals(setOf(HomeShelf.NewHere, HomeShelf.Unheard, HomeShelf.Colours), one.keys)
    }

    @Test fun aDayPickStaysForTheDayAndPrefersHeavyItems() {
        val items = (1..50).map { "Album $it" }
        assertEquals(DayPick.of(items, 7, { it }), DayPick.of(items.reversed(), 7, { it }))
        assertTrue((1L..30L).map { DayPick.of(items, it, { s -> s }) }.toSet().size > 10)
        val heavy = (1L..3000L).count { DayPick.of(listOf("a", "b"), it, { s -> s }, { s -> if (s == "a") 3 else 1 }) == "a" }
        assertTrue(heavy in 2100..2400, "$heavy")
        assertNull(DayPick.of(emptyList<String>(), 1, { it }))
    }

    // ---- words ----

    private val wordSongs = (1L..30L).map {
        Song(
            it, "S$it", "A", "B", if (it <= 3) 2 * minute else 4 * minute, "/$it.mp3", year = if (it % 2 == 0L) 1994 else 2011,
            analysis = AnalysisInfo(energy = it / 30.0, state = AnalysisInfo.STATE_DONE),
        )
    }
    private val wordStats = StatsSnapshot((1L..10L).associateWith { SongStats(plays = 1, lastPlayedAtMs = now - 200 * day) })
    private val words = WordMix.Index(wordSongs, wordStats, setOf(30L), now)

    @Test fun allThreeWordsNarrowTheSongs() {
        val r = words.result(WordMix.Choice(WordMix.Mood.Calm, 1990, WordMix.Memory.Forgotten))
        assertEquals(listOf(2L, 4L, 6L, 8L, 10L), r.songs.map { it.id })
        assertEquals(5, r.moods.first { it.value == WordMix.Mood.Calm }.songs)
        assertEquals(1, r.moods.first { it.value == WordMix.Mood.Short }.songs)
        assertEquals(listOf(null, 1990, 2010), r.decades.map { it.value })
        // Every count is what picking the word would give.
        r.memories.forEach { assertEquals(it.songs, words.result(r.choice.copy(memory = it.value)).songs.size) }
        r.decades.forEach { assertEquals(it.songs, words.result(r.choice.copy(decade = it.value)).songs.size) }
    }

    @Test fun wordsTheLibraryKnowsNothingAboutAreNotOffered() {
        val r = WordMix.Index(wordSongs.map { it.copy(analysis = AnalysisInfo(), year = null) }, StatsSnapshot(), emptySet(), now).result(null)
        assertEquals(listOf(WordMix.Mood.Anything, WordMix.Mood.Short), r.moods.map { it.value })
        assertEquals(listOf<Int?>(null), r.decades.map { it.value })
        assertEquals(listOf(WordMix.Memory.Own, WordMix.Memory.Unheard), r.memories.map { it.value })
        assertEquals(WordMix.Memory.Unheard, r.choice.memory)
    }

    @Test fun aDecadeThatIsGoneMeansAnyYearAndChoicesAreStored() {
        assertNull(words.result(WordMix.Choice(decade = 1960)).choice.decade)
        val c = WordMix.Choice(WordMix.Mood.Long, null, WordMix.Memory.Often)
        assertEquals(c, WordMix.Choice.parse(c.serialize()))
        assertNull(WordMix.Choice.parse("calm,1990"))
    }

    // ---- facts ----

    @Test fun findsTheOneSongLeft() {
        val songs = album("Nearly", 1, 6) + album("Half", 20, 6)
        val stats = StatsSnapshot(((1L..5L) + (20L..22L)).associateWith { SongStats(plays = 1, lastPlayedAtMs = now) })
        val records = Shelves.records(AlbumGrouper.build(songs), stats, emptyMap())
        assertEquals(6L, PageFacts.oneLeft(records, stats, 3)?.song?.id)
        // The same song was heard on another record.
        val twice = Shelves.records(AlbumGrouper.build(songs + songs[5].copy(id = 99, album = "Best of")), stats, emptyMap())
        val heard = stats.copy(songs = stats.songs + (99L to SongStats(plays = 1)))
        assertNull(PageFacts.oneLeft(twice, heard, 3))
    }

    @Test fun addsUpTheWeek() {
        val zone = TimeZone.UTC
        val today = LocalDate(2027, 1, 15)
        val at = 1_800_000_000_000L // 2027-01-15 08:00 UTC
        val w = assertNotNull(PageFacts.week(listOf(event(1, at), event(1, at - day), event(2, at - day), event(3, at - 9 * day)), today, zone))
        assertEquals(12 * minute, w.totalMs)
        assertEquals(LocalDate(2027, 1, 14), w.busiest)
        assertEquals(today, w.days.last())
        assertNull(PageFacts.week(listOf(event(1, at)), today, zone))
    }

    @Test fun theRecordOfTheDayIsNeverMissingWhileThereIsMusic() {
        assertNull(PageFacts.recordOfTheDay(emptyList(), now, 1))
        val loose = Shelves.records(AlbumGrouper.build(album("", 1, 2)), StatsSnapshot(), emptyMap())
        assertNotNull(PageFacts.recordOfTheDay(loose, now, 1))
        val many = Shelves.records(AlbumGrouper.build((1..40).flatMap { album("Album $it", it * 100L, 3) }), StatsSnapshot(), emptyMap())
        assertNotEquals(1, (1L..5L).map { PageFacts.recordOfTheDay(many, now, it)?.key }.toSet().size)
    }

    @Test fun namesTheAlbumHeardMostOnADay() {
        val records = Shelves.records(six, StatsSnapshot(), emptyMap())
        val events = listOf(event(1, 0), event(100, 4 * minute), event(101, 8 * minute), event(777, 12 * minute))
        assertEquals("Other", PageFacts.mostHeard(events, records)?.album?.name)
        assertNull(PageFacts.mostHeard(events.take(2), records))
    }

    // ---- the day ----

    private val utc = TimeZone.UTC
    private val records = six.map { ShelfRecord(it, null, 0, if (it.name == "Six") 5 else 9, null, null) }
    private fun blocks(vararg events: PlayEventRecord) = DayLog.blocks(events.toList(), records, utc)
    private fun List<DayBlock>.told() = map { (it.record?.album?.name ?: "mix") to it.songs.map(Song::id) }

    @Test fun anAlbumInARowIsOneBlockAndSingleSongsAreAMix() {
        val day1 = blocks(
            event(1, 0), event(2, 4 * minute), event(3, 8 * minute), event(3, 12 * minute),
            event(100, 16 * minute), event(5, 20 * minute), event(101, 24 * minute),
        ).values.single()
        assertEquals(listOf("Six" to listOf(1L, 2L, 3L), "mix" to listOf(100L, 5L, 101L)), day1.told())
        assertEquals(16 * minute, day1.first().playedMs)
    }

    @Test fun aLongBreakStartsANewBlockAndANewDayItsOwnList() {
        val b = blocks(event(1, 0), event(2, 4 * minute), event(3, 8 * minute), event(4, 5 * 60 * minute), event(5, day))
        assertEquals(listOf(listOf(1L, 2L, 3L), listOf(4L)), b.getValue(LocalDate(1970, 1, 1)).map { x -> x.songs.map { it.id } })
        assertEquals(listOf("Six" to listOf(5L)), b.getValue(LocalDate(1970, 1, 2)).told())
    }

    @Test fun skippedAndDeletedSongsAreNotInTheDay() =
        assertTrue(blocks(event(1, 0, playedMs = 10_000, reason = PlayEndReason.Skipped), event(999, minute)).isEmpty())

    // ---- the jukebox ----

    @Test fun aCodeKeepsItsMeaningWhenThereAreTwentyPlaces() {
        assertEquals(listOf("A1", "A2", "B1", "B2", "C1", "C2", "D1", "D2", "E1", "E2"), Jukebox.places(twenty = false).map(Jukebox::code))
        assertEquals((0 until 20).toList(), Jukebox.places(twenty = true))
        assertEquals("B2", Jukebox.code(Jukebox.place(1, 1)))
    }

    @Test fun theJukeboxFillsOnlyWhatIsEmptyOrGone() {
        val saved = listOf("a", "gone", null, null, "b")
        val stock = Jukebox.stock(saved, Jukebox.places(false), { it != "gone" }, sequenceOf("b", "a", "c", "d", "e"))
        assertEquals(listOf("a", "c", null, null, "b", "d"), stock.take(6))
        // Nothing is in it twice, and running out of music leaves places empty.
        assertEquals(listOf("a", "b", "c", "d", "e"), stock.filterNotNull().sorted())
        assertEquals(stock, Jukebox.stock(stock, Jukebox.places(false), { true }, sequenceOf("x")).map { if (it == "x") null else it })
    }

    @Test fun theMostPlayedAlbumsComeFirstInTheJukebox() =
        assertEquals(listOf("Other", "Six"), Jukebox.candidates(records).map { k -> records.first { it.key == k }.album.name }.toList())

    @Test fun theJukeboxIsStoredWithItsEmptyPlaces() {
        val stock = List(20) { i -> "album $i\u001fartist".takeIf { i != 0 && i != 19 && i != 7 } }
        assertEquals(stock, Jukebox.parse(Jukebox.serialize(stock)))
        assertTrue(Jukebox.parse(null).all { it == null })
    }

    // ---- cards ----

    private fun rows(cards: String, room: Int) = Cards.rows(cards.toList(), room) { when (it) { 'S' -> 1; 'L' -> 2; else -> Cards.WHOLE_ROW } }.map { it.joinToString("") }

    @Test fun cardsShareARowWhereTheyFitAndKeepTheirOrder() {
        assertEquals(listOf("SS", "L", "S", "L", "W", "S"), rows("SSLSLWS", 2))
        assertEquals(listOf("SSL", "SL", "W", "S"), rows("SSLSLWS", 4))
        assertEquals(listOf("S", "S"), rows("SS", 1))
        assertEquals(emptyList(), rows("", 2))
    }

    @Test fun theOrderOfTheDayKeepsTheFirstCardAndEveryOther() {
        val cards = ('a'..'l').toList()
        val orders = (1L..20L).map { Cards.orderOfTheDay(cards, it) { c -> "$c" } }
        orders.forEach { assertEquals('a', it.first()); assertEquals(cards.toSet(), it.toSet()); assertEquals(cards.size, it.size) }
        assertTrue(orders.toSet().size > 15)
        assertEquals(orders[4], Cards.orderOfTheDay(cards, 5) { "$it" })
    }
}
