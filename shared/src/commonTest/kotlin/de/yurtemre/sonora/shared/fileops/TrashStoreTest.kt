package de.yurtemre.sonora.shared.fileops

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrashStoreTest {
    private val day = 24L * 60 * 60 * 1000
    private var now = 1_000L
    private fun store(fs: FakeFileOps) = TrashStore("/data/trash", fs, { now })

    @Test fun trashMovesAudioAndCueIntoOneItem() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "audio", "/sd/m/a.cue" to "cue")
        val s = store(fs)
        val e = assertNotNull(s.trash(listOf("/sd/m/a.mp3", "/sd/m/a.cue")))
        assertEquals("a.mp3", e.title)
        assertEquals("/sd/m/a.mp3", e.audioPath)
        assertTrue("/sd/m/a.mp3" !in fs.files && "/sd/m/a.cue" !in fs.files)
        assertEquals(listOf(e), s.list())
        assertEquals(8L, e.sizeBytes)
    }

    @Test fun restorePutsFilesBackAndRemovesTheItem() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "audio", "/sd/m/a.cue" to "cue")
        val s = store(fs)
        val e = assertNotNull(s.trash(listOf("/sd/m/a.mp3", "/sd/m/a.cue")))
        val r = assertIs<TrashStore.Restored.Ok>(s.restore(e.id))
        assertEquals(mapOf("/sd/m/a.mp3" to "/sd/m/a.mp3", "/sd/m/a.cue" to "/sd/m/a.cue"), r.oldToNew)
        assertEquals("audio", fs.files["/sd/m/a.mp3"])
        assertEquals(emptyList(), s.list())
        assertTrue(fs.files.keys.none { it.startsWith("/data/trash") })
    }

    @Test fun restoreNeverOverwritesATakenPath() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "old")
        val s = store(fs)
        val e = assertNotNull(s.trash(listOf("/sd/m/a.mp3")))
        fs.files["/sd/m/a.mp3"] = "a new file"
        val r = assertIs<TrashStore.Restored.Ok>(s.restore(e.id))
        assertEquals(mapOf("/sd/m/a.mp3" to "/sd/m/a (2).mp3"), r.oldToNew)
        assertEquals("a new file", fs.files["/sd/m/a.mp3"])
        assertEquals("old", fs.files["/sd/m/a (2).mp3"])
    }

    @Test fun failedTrashPutsEverythingBack() {
        // The audio goes to the trash, then the cue cannot leave its place: the audio must come back.
        val fs = FakeFileOps("/sd/m/a.mp3" to "audio", "/sd/m/a.cue" to "cue").apply { undeletable += "/sd/m/a.cue" }
        val s = store(fs)
        assertNull(s.trash(listOf("/sd/m/a.mp3", "/sd/m/a.cue")))
        assertEquals(setOf("/sd/m/a.mp3", "/sd/m/a.cue"), fs.files.keys)
    }

    /** The audio is in the trash, the cue can't follow and the audio can't go back: it must stay within reach. */
    @Test fun aFileThatCannotGoBackStaysInRecentlyDeleted() {
        val backing = FakeFileOps("/sd/m/a.mp3" to "audio", "/sd/m/a.cue" to "cue").apply { undeletable += "/sd/m/a.cue" }
        var broken = true
        val fs = object : FileOps by backing {
            override fun copy(from: String, to: String): Boolean =
                if (broken && from.startsWith("/data/trash/")) false else backing.copy(from, to)
        }
        val s = TrashStore("/data/trash", fs, { now })
        assertNull(s.trash(listOf("/sd/m/a.mp3", "/sd/m/a.cue")))
        val item = s.list().single()
        assertEquals("/sd/m/a.mp3" to 1, item.audioPath to item.files.size)
        broken = false
        assertIs<TrashStore.Restored.Ok>(s.restore(item.id))
        assertEquals(mapOf("/sd/m/a.mp3" to "audio", "/sd/m/a.cue" to "cue"), backing.files.toMap())
    }

    @Test fun anUnwritableNoteDeletesNothing() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "audio").apply { failWrites = true }
        assertNull(store(fs).trash(listOf("/sd/m/a.mp3")))
        assertEquals(setOf("/sd/m/a.mp3"), fs.files.keys)
        assertEquals(emptyList(), fs.listNames("/data/trash"))
    }

    /** L-4: whenever the app ends during a delete, the song is in its folder or in Recently deleted. */
    @Test fun theEndOfTheAppDuringADeleteLosesNoSong() {
        for (last in 1..8) {
            val fs = FakeFileOps("/sd/m/a.mp3" to "audio", "/sd/m/a.cue" to "cue")
            var changes = 0
            fs.beforeChange = { if (++changes == last) error("the app ends") }
            runCatching { store(fs).trash(listOf("/sd/m/a.mp3", "/sd/m/a.cue")) }
            fs.beforeChange = {}
            val next = store(fs)
            next.list().forEach { assertIs<TrashStore.Restored.Ok>(next.restore(it.id)) }
            assertEquals("audio", fs.files["/sd/m/a.mp3"], "ended at change $last")
            assertEquals("cue", fs.files["/sd/m/a.cue"], "ended at change $last")
        }
    }

    @Test fun aRestoreThatWasCutOffCanBeFinished() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "audio", "/sd/m/a.cue" to "cue")
        val e = assertNotNull(store(fs).trash(listOf("/sd/m/a.mp3", "/sd/m/a.cue")))
        fs.beforeChange = { if (it.startsWith("copy") && it.endsWith("a.cue")) error("the app ends") }
        runCatching { store(fs).restore(e.id) }
        fs.beforeChange = {}
        assertTrue("/sd/m/a.mp3" in fs.files && "/sd/m/a.cue" !in fs.files)
        assertIs<TrashStore.Restored.Ok>(store(fs).restore(e.id))
        assertEquals("cue", fs.files["/sd/m/a.cue"])
        assertTrue(fs.files.keys.none { it.startsWith("/data/trash") })
    }

    @Test fun whatACutOffDeleteLeftBehindExpiresToo() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "audio")
        fs.beforeChange = { error("the app ends") }
        runCatching { store(fs).trash(listOf("/sd/m/a.mp3")) }
        fs.beforeChange = {}
        assertEquals(emptyList(), store(fs).list())
        now += 31 * day
        store(fs).purgeExpired()
        assertEquals(emptyList(), fs.listNames("/data/trash"))
    }

    @Test fun purgeRemovesOnlyExpiredItems() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "a", "/sd/m/b.mp3" to "b")
        val s = store(fs)
        val a = assertNotNull(s.trash(listOf("/sd/m/a.mp3")))
        now += 20 * day
        val b = assertNotNull(s.trash(listOf("/sd/m/b.mp3")))
        now += 11 * day // a is 31 days old, b 11
        assertEquals(1, s.purgeExpired())
        assertEquals(listOf(b.id), s.list().map { it.id })
        assertNull(s.get(a.id))
        assertTrue(fs.files.keys.none { it.startsWith("/data/trash/${a.id}/") })
    }

    @Test fun deleteNowAndEmptyAll() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "a", "/sd/m/b.mp3" to "b")
        val s = store(fs)
        val a = assertNotNull(s.trash(listOf("/sd/m/a.mp3")))
        now++
        assertNotNull(s.trash(listOf("/sd/m/b.mp3")))
        assertTrue(s.delete(a.id))
        assertEquals(1, s.list().size)
        assertEquals(1, s.emptyAll())
        assertTrue(fs.files.isEmpty())
    }

    @Test fun twoItemsInTheSameMillisecondGetDifferentIds() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "a", "/sd/m/b.mp3" to "b")
        val s = store(fs)
        val a = assertNotNull(s.trash(listOf("/sd/m/a.mp3")))
        val b = assertNotNull(s.trash(listOf("/sd/m/b.mp3")))
        assertTrue(a.id != b.id)
        assertEquals(2, s.list().size)
    }

    @Test fun restoreOfAnItemWhoseFilesAreGoneIsMissing() {
        val fs = FakeFileOps("/sd/m/a.mp3" to "a")
        val s = store(fs)
        val e = assertNotNull(s.trash(listOf("/sd/m/a.mp3")))
        fs.files.keys.filter { it.endsWith("0-a.mp3") }.forEach { fs.files.remove(it) }
        assertEquals(TrashStore.Restored.Missing, s.restore(e.id))
        assertEquals(TrashStore.Restored.Missing, s.restore("nope"))
    }

    @Test fun copyInKeepsTheOriginalUntilTheCallerRemovesIt() {
        val fs = FakeFileOps("/m/a.mp3" to "AAA")
        val s = store(fs)
        val e = assertNotNull(s.copyIn("/m/a.mp3"))
        assertTrue(fs.exists("/m/a.mp3"))
        assertEquals(listOf(e), s.list())
        fs.delete("/m/a.mp3")
        assertIs<TrashStore.Restored.Ok>(s.restore(e.id))
        assertTrue(fs.exists("/m/a.mp3"))
        assertNull(s.copyIn("/m/missing.mp3"))
    }

    @Test fun copyInCanReadTheBytesFromAnotherPlace() {
        val fs = FakeFileOps("/tmp/copy" to "old lyrics")
        val s = store(fs)
        val e = assertNotNull(s.copyIn("/sd/m/a.lrc", from = "/tmp/copy"))
        assertEquals("a.lrc", e.title)
        assertIs<TrashStore.Restored.Ok>(s.restore(e.id))
        assertEquals("old lyrics", fs.files["/sd/m/a.lrc"])
    }
}
