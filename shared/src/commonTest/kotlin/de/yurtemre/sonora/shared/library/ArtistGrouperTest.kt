package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.Song
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** B-8: every artist was compared with every album. */
class ArtistGrouperTest {
    private val random = Random(7)
    private val songs = (1L..600L).map { id ->
        val artist = List(random.nextInt(1, 4)) { name() }.joinToString(" & ")
        song(id, artist = artist, album = "Album ${random.nextInt(90)}").copy(albumArtist = if (random.nextInt(4) == 0) name() else null)
    }

    private fun name() = "Artist ${random.nextInt(60)}".let { if (random.nextBoolean()) it else it.uppercase() }

    private fun shown(a: ArtistGroup) =
        listOf(a.name, a.songs.map { it.id }, a.albums.map { Triple(it.name, it.artist, it.songs.map(Song::id)) }, a.localImagePath)

    /** What a page showed before: every album that has the artist on a song or as its own. */
    private fun albumsOf(artist: String, albums: List<AlbumGroup>): List<AlbumGroup> = albums.filter { a ->
        a.artist.lowercase() == artist.lowercase() ||
            a.songs.any { s -> ArtistParser.parse(s.artist).any { it.lowercase() == artist.lowercase() } }
    }

    @Test fun everyArtistHasTheSameSongsAndAlbumsAsBefore() {
        val albums = AlbumGrouper.build(songs)
        val artists = ArtistGrouper.build(songs, albums)
        assertTrue(artists.size > 40)
        for (a in artists) {
            assertEquals(albumsOf(a.name, albums), a.albums, a.name)
            assertEquals(shown(a), shown(ArtistGrouper.find(a.name.uppercase(), songs)))
        }
    }

    @Test fun oneArtistIsFoundWithoutTheOthers() {
        assertEquals(shown(ArtistGroup("Nobody", emptyList(), emptyList(), null)), shown(ArtistGrouper.find("Nobody", songs)))
        val some = song(1000, artist = "Zoe")
        assertEquals("/z.jpg", ArtistGrouper.find(" zoe ", songs + some, mapOf("zoe" to "/z.jpg")).localImagePath)
    }

    @Test fun aLargeLibraryIsGroupedQuickly() {
        val many = (1L..40_000L).map { song(it, artist = "Artist ${it % 8_000}", album = "Album ${it % 5_000}") }
        val albums = many.groupBy { it.album }.map { (name, s) -> AlbumGroup(name, s.first().artist, s) }
        val seen = CountingList(albums)
        ArtistGrouper.build(many, seen)
        assertTrue(seen.reads <= 3L * albums.size, "${seen.reads} looks at ${albums.size} albums")
    }

    private class CountingList(private val of: List<AlbumGroup>) : AbstractList<AlbumGroup>() {
        var reads = 0L
        override val size get() = of.size
        override fun get(index: Int): AlbumGroup { reads++; return of[index] }
    }
}
