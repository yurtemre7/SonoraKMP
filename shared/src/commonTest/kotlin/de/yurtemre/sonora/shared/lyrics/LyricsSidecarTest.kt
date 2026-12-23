package de.yurtemre.sonora.shared.lyrics

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsSidecarTest {
    /** A folder in memory; [listable] false = its content can't be seen. */
    private class FakeFolder(vararg files: Pair<String, String>, val listable: Boolean = true) : SidecarFolder {
        val files = linkedMapOf(*files)
        /** Created by "another app" after the listing. */
        val unlisted = mutableSetOf<String>()
        override fun names(): List<String>? = if (listable) files.keys.filter { it !in unlisted } else null
        override fun create(name: String, bytes: ByteArray): Boolean {
            if (name in files) return false
            files[name] = bytes.decodeToString()
            return true
        }
        override fun replace(name: String, bytes: ByteArray) { files[name] = bytes.decodeToString() }
    }

    private val synced = "[00:01.00]Hello"

    @Test fun syncedLyricsAreSavedAsLrcAndPlainOnesAsTxt() {
        val folder = FakeFolder("a.mp3" to "")
        assertEquals(SidecarSave.Saved("a.lrc"), LyricsSidecar.save(folder, "a.mp3", synced))
        assertEquals(synced, folder.files["a.lrc"])
        val plain = FakeFolder("a.mp3" to "")
        assertEquals(SidecarSave.Saved("a.txt"), LyricsSidecar.save(plain, "a.mp3", "Hello\nthere"))
    }

    @Test fun anExistingFileIsReportedAndLeftAlone() {
        val folder = FakeFolder("a.mp3" to "", "a.lrc" to "mine")
        assertEquals(SidecarSave.Exists("a.lrc"), LyricsSidecar.save(folder, "a.mp3", synced))
        assertEquals("mine", folder.files["a.lrc"])
    }

    @Test fun anExistingFileInAnotherLetterCaseCounts() {
        val folder = FakeFolder("Song.mp3" to "", "song.LRC" to "mine")
        assertEquals(SidecarSave.Exists("song.LRC"), LyricsSidecar.save(folder, "Song.mp3", synced))
        assertEquals(setOf("Song.mp3", "song.LRC"), folder.files.keys)
    }

    @Test fun aConfirmedFileIsReplaced() {
        val folder = FakeFolder("a.mp3" to "", "a.lrc" to "mine")
        assertEquals(SidecarSave.Saved("a.lrc"), LyricsSidecar.save(folder, "a.mp3", synced, replace = "a.lrc"))
        assertEquals(synced, folder.files["a.lrc"])
    }

    @Test fun aConfirmationForAnotherFileDoesNotCount() {
        val folder = FakeFolder("a.mp3" to "", "a.lrc" to "mine")
        assertEquals(SidecarSave.Exists("a.lrc"), LyricsSidecar.save(folder, "a.mp3", synced, replace = "a.txt"))
        assertEquals("mine", folder.files["a.lrc"])
    }

    @Test fun plainLyricsAskAboutAnLrcThatWouldHideThem() {
        val folder = FakeFolder("a.mp3" to "", "a.lrc" to "mine")
        assertEquals(SidecarSave.Exists("a.lrc"), LyricsSidecar.save(folder, "a.mp3", "Hello"))
        assertNull(folder.files["a.txt"])
    }

    @Test fun syncedLyricsKeepAnExistingTxt() {
        val folder = FakeFolder("a.mp3" to "", "a.txt" to "mine")
        assertEquals(SidecarSave.Saved("a.lrc"), LyricsSidecar.save(folder, "a.mp3", synced))
        assertEquals("mine", folder.files["a.txt"])
    }

    @Test fun aFileThatAppearsAfterTheListingIsNotOverwritten() {
        val folder = FakeFolder("a.mp3" to "", "a.lrc" to "mine").apply { unlisted += "a.lrc" }
        assertEquals(SidecarSave.Exists("a.lrc"), LyricsSidecar.save(folder, "a.mp3", synced))
        assertEquals("mine", folder.files["a.lrc"])
    }

    @Test fun aFolderThatCannotBeListedIsNotWritten() {
        val folder = FakeFolder(listable = false)
        assertIs<SidecarSave.Failed>(LyricsSidecar.save(folder, "a.mp3", synced))
        assertTrue(folder.files.isEmpty())
    }

    @Test fun theTextIsWrittenUnchangedAsUtf8() {
        var written: ByteArray? = null
        val folder = object : SidecarFolder {
            override fun names() = emptyList<String>()
            override fun create(name: String, bytes: ByteArray): Boolean { written = bytes; return true }
            override fun replace(name: String, bytes: ByteArray) = error("not a replace")
        }
        val text = "[ti:夜]\r\n[00:01.00]こんにちは ş\n"
        LyricsSidecar.save(folder, "a.mp3", text)
        assertContentEquals(text.encodeToByteArray(), written)
    }
}
