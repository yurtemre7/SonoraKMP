package de.yurtemre.sonora.shared.fileops

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileMoverTest {
    @Test fun sameVolumeIsOneRename() {
        val fs = FakeFileOps("/sd/a.mp3" to "data")
        assertEquals(FileMover.Result.Moved, FileMover.move("/sd/a.mp3", "/sd/x/b.mp3", fs))
        assertEquals(setOf("/sd/x/b.mp3"), fs.files.keys)
    }

    @Test fun acrossVolumesCopiesVerifiesThenDeletesTheOriginal() {
        val fs = FakeFileOps("/sd/a.mp3" to "data")
        assertEquals(FileMover.Result.Moved, FileMover.move("/sd/a.mp3", "/data/t/a.mp3", fs))
        assertEquals(setOf("/data/t/a.mp3"), fs.files.keys)
        assertEquals("data", fs.files["/data/t/a.mp3"])
    }

    @Test fun neverOverwrites() {
        val fs = FakeFileOps("/sd/a.mp3" to "new", "/sd/b.mp3" to "keep")
        assertEquals(FileMover.Result.Failed(FileMover.Failure.TargetExists), FileMover.move("/sd/a.mp3", "/sd/b.mp3", fs))
        assertEquals("keep", fs.files["/sd/b.mp3"])
        assertEquals("new", fs.files["/sd/a.mp3"])
    }

    @Test fun aDamagedCopyKeepsTheOriginalAndRemovesTheCopy() {
        val fs = FakeFileOps("/sd/a.mp3" to "data").apply { corruptCopies = true }
        assertEquals(FileMover.Result.Failed(FileMover.Failure.VerifyFailed), FileMover.move("/sd/a.mp3", "/data/a.mp3", fs))
        assertEquals(setOf("/sd/a.mp3"), fs.files.keys)
    }

    @Test fun aFailedCopyKeepsTheOriginal() {
        val fs = FakeFileOps("/sd/a.mp3" to "data").apply { failCopy = true }
        assertEquals(FileMover.Result.Failed(FileMover.Failure.CopyFailed), FileMover.move("/sd/a.mp3", "/data/a.mp3", fs))
        assertEquals(setOf("/sd/a.mp3"), fs.files.keys)
    }

    @Test fun aSourceThatCannotBeDeletedLeavesExactlyOneFile() {
        val fs = FakeFileOps("/sd/a.mp3" to "data").apply { undeletable += "/sd/a.mp3" }
        assertEquals(FileMover.Result.Failed(FileMover.Failure.DeleteFailed), FileMover.move("/sd/a.mp3", "/data/a.mp3", fs))
        assertEquals(setOf("/sd/a.mp3"), fs.files.keys)
    }

    @Test fun missingSource() {
        val fs = FakeFileOps()
        assertEquals(FileMover.Result.Failed(FileMover.Failure.SourceMissing), FileMover.move("/sd/a.mp3", "/sd/b.mp3", fs))
        assertFalse(fs.exists("/sd/b.mp3"))
        assertTrue(fs.files.isEmpty())
    }

    /** L-3: a power cut after the delete must not find the copy still in memory only. */
    @Test fun acrossVolumesTheNewFolderIsOnDiskBeforeTheOriginalGoes() {
        val log = mutableListOf<String>()
        val backing = FakeFileOps("/sd/a.mp3" to "data").apply { beforeChange = { log += it } }
        val fs = object : FileOps by backing {
            override fun syncDir(dir: String) { log += "sync $dir" }
        }
        assertEquals(FileMover.Result.Moved, FileMover.move("/sd/a.mp3", "/data/t/a.mp3", fs))
        assertEquals(listOf("sync /data/t", "delete /sd/a.mp3"), log.takeLast(2))
    }
}
