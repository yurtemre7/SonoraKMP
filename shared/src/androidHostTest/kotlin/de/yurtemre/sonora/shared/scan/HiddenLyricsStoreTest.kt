package de.yurtemre.sonora.shared.scan

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HiddenLyricsStoreTest {
    private val dir: File = Files.createTempDirectory("hidden-lyrics").toFile()
    private val store = HiddenLyricsStore(File(dir, "lyrics-hidden.txt"))

    @AfterTest fun cleanUp() { dir.deleteRecursively() }

    @Test fun hideAndUnhide() {
        assertFalse(store.isHidden("/m/a.mp3"))
        store.hide("/m/a.mp3")
        store.hide("/m/a.mp3")
        assertTrue(store.isHidden("/m/a.mp3"))
        assertEquals(1, store.count())
        store.unhide("/m/a.mp3")
        assertFalse(store.isHidden("/m/a.mp3"))
        assertEquals(0, store.count())
    }

    @Test fun survivesANewInstanceAndPathsWithSpaces() {
        store.hide("/m/My Song – ü.flac")
        assertTrue(HiddenLyricsStore(File(dir, "lyrics-hidden.txt")).isHidden("/m/My Song – ü.flac"))
    }

    @Test fun remapMovesTheMark() {
        store.hide("/m/a.mp3")
        store.remap("/m/a.mp3", "/m/b.mp3")
        assertFalse(store.isHidden("/m/a.mp3"))
        assertTrue(store.isHidden("/m/b.mp3"))
    }

    @Test fun remapOfAnUnmarkedPathDoesNothing() {
        store.hide("/m/x.mp3")
        store.remap("/m/a.mp3", "/m/b.mp3")
        assertEquals(setOf("/m/x.mp3"), store.all())
    }

    @Test fun clearReturnsWhatWasHidden() {
        store.hide("/m/a.mp3")
        store.hide("/m/b.mp3")
        assertEquals(setOf("/m/a.mp3", "/m/b.mp3"), store.clear())
        assertEquals(0, store.count())
        assertEquals(emptySet(), store.clear())
    }
}
