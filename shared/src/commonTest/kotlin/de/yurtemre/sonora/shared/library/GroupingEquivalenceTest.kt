package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.Song
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** Artist tags are parsed once and an album or artist page groups only its own songs, with the results of the plain way. */
class GroupingEquivalenceTest {
    private val random = Random(11)
    private val joins = listOf(" feat. ", " & ", "&", "/", " / ", ";", ", ", " x ", " X ", " with ", "\\", " (", ") ", " ft ", "  ")
    private val words = listOf("Ann", "ANN", "ann", "AC/DC", "Émile", "İpek", "ıslak", "ẞen", "Bo", "Unknown Artist", "unknown artist", "", " ", "宇多田", "Simon & Garfunkel", "X")

    @AfterTest fun tearDown() = SplitRules.update(ArtistSplitRules.Default, GenreSplitRules.Default)

    private fun tag() = List(random.nextInt(1, 5)) { words.random(random) + if (random.nextBoolean()) joins.random(random) else "" }.joinToString("")

    private fun library() = (1L..400L).map { id ->
        song(id, title = "T${random.nextInt(40)}", artist = tag(), album = listOf("", "Unknown Album", " One", "ONE", "one", "İki", "Two").random(random) + random.nextInt(3).takeIf { it > 0 }.let { it ?: "" },
            track = random.nextInt(4).takeIf { it > 0 }).copy(albumArtist = if (random.nextInt(3) == 0) tag() else null)
    }

    private val allRules = listOf(
        ArtistSplitRules.Default,
        ArtistSplitRules(exceptions = setOf("Simon & Garfunkel", "AC/DC")),
        ArtistSplitRules(delimiters = setOf("/", ";")),
        ArtistSplitRules(delimiters = emptySet()),
    )

    // The plain way: every tag is parsed each time, and a page groups the whole library.

    private fun plainParse(artist: String, rules: ArtistSplitRules): List<String> {
        val trimmed = artist.trim()
        if (Placeholders.isUnknownArtist(trimmed)) return listOf(Placeholders.UNKNOWN_ARTIST)
        val seen = HashSet<String>()
        val parts = rules.split(trimmed).map { it.trim().trimStart('(', '[', ' ').trimEnd(')', ']', ' ').trim() }
        return parts.filter { it.isNotEmpty() && seen.add(it.lowercase()) }.ifEmpty { listOf(Placeholders.UNKNOWN_ARTIST) }
    }

    private fun parse(artist: String) = plainParse(artist, SplitRules.artist.value)
    private fun owner(s: Song) = s.albumArtist?.trim()?.takeIf { !Placeholders.isUnknownArtist(it) } ?: parse(s.artist).first()

    private fun plainAlbums(songs: List<Song>): List<AlbumGroup> =
        songs.groupBy { Placeholders.albumKey(it.album).lowercase() to owner(it).lowercase() }.values
            .map { AlbumGroup(Placeholders.albumKey(it.first().album), owner(it.first()), AlbumGrouper.sortTracks(it)) }
            .sortedBy { it.name.lowercase() }

    private fun plainArtists(songs: List<Song>): List<ArtistGroup> {
        val albums = plainAlbums(songs)
        return songs.flatMap { parse(it.artist) }.distinctBy { it.lowercase() }.map { name ->
            val lower = name.lowercase()
            fun plays(s: Song) = parse(s.artist).any { it.lowercase() == lower }
            ArtistGroup(name, songs.filter(::plays), albums.filter { a -> a.artist.lowercase() == lower || a.songs.any(::plays) }, null)
        }.sortedBy { it.name.lowercase() }
    }

    private fun plainAlbum(name: String, artist: String, songs: List<Song>): AlbumGroup {
        val named = plainAlbums(songs).filter { it.name.lowercase() == Placeholders.albumKey(name).lowercase() }
        val by = artist.trim().lowercase()
        return named.firstOrNull { a -> a.artist.lowercase() == by || parse(a.artist).any { it.lowercase() == by } }
            ?: named.firstOrNull() ?: AlbumGroup(name, artist, emptyList())
    }

    private fun shown(a: AlbumGroup) = listOf(a.name, a.artist, a.songs)
    private fun shown(a: ArtistGroup) = listOf(a.name, a.songs, a.albums.map(::shown))

    @Test fun everyTagIsParsedAsBefore() {
        for (rules in allRules) repeat(2_000) {
            val tag = tag()
            assertEquals(plainParse(tag, rules), ArtistParser.parse(tag, rules), tag)
            assertEquals(plainParse(tag, rules), ArtistParser.parse(tag, rules), tag)
        }
    }

    @Test fun groupsAndPagesAreTheSame() {
        for (rules in allRules) {
            SplitRules.update(rules, GenreSplitRules.Default)
            val songs = library()
            val albums = AlbumGrouper.build(songs)
            assertEquals(plainAlbums(songs).map(::shown), albums.map(::shown))
            val artists = plainArtists(songs)
            assertEquals(artists.map(::shown), ArtistGrouper.build(songs, albums).map(::shown))
            for (a in artists) assertEquals(shown(a), shown(ArtistGrouper.find(" ${a.name}", songs)), a.name)
            for (name in listOf("one", "", "İki1", "nothing")) for (artist in artists.map { it.name } + "" + "nobody") {
                assertEquals(shown(plainAlbum(name, artist, songs)), shown(AlbumGrouper.find(name, artist, songs)), "$name by $artist")
            }
        }
    }

    @Test fun aTagIsParsedOnce() {
        val rules = ArtistSplitRules()
        assertSame(ArtistParser.parse("Ann feat. Bo", rules), ArtistParser.parse("Ann feat. Bo", rules))
        // Other rules have their own memory.
        assertEquals(listOf("Ann feat. Bo"), ArtistParser.parse("Ann feat. Bo", ArtistSplitRules(delimiters = emptySet())))
    }

    @Test fun moreTagsThanAreRememberedStayApart() {
        val rules = ArtistSplitRules()
        repeat(2) { for (i in 0 until 20_000) assertEquals(listOf("Artist $i", "Guest"), ArtistParser.parse("Artist $i feat. Guest", rules)) }
        // The same hash code.
        assertEquals(listOf("Aa"), ArtistParser.parse("Aa", rules))
        assertEquals(listOf("BB"), ArtistParser.parse("BB", rules))
        assertEquals(listOf("Aa"), ArtistParser.parse("Aa", rules))
    }
}
