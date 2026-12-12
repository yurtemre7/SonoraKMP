package de.yurtemre.sonora.shared.fileops

import kotlin.test.Test
import kotlin.test.assertEquals

class SidecarsTest {
    private val cue = "PERFORMER \"X\"\nFILE \"album.flac\" WAVE\n  TRACK 01 AUDIO\n"

    @Test fun findsCuesByNameAndByFileLineAndSameNameCovers() {
        val fs = FakeFileOps(
            "/m/album.flac" to "a", "/m/album.cue" to "no file line", "/m/other.cue" to cue,
            "/m/unrelated.cue" to "FILE \"x.flac\" WAVE", "/m/album.jpg" to "j", "/m/folder.jpg" to "f",
        )
        val found = Sidecars.find("/m/album.flac", fs)
        assertEquals(listOf("/m/album.cue", "/m/other.cue"), found.cues)
        assertEquals(listOf("/m/album.jpg"), found.covers) // folder.jpg is shared, a rename never takes it
    }

    @Test fun folderCoverTravelsOnlyWhenNoOtherAudioStaysBehind() {
        val fs = FakeFileOps("/m/a.mp3" to "a", "/m/b.mp3" to "b", "/m/folder.jpg" to "f")
        assertEquals(emptyList(), Sidecars.find("/m/a.mp3", fs, includeFolderCovers = true).covers)
        assertEquals(listOf("/m/folder.jpg"), Sidecars.find("/m/a.mp3", fs, includeFolderCovers = true, alsoMoving = setOf("/m/b.mp3")).covers)
        val alone = FakeFileOps("/m/a.mp3" to "a", "/m/Cover.PNG" to "f")
        assertEquals(listOf("/m/Cover.PNG"), Sidecars.find("/m/a.mp3", alone, includeFolderCovers = true).covers)
    }

    @Test fun readsAndRewritesFileLines() {
        assertEquals(listOf("album.flac"), Sidecars.cueFileNames(cue))
        assertEquals(listOf("a b.wav", "c.wav"), Sidecars.cueFileNames("FILE \"a b.wav\" WAVE\nFILE c.wav WAVE"))
        assertEquals(
            "PERFORMER \"X\"\nFILE \"new.flac\" WAVE\n  TRACK 01 AUDIO\n",
            Sidecars.rewriteFileName(cue, "album.flac", "new.flac"),
        )
        assertEquals("FILE \"my song.wav\" WAVE", Sidecars.rewriteFileName("FILE song.wav WAVE", "song.wav", "my song.wav"))
        assertEquals("FILE \"keep.wav\" WAVE", Sidecars.rewriteFileName("FILE \"keep.wav\" WAVE", "other.wav", "x.wav"))
    }

    @Test fun findsSameBaseLyricsSidecarsAndIgnoresUnrelated() {
        val fs = FakeFileOps(
            "/m/track.flac" to "a",
            "/m/track.lrc" to "[00:01.00]hi",
            "/m/TRACK.TXT" to "plain",
            "/m/other.lrc" to "[00:02.00]no",
            "/m/readme.txt" to "notes",
        )
        val found = Sidecars.find("/m/track.flac", fs)
        assertEquals(listOf("/m/TRACK.TXT", "/m/track.lrc"), found.lyrics)
        assertEquals(listOf("/m/TRACK.TXT", "/m/track.lrc"), found.all)
    }
}
