package de.yurtemre.sonora.shared.fileops

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** D-121 path mapping: aliases, other users, volume UUID case, tree coverage. */
class StoragePathsTest {
    private val u0 = "/storage/emulated/0"
    private val u10 = "/storage/emulated/10"

    @Test fun aliasesMapToThePrimaryRootOfTheCurrentUser() {
        assertEquals("$u0/Music/a.flac", StoragePaths.canonical("/sdcard/Music/a.flac", u0))
        assertEquals("$u0/Music/a.flac", StoragePaths.canonical("/storage/self/primary/Music/a.flac", u0))
        assertEquals("$u0/Music/a.flac", StoragePaths.canonical("/mnt/sdcard/Music/a.flac", u0))
        assertEquals("$u10/Music/a.flac", StoragePaths.canonical("/sdcard/Music/a.flac", u10))
        assertEquals("$u10", StoragePaths.canonical("/sdcard", u10))
        assertEquals("$u0/Music/a.flac", StoragePaths.canonical("$u0//Music///a.flac/", u0))
        // Not an alias: only a whole segment matches.
        assertEquals("/sdcardx/a.mp3", StoragePaths.canonical("/sdcardx/a.mp3", u0))
    }

    @Test fun namesEndingOrStartingInASpaceAreKept() {
        assertEquals("$u0/Music/Intro .opus ", StoragePaths.canonical("/sdcard/Music/Intro .opus ", u0))
        assertEquals("$u0/Music/ lead.mp3", StoragePaths.canonical("$u0/Music/ lead.mp3", u0))
        assertEquals("primary:Music/Intro .opus ", StoragePaths.docId("$u0/Music/Intro .opus ", u0))
    }

    @Test fun docIdsUseTheCurrentUserNotUserZero() {
        assertEquals("primary:Music/a.flac", StoragePaths.docId("$u10/Music/a.flac", u10))
        assertEquals("$u10/Music/a.flac", StoragePaths.pathOf("primary:Music/a.flac", u10))
        // Another user's storage is not ours.
        assertNull(StoragePaths.docId("$u0/Music/a.flac", u10))
        assertEquals("primary:", StoragePaths.docId(u0, u0))
        assertEquals(u0, StoragePaths.pathOf("primary:", u0))
    }

    @Test fun removableVolumesAndRoundTrips() {
        assertEquals("1234-ABCD:Music/x.mp3", StoragePaths.docId("/storage/1234-ABCD/Music/x.mp3", u0))
        assertEquals("/storage/1234-ABCD/Music/x.mp3", StoragePaths.pathOf("1234-ABCD:Music/x.mp3", u0))
        assertEquals("/storage/1234-ABCD", StoragePaths.pathOf("1234-ABCD:", u0))
        assertNull(StoragePaths.docId("/data/user/0/app/files/a.mp3", u0))
        assertNull(StoragePaths.docId("/storage/self/x", "/nope"))
        for (p in listOf("$u0/Music/A b/#c>d.opus", "/storage/0000-1111/x/y.flac")) {
            assertEquals(p, StoragePaths.pathOf(StoragePaths.docId(p, u0)!!, u0))
        }
        assertTrue(StoragePaths.locate("$u0/Music/a.flac", u0)!!.isPrimary)
    }

    @Test fun treeCoverageByWholeSegmentsAndCaseInsensitiveVolumes() {
        assertTrue(StoragePaths.covers("primary:Music", "primary:Music/a.flac"))
        assertTrue(StoragePaths.covers("primary:Music/", "primary:Music/Stash/x.opus"))
        assertTrue(StoragePaths.covers("primary:Music", "primary:Music"))
        assertTrue(StoragePaths.covers("primary:", "primary:Music/a.flac"))
        assertFalse(StoragePaths.covers("primary:Music", "primary:Music2/a.flac"))
        assertFalse(StoragePaths.covers("primary:Music", "1234-ABCD:Music/a.flac"))
        assertTrue(StoragePaths.covers("1234-abcd:Music", "1234-ABCD:Music/a.flac"))
        assertTrue(StoragePaths.covers("PRIMARY:Music", "primary:Music/a.flac"))
    }

    @Test fun deepestCoveringTreeWins() {
        val trees = listOf("primary:", "primary:Music", "primary:Music/Stash", "primary:Music2")
        assertEquals("primary:Music/Stash", StoragePaths.coveringTree("primary:Music/Stash/a.opus", trees) { it })
        assertEquals("primary:Music", StoragePaths.coveringTree("primary:Music/b.mp3", trees) { it })
        assertEquals("primary:", StoragePaths.coveringTree("primary:Podcasts/b.mp3", trees) { it })
        assertNull(StoragePaths.coveringTree("1234-ABCD:x.mp3", trees) { it })
        assertEquals("1234-ABCD:Music/x.mp3", StoragePaths.docIdUnder("1234-ABCD:Music", "1234-abcd:Music/x.mp3"))
    }
}
