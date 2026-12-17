package de.yurtemre.sonora.shared.scan

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsResolverTest {
    private val dir: File = Files.createTempDirectory("lyrics-resolver").toFile()
    private val fetched = FetchedLyricsStore(File(dir, "lyrics"))
    private val hidden = HiddenLyricsStore(File(dir, "lyrics-hidden.txt"))
    private val resolver = LyricsResolver(fetched, hidden)
    private val song = File(dir, "a.mp3").absolutePath

    @AfterTest fun cleanUp() { dir.deleteRecursively() }

    private fun sidecar(text: String) = File(dir, "a.lrc").writeText(text)

    @Test fun sidecarLyricsShow() {
        sidecar("[00:01.00]Hello there")
        val shown = assertNotNull(resolver.load(song))
        assertFalse(shown.fromLrclib)
        assertTrue(LyricsResolver.hasLyrics(song, fetched, false, null, null))
    }

    @Test fun placeholderSidecarCountsAsNoLyrics() {
        sidecar("纯音乐，请欣赏")
        assertNull(resolver.load(song))
        assertFalse(LyricsResolver.hasLyrics(song, fetched, false, null, null))
    }

    @Test fun realOneLineChineseSidecarIsKept() {
        sidecar("我爱你中国")
        assertNotNull(resolver.load(song))
    }

    @Test fun removeHidesOwnLyricsAndUndoBringsThemBack() {
        sidecar("[00:01.00]Hello there")
        val removal = assertNotNull(resolver.remove(song))
        assertTrue(removal is LyricsRemoval.Hidden)
        assertNull(resolver.load(song))
        assertFalse(resolver.hasLyricsFlag(song))
        assertTrue(File(dir, "a.lrc").isFile) // the user's file is never touched
        resolver.undo(removal)
        assertNotNull(resolver.load(song))
        assertTrue(resolver.hasLyricsFlag(song))
    }

    @Test fun removeDeletesFetchedLyricsAndUndoRestoresThem() {
        fetched.save(song, "[00:01.00]From LRCLIB")
        val shown = assertNotNull(resolver.load(song))
        assertTrue(shown.fromLrclib)
        val removal = assertNotNull(resolver.remove(song))
        assertTrue(removal is LyricsRemoval.Fetched)
        assertFalse(fetched.has(song))
        assertNull(resolver.load(song))
        resolver.undo(removal)
        assertEquals("[00:01.00]From LRCLIB", fetched.readText(song))
        assertTrue(assertNotNull(resolver.load(song)).fromLrclib)
    }

    @Test fun fetchedLyricsShowForAHiddenSong() {
        sidecar("[00:01.00]Bad lyrics")
        resolver.remove(song)
        fetched.save(song, "[00:01.00]Good lyrics")
        val shown = assertNotNull(resolver.load(song))
        assertTrue(shown.fromLrclib)
        assertEquals("Good lyrics", shown.lyrics.lines.first().text)
        assertTrue(resolver.hasLyricsFlag(song))
        assertTrue(resolver.isHidden(song)) // the bad original stays hidden
    }

    @Test fun showOriginalAndRestoreAll() {
        sidecar("[00:01.00]Hello there")
        resolver.remove(song)
        assertEquals(1, resolver.hiddenCount())
        resolver.showOriginal(song)
        assertNotNull(resolver.load(song))
        resolver.remove(song)
        assertEquals(setOf(song), resolver.restoreAll())
        assertEquals(0, resolver.hiddenCount())
        assertNotNull(resolver.load(song))
    }

    @Test fun removeWithNothingToRemove() {
        assertNull(resolver.remove(song))
    }

    @Test fun fetchedStoreReadDeleteRemap() {
        fetched.save("/m/a.mp3", "x")
        fetched.remap("/m/a.mp3", "/m/b.mp3")
        assertEquals("x", fetched.readText("/m/b.mp3"))
        fetched.delete("/m/b.mp3")
        assertNull(fetched.readText("/m/b.mp3"))
    }
}
