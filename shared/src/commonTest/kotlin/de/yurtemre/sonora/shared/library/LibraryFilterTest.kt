package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryFilterTest {
    private fun song(path: String, ms: Long = 200_000) = Song(path.hashCode().toLong(), "t", "a", "b", ms, path)

    @Test fun noneKeepsEverything() {
        val f = LibraryFilter.None
        assertTrue(f.accepts("/storage/emulated/0/Music/a.mp3", 1_000, setOf("/storage/emulated/0/Music")))
    }

    @Test fun excludedFolderMatchesItselfAndChildrenOnly() {
        val f = LibraryFilter(excludedFolders = listOf("/storage/emulated/0/WhatsApp/Media/"))
        assertTrue(f.inExcludedFolder("/storage/emulated/0/WhatsApp/Media/Audio/x.opus"))
        assertTrue(f.inExcludedFolder("/storage/emulated/0/WhatsApp/Media"))
        assertFalse(f.inExcludedFolder("/storage/emulated/0/WhatsApp/MediaOther/x.opus"))
        assertFalse(f.inExcludedFolder("/storage/emulated/0/Music/x.mp3"))
    }

    @Test fun storageAliasesAndCaseAreFolded() {
        val f = LibraryFilter(excludedFolders = listOf("/sdcard/Recordings"))
        assertTrue(f.inExcludedFolder("/storage/emulated/0/recordings/memo.m4a"))
        assertTrue(f.inExcludedFolder("/storage/self/primary/Recordings/memo.m4a"))
        assertEquals("/storage/emulated/0/music", LibraryFilter.normalize("/sdcard/Music/"))
    }

    @Test fun blankExcludedEntryExcludesNothing() {
        val f = LibraryFilter(excludedFolders = listOf("", "/"))
        assertFalse(f.inExcludedFolder("/storage/emulated/0/a.mp3"))
    }

    @Test fun minLengthDropsShortKnownTracksOnly() {
        val f = LibraryFilter(minDurationMs = 30_000)
        assertTrue(f.tooShort(29_999))
        assertFalse(f.tooShort(30_000))
        assertFalse(f.tooShort(0)) // unknown duration is kept
        assertFalse(LibraryFilter(minDurationMs = 0).tooShort(1))
    }

    @Test fun nomediaHidesTheWholeSubtree() {
        val f = LibraryFilter()
        val dirs = setOf("/storage/emulated/0/Music/Podcasts")
        assertTrue(f.hiddenByNomedia("/storage/emulated/0/Music/Podcasts/ep1.mp3", dirs))
        assertTrue(f.hiddenByNomedia("/storage/emulated/0/Music/Podcasts/Show/ep1.mp3", dirs))
        assertFalse(f.hiddenByNomedia("/storage/emulated/0/Music/Podcasts2/ep1.mp3", dirs))
        assertFalse(f.hiddenByNomedia("/storage/emulated/0/Music/a.mp3", dirs))
    }

    @Test fun nomediaToggleOffIgnoresMarkers() {
        val f = LibraryFilter(honourNomedia = false)
        assertFalse(f.hiddenByNomedia("/m/p/a.mp3", setOf("/m/p")))
    }

    @Test fun nomediaAtOrAboveTheLibraryRootIsIgnored() {
        val f = LibraryFilter()
        val root = "/storage/emulated/0/Music"
        assertFalse(f.hiddenByNomedia("/storage/emulated/0/Music/a.mp3", setOf(root), root))
        assertFalse(f.hiddenByNomedia("/storage/emulated/0/Music/a.mp3", setOf("/storage/emulated/0"), root))
        assertTrue(f.hiddenByNomedia("/storage/emulated/0/Music/x/a.mp3", setOf("$root/x"), root))
    }

    @Test fun preparedCheckerMatchesOneShotCalls() {
        val f = LibraryFilter(excludedFolders = listOf("/sdcard/Ringtones"), minDurationMs = 15_000)
        val root = "/storage/emulated/0/Music"
        val dirs = setOf(root, "/storage/emulated/0/Music/Podcasts", "/sdcard/Music/Hidden")
        val check = f.prepare(dirs, root)
        val paths = listOf(
            "/storage/emulated/0/Music/a.mp3", // .nomedia at the root itself is ignored
            "/storage/emulated/0/Music/Podcasts/ep1.mp3", // exact .nomedia dir
            "/storage/emulated/0/Music/Podcasts/Show/ep1.mp3", // nested below it
            "/storage/emulated/0/Music/Podcasts2/ep1.mp3", // sibling-prefix trap
            "/storage/self/primary/music/hidden/x.mp3", // alias + case folded onto the .nomedia dir
            "/storage/emulated/0/Ringtones/r.mp3", // excluded folder
            "/storage/emulated/0/Ringtones2/r.mp3", // excluded sibling-prefix trap
            "/elsewhere/Podcasts/ep1.mp3", // outside the root: .nomedia above root never counts
        )
        for (path in paths) {
            assertEquals(f.hiddenByNomedia(path, dirs, root), check.hiddenByNomedia(path), path)
            assertEquals(f.inExcludedFolder(path), check.inExcludedFolder(path), path)
            assertEquals(
                f.inExcludedFolder(path) || f.hiddenByNomedia(path, dirs, root),
                check.dropsPath(path), path,
            )
            for (ms in listOf(0L, 5_000L, 200_000L)) {
                assertEquals(f.accepts(path, ms, dirs, root), check.accepts(path, ms), "$path $ms")
            }
        }
        assertTrue(check.hiddenByNomedia("/storage/emulated/0/Music/Podcasts/Show/ep1.mp3"))
        assertFalse(check.hiddenByNomedia("/storage/emulated/0/Music/Podcasts2/ep1.mp3"))
        assertTrue(check.dropsPath("/storage/emulated/0/ringtones/r.mp3"))
        assertFalse(check.dropsPath("/storage/emulated/0/Music/a.mp3"))
    }

    @Test fun preparedCheckerWithNomediaOffHidesNothing() {
        val check = LibraryFilter(honourNomedia = false).prepare(setOf("/m/p"), "/m")
        assertFalse(check.hiddenByNomedia("/m/p/a.mp3"))
        assertTrue(check.accepts("/m/p/a.mp3", 200_000))
    }

    @Test fun applyCombinesAllRules() {
        val f = LibraryFilter(excludedFolders = listOf("/m/ringtones"), minDurationMs = 15_000)
        val songs = listOf(
            song("/m/a.mp3"), song("/m/ringtones/r.mp3"), song("/m/short.mp3", 5_000),
            song("/m/hidden/h.mp3"), song("/m/unknown.mp3", 0),
        )
        val kept = f.apply(songs, noMediaDirs = setOf("/m/hidden")).map { it.filePath }
        assertEquals(listOf("/m/a.mp3", "/m/unknown.mp3"), kept)
    }

    @Test fun reincludingAFolderBringsSongsBack() {
        val songs = listOf(song("/m/keep/a.mp3"), song("/m/ex/b.mp3"))
        assertEquals(1, LibraryFilter(excludedFolders = listOf("/m/ex")).apply(songs).size)
        assertEquals(2, LibraryFilter().apply(songs).size)
    }
}
