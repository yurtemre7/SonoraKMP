package de.yurtemre.sonora.shared.fileops

import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MoveTest {
    private val ok = FileOpContext(hasAccess = true, currentPath = null, transferRunning = false)
    private fun song(id: Long, path: String) =
        Song(id = id, title = "T$id", artist = "A", album = "Al", durationMs = 1000, filePath = path)

    private fun ready(r: MovePlanResult) = assertIs<MovePlanResult.Ready>(r).plan

    private class Remaps : PathRemapper {
        val calls = mutableListOf<Map<String, String>>()
        var fail = false
        override suspend fun remap(oldToNew: Map<String, String>) {
            if (fail) error("db down")
            calls += oldToNew
        }
    }

    @Test fun planTakesCueAndSameNameCoverAndTheFolderCoverWhenAlone() {
        val fs = FakeFileOps(
            "/sd/a/x.flac" to "audio", "/sd/a/x.cue" to "FILE \"x.flac\" WAVE\n", "/sd/a/x.jpg" to "i",
            "/sd/a/folder.jpg" to "f",
        ).apply { dirs += "/sd/b" }
        val plan = ready(MovePlanner.plan(listOf("/sd/a/x.flac"), "/sd/b", fs))
        assertEquals(
            listOf("/sd/a/x.flac" to "/sd/b/x.flac", "/sd/a/x.cue" to "/sd/b/x.cue", "/sd/a/x.jpg" to "/sd/b/x.jpg", "/sd/a/folder.jpg" to "/sd/b/folder.jpg"),
            plan.steps.map { it.from to it.to },
        )
        assertTrue(plan.cueFixes.isEmpty())
    }

    @Test fun sharedFolderCoverStaysWhenAnotherSongStaysBehind() {
        val fs = FakeFileOps("/sd/a/x.mp3" to "1", "/sd/a/y.mp3" to "2", "/sd/a/folder.jpg" to "f").apply { dirs += "/sd/b" }
        val one = ready(MovePlanner.plan(listOf("/sd/a/x.mp3"), "/sd/b", fs))
        assertEquals(listOf("/sd/a/x.mp3"), one.steps.map { it.from })
        val both = ready(MovePlanner.plan(listOf("/sd/a/x.mp3", "/sd/a/y.mp3"), "/sd/b", fs))
        assertEquals(listOf("/sd/a/x.mp3", "/sd/a/y.mp3", "/sd/a/folder.jpg"), both.steps.map { it.from }.let { l -> l.filter { it.endsWith(".mp3") } + l.filter { it.endsWith(".jpg") } })
        assertEquals(1, both.steps.count { it.from.endsWith("folder.jpg") })
    }

    @Test fun collisionGetsANumberAndSidecarsFollowTheNewName() {
        val fs = FakeFileOps(
            "/sd/a/x.flac" to "new", "/sd/a/x.cue" to "FILE \"x.flac\" WAVE\n", "/sd/b/x.flac" to "keep",
        ).apply { dirs += "/sd/b" }
        val plan = ready(MovePlanner.plan(listOf("/sd/a/x.flac"), "/sd/b", fs))
        assertEquals(listOf("/sd/a/x.flac" to "/sd/b/x (2).flac", "/sd/a/x.cue" to "/sd/b/x (2).cue"), plan.steps.map { it.from to it.to })
        assertEquals(listOf(CueFix("/sd/b/x (2).cue", "x.flac", "x (2).flac")), plan.cueFixes)
        val map = MoveExecutor.run(plan, fs)
        assertEquals(2, map?.size)
        assertEquals("keep", fs.files["/sd/b/x.flac"]) // never overwritten
        assertEquals("new", fs.files["/sd/b/x (2).flac"])
        assertEquals("FILE \"x (2).flac\" WAVE\n", fs.files["/sd/b/x (2).cue"])
    }

    @Test fun twoSongsWithTheSameNameGetDifferentTargets() {
        val fs = FakeFileOps("/sd/a/x.mp3" to "1", "/sd/c/x.mp3" to "2").apply { dirs += "/sd/b" }
        val plan = ready(MovePlanner.plan(listOf("/sd/a/x.mp3", "/sd/c/x.mp3"), "/sd/b", fs))
        assertEquals(listOf("/sd/b/x.mp3", "/sd/b/x (2).mp3"), plan.steps.map { it.to })
    }

    @Test fun refusesSameFolderMissingDestinationAndMissingSource() {
        val fs = FakeFileOps("/sd/a/x.mp3" to "1").apply { dirs += "/sd/b"; dirs += "/sd/a" }
        assertEquals(MovePlanResult.Refused(MoveProblem.SameFolder), MovePlanner.plan(listOf("/sd/a/x.mp3"), "/sd/a", fs))
        assertEquals(MovePlanResult.Refused(MoveProblem.DestinationMissing), MovePlanner.plan(listOf("/sd/a/x.mp3"), "/sd/nope", fs))
        assertEquals(MovePlanResult.Refused(MoveProblem.SourceMissing), MovePlanner.plan(listOf("/sd/a/gone.mp3"), "/sd/b", fs))
    }

    @Test fun songsAlreadyInTheDestinationAreLeftOut() {
        val fs = FakeFileOps("/sd/a/x.mp3" to "1", "/sd/b/y.mp3" to "2").apply { dirs += "/sd/b" }
        val plan = ready(MovePlanner.plan(listOf("/sd/a/x.mp3", "/sd/b/y.mp3"), "/sd/b", fs))
        assertEquals(listOf("/sd/a/x.mp3"), plan.steps.map { it.from })
    }

    @Test fun acrossVolumesCopiesVerifiesAndOnlyThenDeletes() {
        val fs = FakeFileOps("/sd/a/x.mp3" to "audio").apply { dirs += "/data/b" }
        val plan = ready(MovePlanner.plan(listOf("/sd/a/x.mp3"), "/data/b", fs))
        assertEquals(mapOf("/sd/a/x.mp3" to "/data/b/x.mp3"), MoveExecutor.run(plan, fs))
        assertEquals(setOf("/data/b/x.mp3"), fs.files.keys)
    }

    @Test fun aDamagedCopyHalfwayPutsEverythingBack() {
        // The first file renames fine on its volume; the second needs a copy, which is damaged.
        val fs = FakeFileOps("/sd/a/x.mp3" to "1", "/sd/a/x.cue" to "c").apply { dirs += "/sd/b" }
        val plan = ready(MovePlanner.plan(listOf("/sd/a/x.mp3"), "/sd/b", fs))
        // Same volume: force the cue move to fail on its rename, then the copy to be damaged.
        fs.failRenameOn = 2
        fs.corruptCopies = true
        assertNull(MoveExecutor.run(plan, fs))
        assertEquals(setOf("/sd/a/x.mp3", "/sd/a/x.cue"), fs.files.keys)
        assertEquals("1", fs.files["/sd/a/x.mp3"])
    }

    @Test fun aCueRewriteFailureUndoesTheMoves() {
        val fs = FakeFileOps("/sd/a/x.flac" to "new", "/sd/a/x.cue" to "FILE \"x.flac\" WAVE\n", "/sd/b/x.flac" to "keep")
            .apply { dirs += "/sd/b" }
        val plan = ready(MovePlanner.plan(listOf("/sd/a/x.flac"), "/sd/b", fs))
        fs.failWrites = true
        assertNull(MoveExecutor.run(plan, fs))
        assertEquals(setOf("/sd/a/x.flac", "/sd/a/x.cue", "/sd/b/x.flac"), fs.files.keys)
        assertEquals("keep", fs.files["/sd/b/x.flac"])
    }

    @Test fun actionRefusesPlayingNoAccessAndVirtualWithoutTouchingFiles() = runTest {
        val fs = FakeFileOps("/sd/a/x.mp3" to "1").apply { dirs += "/sd/b" }
        val remaps = Remaps()
        val a = FileActions(fs, TrashStore("/data/trash", fs, { 1L }), remaps)
        val s = song(1, "/sd/a/x.mp3")
        assertEquals(MoveResult.Refused(Refusal.Playing), a.move(listOf(s), "/sd/b", ok.copy(currentPath = "/sd/a/x.mp3")))
        assertEquals(MoveResult.Refused(Refusal.NoAccess), a.move(listOf(s), "/sd/b", ok.copy(hasAccess = false)))
        assertEquals(MoveResult.Refused(Refusal.TransferRunning), a.move(listOf(s), "/sd/b", ok.copy(transferRunning = true)))
        assertEquals(MoveResult.Refused(Refusal.VirtualTrack), a.move(listOf(song(-3, "/sd/a/x.mp3")), "/sd/b", ok))
        assertEquals(setOf("/sd/a/x.mp3"), fs.files.keys)
        assertTrue(remaps.calls.isEmpty())
    }

    @Test fun actionMovesAndRemapsOnce() = runTest {
        val fs = FakeFileOps("/sd/a/x.mp3" to "1", "/sd/a/x.cue" to "c").apply { dirs += "/sd/b" }
        val remaps = Remaps()
        val a = FileActions(fs, TrashStore("/data/trash", fs, { 1L }), remaps)
        val r = assertIs<MoveResult.Done>(a.move(listOf(song(1, "/sd/a/x.mp3")), "/sd/b", ok))
        assertEquals(mapOf("/sd/a/x.mp3" to "/sd/b/x.mp3", "/sd/a/x.cue" to "/sd/b/x.cue"), r.oldToNew)
        assertEquals(listOf(r.oldToNew), remaps.calls)
    }

    @Test fun aDatabaseFailureMovesTheFilesBack() = runTest {
        val fs = FakeFileOps("/sd/a/x.mp3" to "1").apply { dirs += "/sd/b" }
        val remaps = Remaps().apply { fail = true }
        val a = FileActions(fs, TrashStore("/data/trash", fs, { 1L }), remaps)
        assertEquals(MoveResult.Failed, a.move(listOf(song(1, "/sd/a/x.mp3")), "/sd/b", ok))
        assertEquals(setOf("/sd/a/x.mp3"), fs.files.keys)
    }

    @Test fun aDatabaseFailureRestoresRewrittenCueContentsAndMovesFilesBack() = runTest {
        val originalCue = "FILE \"x.flac\" WAVE\n"
        val fs = FakeFileOps(
            "/sd/a/x.flac" to "new",
            "/sd/a/x.cue" to originalCue,
            "/sd/a/x.lrc" to "[00:01.00]hi",
            "/sd/b/x.flac" to "keep",
        ).apply { dirs += "/sd/b" }
        val remaps = Remaps().apply { fail = true }
        val a = FileActions(fs, TrashStore("/data/trash", fs, { 1L }), remaps)
        assertEquals(MoveResult.Failed, a.move(listOf(song(1, "/sd/a/x.flac")), "/sd/b", ok))
        assertEquals(setOf("/sd/a/x.flac", "/sd/a/x.cue", "/sd/a/x.lrc", "/sd/b/x.flac"), fs.files.keys)
        assertEquals(originalCue, fs.files["/sd/a/x.cue"])
        assertEquals("[00:01.00]hi", fs.files["/sd/a/x.lrc"])
        assertEquals("keep", fs.files["/sd/b/x.flac"])
    }
}
