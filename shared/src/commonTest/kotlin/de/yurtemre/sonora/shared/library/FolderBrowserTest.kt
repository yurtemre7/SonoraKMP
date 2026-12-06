package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FolderBrowserTest {

    private fun at(id: Long, path: String, durationMs: Long = 1000, track: Int? = null) =
        Song(id = id, title = "T$id", artist = "A", album = "Al", durationMs = durationMs, filePath = path, trackNumber = track)

    private val songs = listOf(
        at(1, "/storage/emulated/0/Music/Rock/b.mp3", 2000),
        at(2, "/storage/emulated/0/Music/Rock/a.mp3", 3000),
        at(3, "/storage/emulated/0/Music/Rock/Live/x.mp3", 4000),
        at(4, "/storage/emulated/0/Music/jazz/Blue/y.mp3", 5000),
        at(5, "/storage/emulated/0/Music/loose.mp3", 6000),
    )

    @Test fun normalizeCleansSeparators() {
        assertEquals("/a/b", FolderBrowser.normalize("\\a\\\\b/"))
        assertEquals("", FolderBrowser.normalize("/"))
        assertEquals("/a", FolderBrowser.parentOf("/a/f.mp3"))
        assertEquals("", FolderBrowser.parentOf("/f.mp3"))
        assertEquals("/", FolderBrowser.nameOf(""))
    }

    @Test fun commonRootIsDeepestSharedFolder() {
        assertEquals("/storage/emulated/0/Music", FolderBrowser.commonRoot(songs))
        assertEquals("/m/a", FolderBrowser.commonRoot(listOf(at(1, "/m/a/x.mp3"))))
        assertEquals("", FolderBrowser.commonRoot(listOf(at(1, "/m/x.mp3"), at(2, "/n/y.mp3"))))
        assertEquals("", FolderBrowser.commonRoot(emptyList()))
    }

    @Test fun commonRootDoesNotSplitSegments() {
        assertEquals("/m", FolderBrowser.commonRoot(listOf(at(1, "/m/ab/x.mp3"), at(2, "/m/abc/y.mp3"))))
    }

    @Test fun listingSplitsFoldersAndSongs() {
        val l = FolderBrowser.listing(songs, "/storage/emulated/0/Music")
        assertEquals(listOf("jazz", "Rock"), l.folders.map { it.name })
        assertEquals(listOf(5L), l.songs.map { it.id })
        val rock = l.folders.first { it.name == "Rock" }
        assertEquals(3, rock.songCount)
        assertEquals(9000L, rock.totalDurationMs)
        assertEquals("/storage/emulated/0/Music/Rock", rock.path)
    }

    @Test fun listingSortsSongsByTrackThenName() {
        val l = FolderBrowser.listing(songs, "/storage/emulated/0/Music/Rock")
        assertEquals(listOf(2L, 1L), l.songs.map { it.id })
        assertEquals(listOf("Live"), l.folders.map { it.name })
        val tracked = listOf(at(1, "/m/a.mp3", track = 2), at(2, "/m/b.mp3", track = 1))
        assertEquals(listOf(2L, 1L), FolderBrowser.listing(tracked, "/m").songs.map { it.id })
    }

    @Test fun listingDoesNotMatchSiblingPrefix() {
        val l = FolderBrowser.listing(listOf(at(1, "/m/abc/x.mp3")), "/m/ab")
        assertTrue(l.folders.isEmpty() && l.songs.isEmpty())
    }

    @Test fun listingOfFilesystemRootWorks() {
        val l = FolderBrowser.listing(songs, "")
        assertEquals(listOf("storage"), l.folders.map { it.name })
        assertEquals(5, l.folders.single().songCount)
    }

    @Test fun songsUnderIsRecursiveAndOrdered() {
        val ids = FolderBrowser.songsUnder(songs, "/storage/emulated/0/Music/Rock").map { it.id }
        assertEquals(listOf(2L, 1L, 3L), ids)
        assertEquals(5, FolderBrowser.songsUnder(songs, "/storage/emulated/0/Music").size)
        assertEquals(5, FolderBrowser.songsUnder(songs, "").size)
        assertTrue(FolderBrowser.songsUnder(songs, "/nope").isEmpty())
    }

    @Test fun breadcrumbsRunFromRoot() {
        val root = "/storage/emulated/0/Music"
        val crumbs = FolderBrowser.breadcrumbs(root, "$root/Rock/Live")
        assertEquals(listOf("Music", "Rock", "Live"), crumbs.map { it.name })
        assertEquals("$root/Rock", crumbs[1].path)
        assertEquals(listOf("Music"), FolderBrowser.breadcrumbs(root, root).map { it.name })
        assertEquals(listOf("Music"), FolderBrowser.breadcrumbs(root, "/elsewhere").map { it.name })
        assertEquals(listOf("/", "a"), FolderBrowser.breadcrumbs("", "/a").map { it.name })
    }
}
