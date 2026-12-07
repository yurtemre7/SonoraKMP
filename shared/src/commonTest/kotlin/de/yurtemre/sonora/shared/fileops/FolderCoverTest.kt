package de.yurtemre.sonora.shared.fileops

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FolderCoverTest {
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2)
    private val jpegText = jpeg.joinToString("") { (it.toInt() and 0xFF).toChar().toString() }

    @Test fun singleFolderNeedsOneSharedFolder() {
        assertEquals("/m/a", FolderCover.singleFolder(listOf("/m/a/1.mp3", "/m/a/2.mp3")))
        assertNull(FolderCover.singleFolder(listOf("/m/a/1.mp3", "/m/b/2.mp3")))
        assertNull(FolderCover.singleFolder(emptyList()))
        assertNull(FolderCover.singleFolder(listOf("1.mp3")))
        assertNull(FolderCover.singleFolder(listOf("/1.mp3")))
    }

    @Test fun writesNewFileAndLeavesNoTemp() {
        val fs = FakeFileOps("/m/a/1.mp3" to "x")
        val r = FolderCover.write("/m/a", jpeg, replaceExisting = false, hasAccess = true, fs = fs)
        assertEquals(FolderCoverResult.Saved("/m/a/folder.jpg"), r)
        assertEquals(jpegText, fs.files["/m/a/folder.jpg"])
        assertEquals(listOf("1.mp3", "folder.jpg"), fs.listNames("/m/a").sorted())
    }

    @Test fun refusesToOverwriteWithoutConfirmAnyCase() {
        val fs = FakeFileOps("/m/a/Folder.JPG" to "mine")
        val r = FolderCover.write("/m/a", jpeg, replaceExisting = false, hasAccess = true, fs = fs)
        assertEquals(FolderCoverResult.Exists("/m/a/Folder.JPG"), r)
        assertEquals("mine", fs.files["/m/a/Folder.JPG"])
        assertEquals("/m/a/Folder.JPG", FolderCover.existing("/m/a", fs))
    }

    @Test fun replacesWhenConfirmed() {
        val fs = FakeFileOps("/m/a/folder.jpg" to "old")
        val r = FolderCover.write("/m/a", jpeg, replaceExisting = true, hasAccess = true, fs = fs)
        assertEquals(FolderCoverResult.Saved("/m/a/folder.jpg"), r)
        assertEquals(jpegText, fs.files["/m/a/folder.jpg"])
        assertEquals(listOf("folder.jpg"), fs.listNames("/m/a"))
    }

    @Test fun noAccessOrNotJpegChangesNothing() {
        val fs = FakeFileOps()
        assertEquals(FolderCoverResult.Refused(Refusal.NoAccess), FolderCover.write("/m/a", jpeg, false, false, fs))
        assertEquals(FolderCoverResult.NotApplicable, FolderCover.write("/m/a", byteArrayOf(1, 2, 3, 4), false, true, fs))
        assertEquals(FolderCoverResult.NotApplicable, FolderCover.write("/m/a", byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1), false, true, fs))
        assertTrue(fs.files.isEmpty())
    }

    @Test fun failedWriteKeepsTheOldFileAndLeavesNoTemp() {
        val fs = FakeFileOps("/m/a/folder.jpg" to "old")
        fs.failWrites = true
        assertIs<FolderCoverResult.Failed>(FolderCover.write("/m/a", jpeg, true, true, fs))
        assertEquals(mapOf("/m/a/folder.jpg" to "old"), fs.files)
    }

    @Test fun failedRenameRestoresTheOldFile() {
        val fs = FakeFileOps("/m/a/folder.jpg" to "old")
        fs.failRenameOn = 2 // 1: old moved aside, 2: new into place
        assertIs<FolderCoverResult.Failed>(FolderCover.write("/m/a", jpeg, true, true, fs))
        assertEquals(mapOf("/m/a/folder.jpg" to "old"), fs.files)
    }
}
