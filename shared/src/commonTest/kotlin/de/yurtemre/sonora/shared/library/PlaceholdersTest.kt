package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaceholdersTest {
    private fun song(id: Long, artist: String, album: String, albumArtist: String? = null) =
        Song(id, "T$id", artist, album, 1000, "/m/$id.mp3", albumArtist = albumArtist)

    @Test fun unknownArtistAcceptsNullEmptyBlankAndLegacyLiteral() {
        assertTrue(Placeholders.isUnknownArtist(null))
        assertTrue(Placeholders.isUnknownArtist(""))
        assertTrue(Placeholders.isUnknownArtist("   "))
        assertTrue(Placeholders.isUnknownArtist("Unknown Artist"))
        assertTrue(Placeholders.isUnknownArtist(" unknown artist "))
        assertFalse(Placeholders.isUnknownArtist("Unknown Album"))
        assertFalse(Placeholders.isUnknownArtist("Drake"))
    }

    @Test fun unknownAlbumAndDefaultUserName() {
        assertTrue(Placeholders.isUnknownAlbum(null))
        assertTrue(Placeholders.isUnknownAlbum(""))
        assertTrue(Placeholders.isUnknownAlbum("Unknown Album"))
        assertFalse(Placeholders.isUnknownAlbum("Abbey Road"))
        assertTrue(Placeholders.isDefaultUserName(""))
        assertTrue(Placeholders.isDefaultUserName("User"))
        assertTrue(Placeholders.isDefaultUserName("user"))
        assertFalse(Placeholders.isDefaultUserName("Emi"))
    }

    @Test fun keysNormaliseToSentinelOrTrimmedValue() {
        assertEquals("Unknown Artist", Placeholders.artistKey(""))
        assertEquals("Drake", Placeholders.artistKey(" Drake "))
        assertEquals("Unknown Album", Placeholders.albumKey("Unknown Album"))
        assertEquals("Abbey Road", Placeholders.albumKey(" Abbey Road"))
    }

    @Test fun parserGroupsLegacyAndEmptyArtistsTogether() {
        assertEquals(listOf("Unknown Artist"), ArtistParser.parse(""))
        assertEquals(listOf("Unknown Artist"), ArtistParser.parse("Unknown Artist"))
    }

    @Test fun albumsAndArtistsMergeLegacyLiteralAndEmpty() {
        val songs = listOf(
            song(1, "", ""),
            song(2, "Unknown Artist", "Unknown Album"),
            song(3, "Drake", "Views"),
        )
        val albums = AlbumGrouper.build(songs)
        assertEquals(listOf("Unknown Album", "Views"), albums.map { it.name })
        assertEquals(2, albums.first().songs.size)
        assertEquals("Unknown Artist", albums.first().artist)
        val artists = ArtistGrouper.build(songs, albums)
        assertEquals(listOf("Drake", "Unknown Artist"), artists.map { it.name })
        assertEquals(2, artists.last().songs.size)
    }

    @Test fun findResolvesEmptyAndLegacyNamesToTheUnknownAlbum() {
        val songs = listOf(song(1, "", ""), song(2, "Unknown Artist", "Unknown Album"))
        assertEquals(2, AlbumGrouper.find("", "Unknown Artist", songs).songs.size)
        assertEquals(2, AlbumGrouper.find("Unknown Album", "", songs).songs.size)
    }

    @Test fun songLowerKeysTreatUnknownUniformly() {
        assertEquals(song(1, "", "").artistLower, song(2, "Unknown Artist", "Unknown Album").artistLower)
        assertEquals(song(1, "", "").albumLower, song(2, "x", "Unknown Album").albumLower)
    }
}
