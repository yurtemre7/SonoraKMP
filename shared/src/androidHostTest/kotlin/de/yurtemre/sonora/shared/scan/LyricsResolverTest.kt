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
        assertTrue(LyricsResolver.hasLyrics(song, fetched, false, null))
    }

    @Test fun placeholderSidecarShowsNoLyrics() {
        sidecar("纯音乐，请欣赏")
        assertNull(resolver.load(song))
        // The flag follows the content too: a placeholder-only sidecar is no lyrics.
        assertFalse(LyricsResolver.hasLyrics(song, fetched, false, null))
    }

    private fun writeEmbeddedSylt(vararg lines: Pair<String, Long>) {
        fun be32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
        fun syncsafe(v: Int) = byteArrayOf(((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(), ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte())
        var body = byteArrayOf(3) + "eng".encodeToByteArray() + byteArrayOf(2, 1, 0)
        for ((t, ms) in lines) body += t.encodeToByteArray() + byteArrayOf(0) + be32(ms)
        val frame = "SYLT".encodeToByteArray() + syncsafe(body.size) + byteArrayOf(0, 0) + body
        val payload = frame + ByteArray(20)
        File(song).writeBytes("ID3".encodeToByteArray() + byteArrayOf(4, 0, 0) + syncsafe(payload.size) + payload)
    }

    @Test fun placeholderSidecarFallsBackToEmbeddedLyrics() {
        sidecar("纯音乐，请欣赏")
        writeEmbeddedSylt("Hello there" to 1000L, "General Kenobi" to 4500L)
        val shown = assertNotNull(resolver.load(song))
        assertFalse(shown.fromLrclib)
        assertEquals("Hello there", shown.lyrics.lines.first().text)
    }

    @Test fun placeholderEmbeddedLyricsShowNothing() {
        writeEmbeddedSylt("纯音乐，请欣赏" to 0L)
        assertNull(resolver.load(song))
    }

    @Test fun realOneLineChineseSidecarIsKept() {
        sidecar("我爱你中国")
        assertNotNull(resolver.load(song))
    }

    @Test fun removeHidesOwnLyricsAndUndoBringsThemBack() {
        sidecar("[00:01.00]Hello there")
        val removal = assertNotNull(resolver.remove(song, hadFlag = true))
        assertTrue(removal is LyricsRemoval.Hidden)
        assertTrue(removal.hadFlag) // Undo restores the flag from before the removal, whatever the scan would say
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
        val removal = assertNotNull(resolver.remove(song, hadFlag = true))
        assertTrue(removal is LyricsRemoval.Fetched)
        assertFalse(fetched.has(song))
        assertTrue(resolver.isHidden(song)) // a bulk fetch must not bring the removed copy back
        assertNull(resolver.load(song))
        resolver.undo(removal)
        assertFalse(resolver.isHidden(song))
        assertEquals("[00:01.00]From LRCLIB", fetched.readText(song))
        assertTrue(assertNotNull(resolver.load(song)).fromLrclib)
    }

    @Test fun fetchedLyricsShowForAHiddenSong() {
        sidecar("[00:01.00]Bad lyrics")
        resolver.remove(song, hadFlag = true)
        fetched.save(song, "[00:01.00]Good lyrics")
        val shown = assertNotNull(resolver.load(song))
        assertTrue(shown.fromLrclib)
        assertEquals("Good lyrics", shown.lyrics.lines.first().text)
        assertTrue(resolver.hasLyricsFlag(song))
        assertTrue(resolver.isHidden(song)) // the bad original stays hidden
    }

    @Test fun showOriginalAndRestoreAll() {
        sidecar("[00:01.00]Hello there")
        resolver.remove(song, hadFlag = true)
        assertEquals(1, resolver.hiddenCount())
        resolver.showOriginal(song)
        assertNotNull(resolver.load(song))
        resolver.remove(song, hadFlag = true)
        assertEquals(setOf(song), resolver.restoreAll())
        assertEquals(0, resolver.hiddenCount())
        assertNotNull(resolver.load(song))
    }

    @Test fun removeWithNothingToRemove() {
        assertNull(resolver.remove(song, hadFlag = false))
    }

    @Test fun undoKeepsTheHideMarkThatWasThereBefore() {
        hidden.hide(song)
        fetched.save(song, "[00:01.00]From LRCLIB")
        val removal = assertNotNull(resolver.remove(song, hadFlag = true))
        resolver.undo(removal)
        assertTrue(resolver.isHidden(song))
        assertTrue(fetched.has(song))
    }

    @Test fun undoReturnsTheFlagFromBeforeTheRemoval() {
        sidecar("[00:01.00]Hello there")
        assertEquals(false, assertNotNull(resolver.remove(song, hadFlag = false)).hadFlag)
    }

    @Test fun pathsThatCannotBeStoredAreNotRemoved() {
        val odd = File(dir, "b\n.mp3").path
        File(dir, "b\n.lrc").writeText("[00:01.00]Hello there")
        assertFalse(hidden.hide(odd))
        assertNull(resolver.remove(odd, hadFlag = true))
    }

    @Test fun fetchedStoreReadDeleteRemap() {
        fetched.save("/m/a.mp3", "x")
        fetched.remap("/m/a.mp3", "/m/b.mp3")
        assertEquals("x", fetched.readText("/m/b.mp3"))
        fetched.delete("/m/b.mp3")
        assertNull(fetched.readText("/m/b.mp3"))
    }

    @Test fun aSavedSidecarTakesOverFromTheFetchedCopy() {
        fetched.save(song, "[00:01.00]Fetched")
        hidden.hide(song)
        sidecar("[00:01.00]Fetched")
        assertTrue(resolver.adoptSidecar(song))
        assertFalse(fetched.has(song))
        assertFalse(hidden.isHidden(song))
        assertFalse(assertNotNull(resolver.load(song)).fromLrclib)
    }

    @Test fun theFetchedCopyStaysWhileTheSavedSidecarCannotBeRead() {
        fetched.save(song, "[00:01.00]Fetched")
        hidden.hide(song)
        assertFalse(resolver.adoptSidecar(song)) // no readable sidecar (a folder only SAF can see)
        assertTrue(fetched.has(song))
        assertTrue(hidden.isHidden(song))
    }

    @Test fun aSidecarWithOtherLyricsDoesNotReplaceTheFetchedCopy() {
        fetched.save(song, "[00:01.00]Fetched")
        sidecar("[00:01.00]Other")
        assertFalse(resolver.adoptSidecar(song))
        assertTrue(fetched.has(song))
    }

    @Test fun lyricsFilesInOlderEncodingsAreReadable() {
        File(dir, "a.lrc").writeBytes("[00:01.00]夜に駆ける".toByteArray(charset("Shift_JIS")))
        assertEquals("夜に駆ける", resolver.load(song)!!.lyrics.lines.single().text)
        File(dir, "a.lrc").writeBytes("[00:01.00]Şarkı söylüyorum".toByteArray(charset("windows-1254")))
        assertEquals("Şarkı söylüyorum", resolver.load(song)!!.lyrics.lines.single().text)
    }
}
