package de.yurtemre.sonora.shared.fileops

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** D-121 decision table: channels are chosen by probe, All files access first, MediaStore only as a fallback. */
class FileAccessPolicyTest {
    private val denied = Probe(Probe.Outcome.Denied, "FileNotFoundException: open failed: EACCES", "EACCES")
    private val missing = Probe(Probe.Outcome.Missing, "FileNotFoundException: ENOENT", "ENOENT")

    /** Probes with fixed answers that record which were asked. */
    private class Fake(
        val fileRead: Probe = Probe.NOT_TRIED,
        val fileWrite: Probe = Probe.NOT_TRIED,
        val treeRead: Probe = Probe.NOT_TRIED,
        val treeWrite: Probe = Probe.NOT_TRIED,
        val mediaRead: Probe = Probe.NOT_TRIED,
        val mediaWrite: Probe = Probe.NOT_TRIED,
    ) : AccessProbes {
        val asked = mutableListOf<String>()
        override fun fileRead() = fileRead.also { asked += "fileRead" }
        override fun fileWrite() = fileWrite.also { asked += "fileWrite" }
        override fun treeRead() = treeRead.also { asked += "treeRead" }
        override fun treeWrite() = treeWrite.also { asked += "treeWrite" }
        override fun mediaRead() = mediaRead.also { asked += "mediaRead" }
        override fun mediaWrite() = mediaWrite.also { asked += "mediaWrite" }
    }

    private fun read(f: AccessFacts, p: AccessProbes) = FileAccessPolicy.decideRead(f, p)
    private fun write(f: AccessFacts, p: AccessProbes) = FileAccessPolicy.decideWrite(f, p)
    private val direct = AccessDecision.Ready(AccessChannel.DirectFile)

    @Test fun ownersCaseApi37AllFilesGrantedPickedFolderSongIsDirectFileReadAndWriteWithNoPrompt() {
        // Pixel 10 Pro, Android 17, /storage/emulated/0/Music picked (read-only tree), indexed by MediaStore.
        val facts = AccessFacts(sdk = 37, allFilesGranted = true, treeCovers = true, treeWritable = false, mediaIndexed = true)
        val probes = Fake(fileRead = Probe.OK, fileWrite = Probe.OK, mediaRead = Probe.OK, mediaWrite = denied)
        assertEquals(direct, read(facts, probes))
        assertEquals(direct, write(facts, probes))
        // MediaStore is never even probed while All files access works: no system prompt can follow.
        assertTrue(probes.asked.none { it.startsWith("media") }, probes.asked.toString())
    }

    @Test fun api30PlusWithoutAllFilesAsksForItAndOffersMediaStoreAsFallback() {
        val facts = AccessFacts(sdk = 37, mediaIndexed = true, treeCovers = true, treeWritable = false)
        val probes = Fake(fileRead = Probe.OK, fileWrite = denied, mediaWrite = denied)
        assertEquals(direct, read(facts, probes)) // READ_MEDIA_AUDIO lets File read
        assertEquals(AccessDecision.NeedsGrant(AccessGrant.AllFiles, AccessChannel.MediaStore), write(facts, probes))
        // Not indexed: nothing to fall back to.
        assertEquals(AccessDecision.NeedsGrant(AccessGrant.AllFiles), write(facts.copy(mediaIndexed = false), probes))
    }

    @Test fun api30PlusWithoutAllFilesUsesAGrantedMediaStoreWriteOrAWritableTree() {
        val facts = AccessFacts(sdk = 34, mediaIndexed = true)
        assertEquals(AccessDecision.Ready(AccessChannel.MediaStore), write(facts, Fake(fileWrite = denied, mediaWrite = Probe.OK)))
        val tree = AccessFacts(sdk = 34, treeCovers = true, treeWritable = true, mediaIndexed = true)
        val probes = Fake(fileWrite = denied, treeWrite = Probe.OK, mediaWrite = Probe.OK)
        assertEquals(AccessDecision.Ready(AccessChannel.SafTree), write(tree, probes))
        assertTrue("mediaWrite" !in probes.asked)
    }

    @Test fun pickedFolderSongReadsThroughTheTreeWithoutAnyFilePermission() {
        val facts = AccessFacts(sdk = 37, treeCovers = true)
        assertEquals(AccessDecision.Ready(AccessChannel.SafTree), read(facts, Fake(fileRead = denied, treeRead = Probe.OK)))
    }

    @Test fun grantedButNotEffectiveOffersRestart() {
        val facts = AccessFacts(sdk = 37, allFilesGranted = true)
        val probes = Fake(fileRead = denied, fileWrite = denied)
        assertEquals(AccessDecision.NeedsGrant(AccessGrant.RestartToApply), read(facts, probes))
        assertEquals(AccessDecision.NeedsGrant(AccessGrant.RestartToApply), write(facts, probes))
        assertEquals(TagProblem.Kind.RestartToApply, FileAccessPolicy.problemOf(write(facts, probes))?.kind)
    }

    @Test fun allFilesReadableButNotWritableAsksForATree() {
        val facts = AccessFacts(sdk = 33, allFilesGranted = true)
        assertEquals(AccessDecision.NeedsGrant(AccessGrant.SafTree), write(facts, Fake(fileRead = Probe.OK, fileWrite = denied)))
    }

    @Test fun readOnlyVolumeIsAnIoErrorWithDetail() {
        val erofs = Probe(Probe.Outcome.Failed, "FileNotFoundException: EROFS", "EROFS")
        val d = write(AccessFacts(sdk = 37, allFilesGranted = true), Fake(fileRead = Probe.OK, fileWrite = erofs)) as AccessDecision.Blocked
        assertEquals(TagProblem.Kind.IoError, d.problem.kind)
        assertTrue(d.problem.detail!!.contains("EROFS"))
    }

    @Test fun missingFilesAreMissingNotNoAccess() {
        val facts = AccessFacts(sdk = 37, allFilesGranted = true)
        assertEquals(TagProblem.Kind.Missing, (read(facts, Fake(fileRead = missing)) as AccessDecision.Blocked).problem.kind)
        assertEquals(TagProblem.Kind.Missing, (write(facts, Fake(fileWrite = missing)) as AccessDecision.Blocked).problem.kind)
    }

    @Test fun cueVirtualTracksAreBlocked() {
        val facts = AccessFacts(sdk = 37, allFilesGranted = true, virtual = true)
        val probes = Fake(fileRead = Probe.OK, fileWrite = Probe.OK)
        assertEquals(TagProblem.Kind.VirtualTrack, (read(facts, probes) as AccessDecision.Blocked).problem.kind)
        assertEquals(TagProblem.Kind.VirtualTrack, (write(facts, probes) as AccessDecision.Blocked).problem.kind)
        assertTrue(probes.asked.isEmpty())
    }

    @Test fun api29() {
        // Legacy storage with WRITE: the file itself.
        assertEquals(direct, write(AccessFacts(sdk = 29, legacyWriteGranted = true, legacyStorageActive = true), Fake(fileWrite = Probe.OK)))
        // No WRITE yet: ask for it; scoped storage can still use the per-file RecoverableSecurityException prompt.
        assertEquals(
            AccessDecision.NeedsGrant(AccessGrant.LegacyWrite, AccessChannel.MediaStore),
            write(AccessFacts(sdk = 29, mediaIndexed = true), Fake(fileWrite = denied, mediaWrite = denied)),
        )
        assertEquals(
            AccessDecision.NeedsGrant(AccessGrant.LegacyWrite),
            write(AccessFacts(sdk = 29, mediaIndexed = true, legacyStorageActive = true), Fake(fileWrite = denied)),
        )
        // WRITE held, scoped, indexed: the per-file prompt.
        assertEquals(
            AccessDecision.NeedsGrant(AccessGrant.MediaStoreWrite, AccessChannel.MediaStore),
            write(AccessFacts(sdk = 29, legacyWriteGranted = true, mediaIndexed = true), Fake(fileWrite = denied, mediaWrite = denied)),
        )
        // SD card with WRITE held: a tree.
        assertEquals(
            AccessDecision.NeedsGrant(AccessGrant.SafTree),
            write(AccessFacts(sdk = 29, legacyWriteGranted = true, legacyStorageActive = true), Fake(fileWrite = denied)),
        )
    }

    @Test fun api24To28() {
        assertEquals(direct, write(AccessFacts(sdk = 24, legacyWriteGranted = true), Fake(fileWrite = Probe.OK)))
        assertEquals(AccessDecision.NeedsGrant(AccessGrant.LegacyWrite), write(AccessFacts(sdk = 28), Fake(fileWrite = denied)))
        assertEquals(AccessDecision.NeedsGrant(AccessGrant.LegacyWrite), read(AccessFacts(sdk = 28), Fake(fileRead = denied)))
        // Removable SD card: WRITE doesn't reach it, a writable tree does.
        val sd = AccessFacts(sdk = 26, legacyWriteGranted = true, treeCovers = true, treeWritable = true)
        assertEquals(AccessDecision.Ready(AccessChannel.SafTree), write(sd, Fake(fileWrite = denied, treeWrite = Probe.OK)))
        assertEquals(AccessDecision.NeedsGrant(AccessGrant.SafTree), write(sd.copy(treeCovers = false, treeWritable = false), Fake(fileWrite = denied)))
    }

    @Test fun aTreeWithoutWriteIsNeverProbedForWrite() {
        val probes = Fake(fileWrite = denied, treeWrite = Probe.OK)
        write(AccessFacts(sdk = 26, legacyWriteGranted = true, treeCovers = true, treeWritable = false), probes)
        assertTrue("treeWrite" !in probes.asked)
    }
}
