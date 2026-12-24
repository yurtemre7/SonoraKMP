package de.yurtemre.sonora.shared.fileops

import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** D-136: a move that ends early, for whatever reason, never leaves a song without what the user attached to it. */
class InterruptedMoveTest {
    private class AppEnded : Error()

    private class MemoryJournal : MoveJournal {
        val plans = linkedMapOf<String, MovePlan>()
        var failSave = false
        override fun save(id: String, plan: MovePlan): Boolean = if (failSave) false else { plans[id] = plan; true }
        override fun remove(id: String) { plans -= id }
        override fun pending() = plans.toMap()
    }

    private val ok = FileOpContext(hasAccess = true, currentPath = null, transferRunning = false)
    private val journal = MemoryJournal()
    private val followed = linkedMapOf<String, String>()
    private var remap: suspend (Map<String, String>) -> Unit = { followed += it }

    private fun actions(fs: FileOps) = FileActions(fs, TrashStore("/data/trash", fs, { 1L }), { remap(it) }, journal)
    private fun song(path: String) =
        Song(id = 1, title = "T", artist = "A", album = "Al", durationMs = 1000, filePath = path)
    private fun songs(vararg names: String) = names.map { song("/sd/a/$it.mp3") }

    /** Three songs on the card; [to] decides whether the move renames or copies. */
    private fun card(to: String) = FakeFileOps("/sd/a/1.mp3" to "one", "/sd/a/2.mp3" to "two", "/sd/a/3.mp3" to "three")
        .apply { dirs += "/sd/a"; dirs += to }

    private suspend fun endAppAt(fs: FakeFileOps, change: String, to: String) {
        fs.beforeChange = { if (it == change) throw AppEnded() }
        assertFailsWith<AppEnded> { actions(fs).move(songs("1", "2", "3"), to, ok) }
        fs.beforeChange = {}
    }

    @Test fun songsMovedBeforeTheAppEndedKeepTheirData() = runTest {
        val fs = card("/sd/b")
        endAppAt(fs, "rename /sd/a/3.mp3", "/sd/b")
        assertTrue(followed.isEmpty())
        val report = actions(fs).settleMoves().single()
        assertEquals(mapOf("/sd/a/1.mp3" to "/sd/b/1.mp3", "/sd/a/2.mp3" to "/sd/b/2.mp3"), followed)
        assertEquals(2 to 3, report.moved to report.total)
        assertEquals(setOf("/sd/b/1.mp3", "/sd/b/2.mp3", "/sd/a/3.mp3"), fs.files.keys)
        assertTrue(journal.plans.isEmpty())
    }

    @Test fun aHalfCopiedSongIsNeverTakenForTheSong() = runTest {
        val fs = card("/data/b")
        endAppAt(fs, "copy /sd/a/2.mp3", "/data/b")
        assertTrue("/data/b/2.mp3" !in fs.files) // no scan can pick up a cut-off file under its real name
        actions(fs).settleMoves()
        assertEquals(mapOf("/sd/a/1.mp3" to "/data/b/1.mp3"), followed)
        assertEquals(mapOf("/data/b/1.mp3" to "one", "/sd/a/2.mp3" to "two", "/sd/a/3.mp3" to "three"), fs.files.toMap())
    }

    @Test fun aSongCopiedButNotYetRemovedIsFinished() = runTest {
        val fs = card("/data/b")
        endAppAt(fs, "delete /sd/a/1.mp3", "/data/b")
        assertEquals("one", fs.files["/data/b/1.mp3"])
        actions(fs).settleMoves()
        assertEquals(mapOf("/sd/a/1.mp3" to "/data/b/1.mp3"), followed)
        assertEquals(setOf("/data/b/1.mp3", "/sd/a/2.mp3", "/sd/a/3.mp3"), fs.files.keys)
    }

    @Test fun twoDifferentFilesAreBothLeftAlone() = runTest {
        val fs = card("/data/b")
        endAppAt(fs, "delete /sd/a/1.mp3", "/data/b")
        fs.files["/data/b/1.mp3"] = "somebody else's"
        actions(fs).settleMoves()
        assertTrue(followed.isEmpty())
        assertEquals("one", fs.files["/sd/a/1.mp3"])
        assertEquals("somebody else's", fs.files["/data/b/1.mp3"])
    }

    @Test fun aCueSheetOfAnInterruptedMoveNamesItsSongAgain() = runTest {
        val fs = FakeFileOps("/sd/a/x.flac" to "new", "/sd/a/x.cue" to "FILE \"x.flac\" WAVE\n", "/sd/b/x.flac" to "keep")
            .apply { dirs += "/sd/b" }
        remap = { throw AppEnded() }
        assertFailsWith<AppEnded> { actions(fs).move(listOf(song("/sd/a/x.flac")), "/sd/b", ok) }
        fs.files["/sd/b/x (2).cue"] = "FILE \"x.flac\" WAVE\n" // as if it ended before the sheet was rewritten
        remap = { followed += it }
        actions(fs).settleMoves()
        assertEquals("FILE \"x (2).flac\" WAVE\n", fs.files["/sd/b/x (2).cue"])
        assertEquals("/sd/b/x (2).flac", followed["/sd/a/x.flac"])
    }

    @Test fun aMoveToACardThatIsOutIsSettledWhenTheCardIsBack() = runTest {
        val fs = card("/data/b")
        endAppAt(fs, "copy /sd/a/3.mp3", "/data/b")
        val onCard = fs.files.filterKeys { it.startsWith("/data/") }
        onCard.keys.forEach { fs.files.remove(it) }; fs.dirs -= "/data/b"
        assertTrue(actions(fs).settleMoves().isEmpty())
        assertTrue(followed.isEmpty())
        fs.files += onCard; fs.dirs += "/data/b"
        assertEquals(2, actions(fs).settleMoves().single().moved)
        assertEquals(setOf("/sd/a/1.mp3", "/sd/a/2.mp3"), followed.keys)
        assertTrue(journal.plans.isEmpty())
    }

    @Test fun leavingTheScreenDoesNotStopTheMove() = runTest {
        val fs = card("/sd/b")
        val inDatabase = CompletableDeferred<Unit>()
        val leave = CompletableDeferred<Unit>()
        remap = { inDatabase.complete(Unit); leave.await(); yield(); followed += it }
        val screen = launch { actions(fs).move(songs("1", "2", "3"), "/sd/b", ok) }
        inDatabase.await()
        screen.cancel()
        leave.complete(Unit)
        screen.join()
        assertEquals(3, followed.size)
        assertEquals(setOf("/sd/b/1.mp3", "/sd/b/2.mp3", "/sd/b/3.mp3"), fs.files.keys)
    }

    @Test fun aSongThatCannotGoBackKeepsItsData() = runTest {
        // The second song can't be copied, and the first can't return: its copy won't go away.
        val fs = card("/data/b").apply { undeletable += "/data/b/1.mp3" }
        fs.beforeChange = { if (it == "copy /sd/a/2.mp3") fs.failCopy = true }
        fs.undeletable += "/sd/a/2.mp3"
        val r = assertIs<MoveResult.Partial>(actions(fs).move(songs("1", "2", "3"), "/data/b", ok))
        assertEquals(1 to 3, r.moved to r.total)
        assertEquals(mapOf("/sd/a/1.mp3" to "/data/b/1.mp3"), followed)
    }

    @Test fun withoutANoteOfTheMoveNothingIsTouched() = runTest {
        val fs = card("/sd/b")
        journal.failSave = true
        assertEquals(MoveResult.Failed, actions(fs).move(songs("1"), "/sd/b", ok))
        assertEquals(setOf("/sd/a/1.mp3", "/sd/a/2.mp3", "/sd/a/3.mp3"), fs.files.keys)
    }

    @Test fun reportsProgressInSongs() = runTest {
        val seen = mutableListOf<Int>()
        actions(card("/sd/b")).move(songs("1", "2", "3"), "/sd/b", ok) { done, total -> assertEquals(3, total); seen += done }
        assertEquals(listOf(0, 1, 2, 3), seen)
    }
}
