package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import kotlin.random.Random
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

    /** The definitions the browser started with, one song or comparison at a time: slow, but plainly right. */
    private object Reference {
        fun normalize(path: String): String {
            val parts = path.replace('\\', '/').split('/').filter { it.isNotEmpty() }
            return if (parts.isEmpty()) "" else "/" + parts.joinToString("/")
        }
        fun parentOf(path: String) = normalize(path).substringBeforeLast('/', "")
        fun nameOf(path: String) = normalize(path).substringAfterLast('/').ifEmpty { "/" }
        fun commonRoot(songs: List<Song>): String = songs.map { s -> parentOf(s.filePath).split('/').filter { it.isNotEmpty() } }
            .reduceOrNull { a, b -> a.zip(b).takeWhile { (x, y) -> x == y }.map { it.first } }
            .orEmpty().joinToString("") { "/$it" }
        private val inFolder = compareBy<Song> { it.discNumber ?: 0 }.thenBy { it.trackNumber ?: 0 }.thenBy { nameOf(it.filePath).lowercase() }
        fun songsUnder(songs: List<Song>, folder: String): List<Song> = songs
            .filter { val p = parentOf(it.filePath); val f = normalize(folder); f.isEmpty() || p == f || p.startsWith("$f/") }
            .sortedWith(compareBy<Song> { parentOf(it.filePath).lowercase() }.then(inFolder))
        fun direct(songs: List<Song>, folder: String): List<Song> =
            songs.filter { parentOf(it.filePath) == normalize(folder) }.sortedWith(inFolder)
    }

    @Test fun matchesTheReferenceOnRandomPaths() {
        val random = Random(42)
        val names = listOf("a", "A", "ab", "abc", "B", "\u00c9t\u00e9", "x y", ".", "z.mp3")
        val separators = listOf("/", "/", "/", "//", "\\", "/\\")
        fun path(depth: Int) = buildString {
            if (random.nextInt(8) > 0) append('/')
            repeat(depth) { if (it > 0) append(separators.random(random)); append(names.random(random)) }
            if (random.nextInt(10) == 0) append('/')
        }
        repeat(400) { round ->
            val prefix = if (round % 2 == 0) "/m/Music" else ""
            val list = List(random.nextInt(0, 40)) { i ->
                at(i.toLong(), prefix + "/" + path(random.nextInt(1, 5)), track = listOf(null, 0, 1, 2).random(random))
                    .copy(discNumber = listOf(null, 1, 2).random(random))
            }
            list.forEach { assertEquals(Reference.normalize(it.filePath), FolderBrowser.normalize(it.filePath)) }
            val root = Reference.commonRoot(list)
            assertEquals(root, FolderBrowser.commonRoot(list))
            for (folder in listOf("", root, "/m/Music/a", "$prefix/A/", path(2)) + list.take(5).map { Reference.parentOf(it.filePath) }) {
                assertEquals(Reference.songsUnder(list, folder).map { it.id }, FolderBrowser.songsUnder(list, folder).map { it.id }, "under $folder")
                assertEquals(Reference.direct(list, folder).map { it.id }, FolderBrowser.listing(list, folder).songs.map { it.id }, "in $folder")
            }
        }
    }
}
