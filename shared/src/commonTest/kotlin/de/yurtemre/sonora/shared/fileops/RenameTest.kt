package de.yurtemre.sonora.shared.fileops

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RenameTest {
    private fun ready(r: RenamePlanResult) = assertIs<RenamePlanResult.Ready>(r).plan

    @Test fun planKeepsExtensionAndTakesSameNameSidecars() {
        val fs = FakeFileOps(
            "/m/old.flac" to "audio", "/m/old.cue" to "FILE \"old.flac\" WAVE\n", "/m/old.jpg" to "img",
            "/m/folder.jpg" to "shared", "/m/x.cue" to "FILE \"old.flac\" WAVE\n",
        )
        val plan = ready(RenamePlanner.plan("/m/old.flac", " new ", fs))
        assertEquals(
            listOf("/m/old.flac" to "/m/new.flac", "/m/old.cue" to "/m/new.cue", "/m/old.jpg" to "/m/new.jpg"),
            plan.steps.map { it.from to it.to },
        )
        // The CUE that has another name keeps it but still gets its FILE line rewritten.
        assertEquals(listOf("/m/new.cue", "/m/x.cue"), plan.cues.sorted())
    }

    @Test fun runRenamesAndRewritesCueFileLines() {
        val fs = FakeFileOps("/m/old.flac" to "audio", "/m/old.cue" to "FILE \"old.flac\" WAVE\n", "/m/x.cue" to "FILE \"old.flac\" WAVE\n")
        val map = RenameExecutor.run(ready(RenamePlanner.plan("/m/old.flac", "new", fs)), fs)
        assertEquals(mapOf("/m/old.flac" to "/m/new.flac", "/m/old.cue" to "/m/new.cue"), map)
        assertEquals("audio", fs.files["/m/new.flac"])
        assertEquals("FILE \"new.flac\" WAVE\n", fs.files["/m/new.cue"])
        assertEquals("FILE \"new.flac\" WAVE\n", fs.files["/m/x.cue"])
        assertTrue("/m/old.flac" !in fs.files && "/m/old.cue" !in fs.files)
    }

    @Test fun neverOverwritesAnExistingFile() {
        val fs = FakeFileOps("/m/a.mp3" to "a", "/m/b.mp3" to "b")
        assertEquals(RenamePlanResult.Refused(RenameProblem.TargetExists), RenamePlanner.plan("/m/a.mp3", "b", fs))
        // A sidecar target in the way refuses the whole rename before anything moves.
        val fs2 = FakeFileOps("/m/a.mp3" to "a", "/m/a.cue" to "c", "/m/b.cue" to "other")
        assertEquals(RenamePlanResult.Refused(RenameProblem.TargetExists), RenamePlanner.plan("/m/a.mp3", "b", fs2))
        assertEquals("a", fs2.files["/m/a.mp3"])
    }

    @Test fun refusesBadNamesUnchangedAndMissing() {
        val fs = FakeFileOps("/m/a.mp3" to "a")
        assertEquals(RenamePlanResult.Refused(RenameProblem.InvalidName), RenamePlanner.plan("/m/a.mp3", "x/y", fs))
        assertEquals(RenamePlanResult.Refused(RenameProblem.Unchanged), RenamePlanner.plan("/m/a.mp3", "a", fs))
        assertEquals(RenamePlanResult.Refused(RenameProblem.SourceMissing), RenamePlanner.plan("/m/zzz.mp3", "q", fs))
    }

    @Test fun caseOnlyRenameIsAllowed() {
        val fs = FakeFileOps("/m/a.mp3" to "a")
        val plan = ready(RenamePlanner.plan("/m/a.mp3", "A", fs))
        assertEquals(mapOf("/m/a.mp3" to "/m/A.mp3"), RenameExecutor.run(plan, fs))
    }

    @Test fun failureHalfwayPutsEverythingBack() {
        val fs = FakeFileOps("/m/old.flac" to "audio", "/m/old.cue" to "FILE \"old.flac\" WAVE\n", "/m/old.jpg" to "img")
        val plan = ready(RenamePlanner.plan("/m/old.flac", "new", fs))
        fs.failRenameOn = 3 // audio and cue renamed, the cover fails
        assertNull(RenameExecutor.run(plan, fs))
        assertEquals(setOf("/m/old.flac", "/m/old.cue", "/m/old.jpg"), fs.files.keys)
        assertEquals("FILE \"old.flac\" WAVE\n", fs.files["/m/old.cue"])
    }

    @Test fun cueRewriteFailureRollsBackTheRenames() {
        val fs = FakeFileOps("/m/old.flac" to "audio", "/m/old.cue" to "FILE \"old.flac\" WAVE\n")
        val plan = ready(RenamePlanner.plan("/m/old.flac", "new", fs))
        fs.failWrites = true
        assertNull(RenameExecutor.run(plan, fs))
        assertEquals(setOf("/m/old.flac", "/m/old.cue"), fs.files.keys)
    }
}
