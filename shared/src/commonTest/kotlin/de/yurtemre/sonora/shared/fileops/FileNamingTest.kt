package de.yurtemre.sonora.shared.fileops

import kotlin.test.Test
import kotlin.test.assertEquals

class FileNamingTest {
    @Test fun splitsBaseAndExtension() {
        assertEquals("song" to ".flac", FileNaming.split("song.flac"))
        assertEquals("a.b" to ".mp3", FileNaming.split("a.b.mp3"))
        assertEquals("noext" to "", FileNaming.split("noext"))
        assertEquals(".hidden" to "", FileNaming.split(".hidden"))
        assertEquals("song", FileNaming.baseName("/m/x/song.flac"))
        assertEquals(".flac", FileNaming.extension("/m/x/song.flac"))
        assertEquals("/m/x", FileNaming.parent("/m/x/song.flac"))
    }

    @Test fun checksTypedNames() {
        assertEquals(FileNaming.NameCheck.Ok, FileNaming.check("  My Song  "))
        assertEquals(FileNaming.NameCheck.Empty, FileNaming.check("   "))
        assertEquals(FileNaming.NameCheck.InvalidChars, FileNaming.check("a/b"))
        assertEquals(FileNaming.NameCheck.InvalidChars, FileNaming.check("what?"))
        assertEquals(FileNaming.NameCheck.Dots, FileNaming.check(".."))
        assertEquals(FileNaming.NameCheck.Dots, FileNaming.check("name."))
        assertEquals(FileNaming.NameCheck.TooLong, FileNaming.check("x".repeat(201)))
        assertEquals(FileNaming.NameCheck.Ok, FileNaming.check("x".repeat(200)))
    }

    @Test fun uniquePathNeverReturnsAnExistingPath() {
        val taken = setOf("/m/a.mp3", "/m/a (2).mp3", "/m/a (3).mp3")
        assertEquals("/m/b.mp3", FileNaming.uniquePath("/m/b.mp3") { it in taken })
        assertEquals("/m/a (4).mp3", FileNaming.uniquePath("/m/a.mp3") { it in taken })
    }

    @Test fun uniquePathKeepsTheExtensionAndHandlesNone() {
        assertEquals("/m/noext (2)", FileNaming.uniquePath("/m/noext") { it == "/m/noext" })
    }
}
