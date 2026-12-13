package de.yurtemre.sonora.shared.fileops

import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FileActionsTest {
    private val ok = FileOpContext(hasAccess = true, currentPath = null, transferRunning = false)
    private fun song(id: Long, path: String) =
        Song(id = id, title = "T$id", artist = "A", album = "Al", durationMs = 1000, filePath = path)

    private class Remaps : PathRemapper {
        val calls = mutableListOf<Map<String, String>>()
        var fail = false
        override suspend fun remap(oldToNew: Map<String, String>) {
            if (fail) error("db down")
            calls += oldToNew
        }
    }

    private fun actions(fs: FakeFileOps, remaps: Remaps = Remaps(), now: () -> Long = { 5L }) =
        FileActions(fs, TrashStore("/data/trash", fs, now), remaps)

    @Test fun guardOrderAndPlayingFile() {
        val paths = listOf("/m/a.mp3")
        assertEquals(Refusal.Empty, FileOpGuard.check(emptyList(), ok))
        assertEquals(Refusal.NoAccess, FileOpGuard.check(paths, ok.copy(hasAccess = false, transferRunning = true)))
        assertEquals(Refusal.TransferRunning, FileOpGuard.check(paths, ok.copy(transferRunning = true)))
        assertEquals(Refusal.Playing, FileOpGuard.check(paths, ok.copy(currentPath = "/m//a.mp3")))
        assertEquals(null, FileOpGuard.check(paths, ok.copy(currentPath = "/m/b.mp3")))
    }

    @Test fun renameMovesFilesAndRemapsOnce() = runTest {
        val fs = FakeFileOps("/m/a.mp3" to "x", "/m/a.cue" to "FILE \"a.mp3\" WAVE\n")
        val remaps = Remaps()
        val r = assertIs<RenameResult.Done>(actions(fs, remaps).rename(song(1, "/m/a.mp3"), "b", ok))
        assertEquals(mapOf("/m/a.mp3" to "/m/b.mp3", "/m/a.cue" to "/m/b.cue"), r.oldToNew)
        assertEquals(listOf(r.oldToNew), remaps.calls)
    }

    @Test fun renameIsRefusedForThePlayingSongAndWithoutAccessAndTouchesNothing() = runTest {
        val fs = FakeFileOps("/m/a.mp3" to "x")
        val remaps = Remaps()
        val a = actions(fs, remaps)
        assertEquals(RenameResult.Refused(Refusal.Playing), a.rename(song(1, "/m/a.mp3"), "b", ok.copy(currentPath = "/m/a.mp3")))
        assertEquals(RenameResult.Refused(Refusal.NoAccess), a.rename(song(1, "/m/a.mp3"), "b", ok.copy(hasAccess = false)))
        assertEquals(RenameResult.Refused(Refusal.TransferRunning), a.rename(song(1, "/m/a.mp3"), "b", ok.copy(transferRunning = true)))
        assertEquals(setOf("/m/a.mp3"), fs.files.keys)
        assertTrue(remaps.calls.isEmpty())
    }

    @Test fun renameRefusesVirtualCueTracksWithoutTouchingDisk() = runTest {
        val fs = FakeFileOps("/m/a.mp3" to "x", "/m/a.cue" to "FILE \"a.mp3\" WAVE\n")
        val remaps = Remaps()
        assertEquals(RenameResult.Refused(Refusal.VirtualTrack), actions(fs, remaps).rename(song(-5, "/m/a.mp3"), "b", ok))
        assertEquals(mapOf("/m/a.mp3" to "x", "/m/a.cue" to "FILE \"a.mp3\" WAVE\n"), fs.files)
        assertTrue(remaps.calls.isEmpty())
    }

    @Test fun renameOntoAnExistingNameChangesNothing() = runTest {
        val fs = FakeFileOps("/m/a.mp3" to "x", "/m/b.mp3" to "y")
        val remaps = Remaps()
        assertEquals(RenameResult.Problem(RenameProblem.TargetExists), actions(fs, remaps).rename(song(1, "/m/a.mp3"), "b", ok))
        assertEquals("y", fs.files["/m/b.mp3"])
        assertTrue(remaps.calls.isEmpty())
    }

    @Test fun aDatabaseFailureRestoresTheFileName() = runTest {
        val fs = FakeFileOps("/m/a.mp3" to "x")
        val remaps = Remaps().apply { fail = true }
        assertEquals(RenameResult.Failed, actions(fs, remaps).rename(song(1, "/m/a.mp3"), "b", ok))
        assertEquals(setOf("/m/a.mp3"), fs.files.keys)
    }

    @Test fun aDatabaseFailureRestoresRewrittenCueContentsAndFilePaths() = runTest {
        val originalCue = "PERFORMER \"X\"\nFILE \"a.flac\" WAVE\n  TRACK 01 AUDIO\n"
        val fs = FakeFileOps(
            "/m/a.flac" to "audio",
            "/m/a.cue" to originalCue,
            "/m/other.cue" to originalCue,
            "/m/a.lrc" to "[00:01.00]line",
        )
        val remaps = Remaps().apply { fail = true }
        assertEquals(RenameResult.Failed, actions(fs, remaps).rename(song(1, "/m/a.flac"), "b", ok))
        assertEquals(setOf("/m/a.flac", "/m/a.cue", "/m/other.cue", "/m/a.lrc"), fs.files.keys)
        assertEquals(originalCue, fs.files["/m/a.cue"])
        assertEquals(originalCue, fs.files["/m/other.cue"])
        assertEquals("[00:01.00]line", fs.files["/m/a.lrc"])
    }

    @Test fun deleteTrashesTheSongWithItsCueAndLyricsButNotTheSharedCover() {
        val fs = FakeFileOps(
            "/sd/m/a.mp3" to "x", "/sd/m/a.cue" to "c", "/sd/m/a.lrc" to "l", "/sd/m/a.txt" to "t",
            "/sd/m/folder.jpg" to "f", "/sd/m/b.mp3" to "y",
        )
        val r = assertIs<DeleteResult.Done>(actions(fs).delete(listOf(song(1, "/sd/m/a.mp3")), ok))
        assertEquals(1, r.entries.size)
        assertEquals(listOf("/sd/m/a.mp3", "/sd/m/a.cue", "/sd/m/a.lrc", "/sd/m/a.txt"), r.entries.single().files.map { it.originalPath })
        assertEquals(setOf("/sd/m/folder.jpg", "/sd/m/b.mp3"), fs.files.keys.filter { it.startsWith("/sd") }.toSet())
    }

    @Test fun deleteIsAllOrNothingOnRefusal() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "x", "/sd/m/b.mp3" to "y")
        val a = actions(fs)
        val songs = listOf(song(1, "/sd/m/a.mp3"), song(2, "/sd/m/b.mp3"))
        assertEquals(DeleteResult.Refused(Refusal.Playing), a.delete(songs, ok.copy(currentPath = "/sd/m/b.mp3")))
        assertEquals(DeleteResult.Refused(Refusal.NoAccess), a.delete(songs, ok.copy(hasAccess = false)))
        assertEquals(DeleteResult.Refused(Refusal.VirtualTrack), a.delete(listOf(song(-5, "/sd/m/a.mp3")), ok))
        assertEquals(setOf("/sd/m/a.mp3", "/sd/m/b.mp3"), fs.files.keys)
    }

    @Test fun undoRestoresTheFilesAndAnOccupiedPathGetsASuffix() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "x", "/sd/m/b.mp3" to "y")
        val a = actions(fs)
        val done = assertIs<DeleteResult.Done>(a.delete(listOf(song(1, "/sd/m/a.mp3"), song(2, "/sd/m/b.mp3")), ok))
        assertEquals(2, done.entries.size)
        assertEquals(RestoreResult.Done(mapOf("/sd/m/a.mp3" to "/sd/m/a.mp3")), a.restore(done.entries[0], ok))
        fs.files["/sd/m/b.mp3"] = "new"
        val r = assertIs<RestoreResult.Done>(a.restore(done.entries[1], ok))
        assertEquals("/sd/m/b (2).mp3", r.oldToNew.getValue("/sd/m/b.mp3"))
        assertEquals("new", fs.files["/sd/m/b.mp3"])
        assertNotNull(fs.files["/sd/m/b (2).mp3"])
    }

    @Test fun restoreNeedsAccessAndNoActiveTransfer() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "x")
        val a = actions(fs)
        val done = assertIs<DeleteResult.Done>(a.delete(listOf(song(1, "/sd/m/a.mp3")), ok))
        assertEquals(RestoreResult.Failed, a.restore(done.entries.single(), ok.copy(hasAccess = false)))
        assertEquals(RestoreResult.Failed, a.restore(done.entries.single(), ok.copy(transferRunning = true)))
        assertTrue("/sd/m/a.mp3" !in fs.files)
    }
}
