package de.yurtemre.sonora.shared.playlist

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.*

class M3uCodecTest {
    private fun song(id: Long, path: String, d: Long = 61_999) = Song(id, "T$id", "A$id", "Al", d, path)

    @Test fun encodesDecodesAndMatches() { exportFormat(); decodeSkipsCommentsAndBlanks(); matching(); names() }

    private fun exportFormat() {
        assertEquals(
            "#EXTM3U\n#EXTINF:61,A1 - T1\n/m/a.mp3\n#EXTINF:0,A2 - T2\n/m/b.mp3\n",
            M3uCodec.encode(listOf(song(1, "/m/a.mp3"), song(2, "/m/b.mp3", 999))),
        )
    }
    private fun decodeSkipsCommentsAndBlanks() {
        assertEquals(listOf("/x/a.mp3", "b.mp3"), M3uCodec.decodePaths("#EXTM3U\n\n#EXTINF:1,x\n /x/a.mp3 \r\nb.mp3\n"))
    }
    private fun matching() {
        val lib = listOf(song(1, "/m/ba.mp3"), song(2, "/m/A.mp3"), song(3, "/n/a.mp3"), song(4, "/m/my song.mp3"))
        val got = M3uCodec.match(listOf("/n/a.mp3", "C:\\x\\a.MP3", "/other/a.mp3", "zz/My%20Song.mp3", "/nope.mp3", "/n/a.mp3"), lib)
        assertEquals(listOf(3L, 2L, 2L, 4L, 3L), got.map { it.id })
        assertTrue(M3uCodec.match(listOf("a.mp3"), listOf(song(1, "/m/ba.mp3"))).isEmpty())
    }
    private fun names() {
        assertEquals("a_b.m3u", M3uCodec.exportFileName("a/b"))
        assertEquals("_________", M3uCodec.sanitizeFileName("\\/:*?\"<>|"))
        assertEquals("Mix", M3uCodec.playlistNameFromFile("/d/Mix.m3u8"))
        assertEquals("Mix.M3U", M3uCodec.playlistNameFromFile("Mix.M3U"))
        assertTrue(M3uCodec.isM3uFile("x.M3U8")); assertFalse(M3uCodec.isM3uFile("x.pls"))
    }

    @Test fun decodeIgnoresUtf8Bom() {
        assertEquals(listOf("/x/a.mp3"), M3uCodec.decodePaths("\uFEFF#EXTM3U\n/x/a.mp3\n"))
    }

    private val root = "/storage/emulated/0/Music"

    @Test fun entryPathRelativeWhenPlaylistLivesUnderRoot() {
        assertEquals("Artist/Album/01.mp3", M3uCodec.entryPath("$root/Artist/Album/01.mp3", root, root))
        assertEquals("01.mp3", M3uCodec.entryPath("$root/Artist/Album/01.mp3", "$root/Artist/Album", root))
        assertEquals("../Other/b.mp3", M3uCodec.entryPath("$root/Other/b.mp3", "$root/Artist", root))
        assertEquals("../../x.mp3", M3uCodec.entryPath("$root/x.mp3", "$root/A/B", root))
        assertEquals("A/b.mp3", M3uCodec.entryPath("$root/A/b.mp3", "$root/", "$root/"))
    }

    @Test fun entryPathStaysAbsoluteOtherwise() {
        val song = "$root/Artist/a.mp3"
        assertEquals(song, M3uCodec.entryPath(song, null, root))
        assertEquals(song, M3uCodec.entryPath(song, root, null))
        assertEquals(song, M3uCodec.entryPath(song, "/storage/emulated/0/Download", root))
        assertEquals(song, M3uCodec.entryPath(song, "/storage/emulated/0/Music2", root))
        assertEquals("content://x/y.mp3", M3uCodec.entryPath("content://x/y.mp3", root, root))
    }

    @Test fun encodeWritesRelativeEntries() {
        val songs = listOf(song(1, "$root/A/a.mp3"), song(2, "/sdcard2/b.mp3"))
        assertEquals(
            "#EXTM3U\n#EXTINF:61,A1 - T1\nA/a.mp3\n#EXTINF:61,A2 - T2\n../../../../sdcard2/b.mp3\n",
            M3uCodec.encode(songs, root, root),
        )
        assertEquals(M3uCodec.encode(songs), M3uCodec.encode(songs, null, null))
    }

    @Test fun importResolvesRelativeEntries() {
        val lib = listOf(song(1, "$root/X/01.mp3"), song(2, "$root/Y/01.mp3"), song(3, "$root/Y/02.mp3"))
        val got = M3uCodec.match(listOf("Y/01.mp3", "./X/01.mp3", "../Music/Y/02.mp3", "Y\\01.mp3", "Z/01.mp3"), lib)
        assertEquals(listOf(2L, 1L, 3L, 2L, 1L), got.map { it.id })
    }

    @Test fun importResolvesForeignAbsoluteEntriesByFolderTail() {
        val lib = listOf(song(1, "$root/X/01.mp3"), song(2, "$root/Y/01.mp3"))
        val got = M3uCodec.match(
            listOf("C:\\Music\\Y\\01.mp3", "/home/emre/Music/Y/01.mp3", "/other/01.mp3"),
            lib,
        )
        // The folder tail identifies Y's track; with no folder match the file-name fallback still applies.
        assertEquals(listOf(2L, 2L, 1L), got.map { it.id })
    }

    @Test fun relativeRoundTripKeepsEqualNamesApart() {
        val lib = listOf(song(1, "$root/X/01.mp3"), song(2, "$root/Y/01.mp3"))
        val text = M3uCodec.encode(lib.reversed(), root, root)
        assertEquals(listOf(2L, 1L), M3uCodec.match(M3uCodec.decodePaths(text), lib).map { it.id })
    }

    @Test fun importMatchesNamesWrittenWithSeparateMarks() {
        val lib = listOf(song(1, "$root/Müzik/Şarkı.mp3"), song(2, "$root/Cafe\u0301/Noe\u0308l.mp3"))
        val got = M3uCodec.match(listOf("Mu\u0308zik/S\u0327arkı.mp3", "Café/Noël.mp3", "Noël.mp3"), lib)
        assertEquals(listOf(1L, 2L, 2L), got.map { it.id })
    }
}
