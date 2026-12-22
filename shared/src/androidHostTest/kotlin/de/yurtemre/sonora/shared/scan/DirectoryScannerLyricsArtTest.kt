package de.yurtemre.sonora.shared.scan

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The real [DirectoryScanner] over real MP3 files: `has_lyrics` at scan time and folder covers (LIB-06, LIB-24). */
class DirectoryScannerLyricsArtTest {
    private val dir: File = Files.createTempDirectory("dirscan-lyrics-art").toFile()
    private val root = File(dir, "Music").apply { mkdirs() }
    private val app = File(dir, "app")
    private val hidden = HiddenLyricsStore(File(app, LyricsFiles.HIDDEN))
    private val fetched = FetchedLyricsStore(File(app, LyricsFiles.FETCHED_DIR))
    private val cache = LyricsFlagCache(File(app, LyricsFiles.FLAGS))
    private val resolver = LyricsResolver(fetched, hidden, cache)

    @AfterTest fun cleanUp() { dir.deleteRecursively() }

    private fun scanner() = DirectoryScanner(AudioFixtures.HostContext(app))
    private fun mp3(rel: String, uslt: String? = null, sylt: List<Pair<String, Long>> = emptyList()) =
        AudioFixtures.mp3(File(root, rel), rel.substringAfterLast('/').substringBeforeLast('.'), uslt, sylt).path
    private fun text(rel: String, s: String) = File(root, rel).apply { parentFile?.mkdirs(); writeText(s) }
    private fun image(rel: String) = File(root, rel).apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(1, 2, 3)) }.path

    @Test fun scanFlagEqualsWhatTheLyricsViewShows() {
        val real = mp3("A/Album/01 real.mp3").also { text("A/Album/01 real.lrc", "[00:01.00]Real line") }
        val placeholder = mp3("A/Album/02 ph.mp3").also { text("A/Album/02 ph.lrc", "[00:00.00]纯音乐，请欣赏") }
        val credits = mp3("A/Album/03 credits.mp3").also { text("A/Album/03 credits.lrc", "作词：某人\n作曲：某人") }
        val uslt = mp3("A/Album/04 uslt.mp3", uslt = "Embedded line one\nEmbedded line two")
        val sylt = mp3("A/Album/05 sylt.mp3", sylt = listOf("Synced one" to 1000L, "Synced two" to 3000L))
        val embeddedPlaceholder = mp3("A/Album/06 eph.mp3", uslt = "Instrumental")
        val phOverEmbedded = mp3("A/Album/07 phe.mp3", uslt = "Embedded words").also { text("A/Album/07 phe.lrc", "纯音乐，请欣赏") }
        val upper = mp3("A/Album/08 upper.mp3").also { text("A/Album/08 upper.LRC", "[00:01.00]Loud line") }
        val hiddenSong = mp3("A/Album/09 hidden.mp3").also { text("A/Album/09 hidden.lrc", "[00:01.00]Bad line") }
        val none = mp3("A/Album/10 none.mp3")
        hidden.hide(hiddenSong)

        val songs = assertNotNull(scanner().scan(root.path, null, emptyList())).songs.associateBy { it.filePath }
        val expected = setOf(real, uslt, sylt, phOverEmbedded, upper)
        for (path in listOf(real, placeholder, credits, uslt, sylt, embeddedPlaceholder, phOverEmbedded, upper, hiddenSong, none)) {
            val shows = resolver.load(path) != null
            assertEquals(path in expected, shows, "resolver: $path")
            assertEquals(shows, songs.getValue(path).hasLyrics, "scan flag: $path")
        }
    }

    @Test fun rescanParsesNothingAndEnrichmentReadsNoSidecarAgain() {
        val songsPaths = (1..4).map { i -> mp3("A/Album/0$i.mp3").also { text("A/Album/0$i.lrc", "[00:01.00]Line $i") } } +
            mp3("A/Album/05.mp3", uslt = "Embedded")
        val first = assertNotNull(scanner().scan(root.path, null, emptyList()))
        assertEquals(5, first.reparsedCount)
        assertTrue(first.songs.all { it.hasLyrics })
        // The scan stored its facts: an enrichment pass over the unchanged library parses nothing.
        val pass = LyricsFlagPass(fetched::has, hidden.all(), cache.read())
        val lookup = SidecarLookup()
        assertTrue(first.songs.all { pass.flag(it.filePath, it.lastModifiedMs!!, it.fileSize!!, lookup.find(it.filePath)) })
        assertEquals(0, pass.sidecarsParsed)
        assertEquals(true, cache.read().getValue(songsPaths.last()).embedded) // embedded lyrics came from the scan's tag read
        // A second scan keeps every unchanged song as it was.
        val second = assertNotNull(scanner().scan(root.path, null, first.songs))
        assertEquals(0, second.reparsedCount)
    }

    @Test fun folderArtNamesAndPriority() {
        val folder = mp3("A/Folder/01.mp3").also { image("A/Folder/Folder.jpg") }
        val front = mp3("A/Front/01.mp3").also { image("A/Front/front.JPG") }
        val album = mp3("A/AlbumJpg/01.mp3").also { image("A/AlbumJpg/album.png") }
        val both = mp3("A/Both/01.mp3").also { image("A/Both/folder.jpg"); image("A/Both/cover.png"); image("A/Both/front.jpg") }
        val songs = assertNotNull(scanner().scan(root.path, null, emptyList())).songs.associateBy { it.filePath }
        assertEquals(File(root, "A/Folder/Folder.jpg").path, songs.getValue(folder).artworkPath)
        assertEquals(File(root, "A/Front/front.JPG").path, songs.getValue(front).artworkPath)
        assertEquals(File(root, "A/AlbumJpg/album.png").path, songs.getValue(album).artworkPath)
        assertEquals(File(root, "A/Both/folder.jpg").path, songs.getValue(both).artworkPath) // folder > cover > front
    }

    @Test fun albumArtBeatsTheArtistFolderWhichOnlyFillsAlbumsWithout() {
        val artistCover = image("Queen/cover.jpg")
        val jazz = mp3("Queen/Jazz/01.mp3").also { image("Queen/Jazz/front.jpg") }
        val opera = mp3("Queen/A Night at the Opera/01.mp3")
        val songs = assertNotNull(scanner().scan(root.path, null, emptyList())).songs.associateBy { it.filePath }
        assertEquals(File(root, "Queen/Jazz/front.jpg").path, songs.getValue(jazz).artworkPath)
        assertEquals(artistCover, songs.getValue(opera).artworkPath)
    }

    @Test fun rescanOfAnUnchangedLibraryAppliesTheFolderArtRules() {
        val artistCover = image("Queen/cover.jpg")
        val jazz = mp3("Queen/Jazz/01.mp3")
        val plain = mp3("Plain/01.mp3")
        val first = assertNotNull(scanner().scan(root.path, null, emptyList()))
        // As an older version stored them: the artist cover on Jazz, nothing on Plain.
        val old = first.songs.map { if (it.filePath == jazz) it.copy(artworkPath = artistCover) else it.copy(artworkPath = null) }
        // Now the album folders get their own images, the audio files stay untouched.
        image("Queen/Jazz/front.jpg")
        image("Plain/Folder.JPG")
        val second = assertNotNull(scanner().scan(root.path, null, old))
        assertEquals(0, second.reparsedCount)
        val songs = second.songs.associateBy { it.filePath }
        assertEquals(File(root, "Queen/Jazz/front.jpg").path, songs.getValue(jazz).artworkPath)
        assertEquals(File(root, "Plain/Folder.JPG").path, songs.getValue(plain).artworkPath)
        // An extracted (embedded) cover is never replaced by a folder image.
        val embedded = old.map { if (it.filePath == plain) it.copy(artworkPath = File(app, "embedded_art/9.abc.jpg").path) else it }
        val third = assertNotNull(scanner().scan(root.path, null, embedded)).songs.associateBy { it.filePath }
        assertEquals(File(app, "embedded_art/9.abc.jpg").path, third.getValue(plain).artworkPath)
    }

    @Test fun discFoldersShareTheAlbumCover() {
        val cover = image("A/Album/folder.jpg")
        val d1 = mp3("A/Album/CD1/01.mp3")
        val d2 = mp3("A/Album/Disc 2/01.mp3")
        val bonus = mp3("A/Album/Bonus/01.mp3").also { mp3("A/Album/00 intro.mp3") } // the album folder has songs too
        val songs = assertNotNull(scanner().scan(root.path, null, emptyList())).songs.associateBy { it.filePath }
        listOf(d1, d2, bonus).forEach { assertEquals(cover, songs.getValue(it).artworkPath, it) }
    }

    @Test fun parallelParseKeepsListingOrderIdsAndFlags() {
        // Enough files to fill the parse pool several times over, with sidecars and folder art mixed in.
        val paths = (1..4).flatMap { album ->
            image("Artist/Album $album/folder.jpg")
            (1..6).map { track ->
                mp3("Artist/Album $album/0$track.mp3").also {
                    if (track % 2 == 0) text("Artist/Album $album/0$track.lrc", "[00:01.00]Line $album $track")
                }
            }
        }
        val first = assertNotNull(scanner().scan(root.path, null, emptyList()))
        assertEquals(paths.size, first.reparsedCount)
        // Ids are pre-assigned in listing order: contiguous from 1, in output order, whatever order parses finish.
        assertEquals((1L..paths.size.toLong()).toList(), first.songs.map { it.id })
        assertEquals(paths.toSet(), first.songs.map { it.filePath }.toSet())
        assertTrue(first.songs.all { it.artworkPath?.endsWith("folder.jpg") == true })
        assertEquals(paths.size / 2, first.songs.count { it.hasLyrics })
        // A second cold scan (fresh app dir, so no lyrics facts carry over) produces the identical result.
        val cold = assertNotNull(DirectoryScanner(AudioFixtures.HostContext(File(dir, "app2"))).scan(root.path, null, emptyList()))
        assertEquals(
            first.songs.map { listOf(it.id, it.filePath, it.title, it.hasLyrics, it.artworkPath) },
            cold.songs.map { listOf(it.id, it.filePath, it.title, it.hasLyrics, it.artworkPath) },
        )
        // Mixed rescan: unchanged songs keep their ids, new files continue after them.
        val added = (1..3).map { mp3("Artist/Album 5/0$it.mp3") }
        val second = assertNotNull(scanner().scan(root.path, null, first.songs))
        assertEquals(added.size, second.reparsedCount)
        val byPath = second.songs.associateBy { it.filePath }
        first.songs.forEach { assertEquals(it.id, byPath.getValue(it.filePath).id) }
        assertEquals(
            ((paths.size + 1).toLong()..(paths.size + added.size).toLong()).toList(),
            added.map { byPath.getValue(it).id }.sorted(),
        )
    }

    @Test fun cancelledScanReturnsNullAndCommitsNothing() {
        (1..8).forEach { i -> mp3("A/Album/0$i.mp3").also { text("A/Album/0$i.lrc", "[00:01.00]Line $i") } }
        assertNull(scanner().scan(root.path, null, emptyList(), isActive = { false }))
        assertTrue(cache.read().isEmpty()) // no lyrics facts from a scan that never ran
        // Nothing to parse = nothing to cancel: an unchanged rescan still answers.
        val first = assertNotNull(scanner().scan(root.path, null, emptyList()))
        val second = assertNotNull(scanner().scan(root.path, null, first.songs, isActive = { false }))
        assertEquals(0, second.reparsedCount)
        assertEquals(first.songs.map { it.id }, second.songs.map { it.id })
    }

    @Test fun scanDiscoversDsfOgaM4bAndMkaButNotDff() {
        // Formats the app already tag-reads/plays must be discoverable; dff has no playback and stays out.
        val found = listOf("01.dsf", "02.oga", "03.m4b", "04.mka").map { text("A/Album/$it", "x") }
        text("A/Album/05.dff", "x")
        val songs = assertNotNull(scanner().scan(root.path, null, emptyList())).songs.map { it.filePath }
        assertEquals(found.map { it.path }.toSet(), songs.toSet())
    }

    @Test fun noParentArtFromAFolderWithSongsOrFromTheLibraryRoot() {
        image("cover.jpg") // the library root's image belongs to no album
        val loose = mp3("Mixed/loose.mp3").also { image("Mixed/cover.jpg") }
        val live = mp3("Mixed/Live/01.mp3") // its parent is an album folder with songs, not an artist folder (and "Live" is no disc folder)
        val top = mp3("Top/01.mp3")
        val songs = assertNotNull(scanner().scan(root.path, null, emptyList())).songs.associateBy { it.filePath }
        assertEquals(File(root, "Mixed/cover.jpg").path, songs.getValue(loose).artworkPath)
        assertNull(songs.getValue(live).artworkPath)
        assertNull(songs.getValue(top).artworkPath)
        assertFalse(songs.values.any { it.artworkPath == File(root, "cover.jpg").path })
    }

    @Test fun emptyFolderIsCompleteAndMissingFolderIsNull() {
        val empty = assertNotNull(scanner().scan(root.path, null, emptyList()))
        assertTrue(empty.songs.isEmpty())
        assertTrue(empty.complete) // genuinely empty: authoritative, may clear the library
        assertNull(scanner().scan(File(dir, "nope").path, null, emptyList()))
    }

    @Test fun partialTreeListingBackfillsFromFileAndStaysIncomplete() {
        val seen = mp3("A/Album/01.mp3")
        val unseen = mp3("B/Album/02.mp3")
        // No document Uri: the host android.jar has no concrete Uri to fabricate, and the scan reads
        // these files via java.io.File anyway.
        val treeFiles = listOf(TreeFile(seen, null, File(seen).lastModified(), File(seen).length()))

        // Complete SAF listing: authoritative as-is, no filesystem walk.
        val complete = assertNotNull(scanner().scan(root.path, null, emptyList(), treeFiles = treeFiles))
        assertTrue(complete.complete)
        assertEquals(listOf(seen), complete.songs.map { it.filePath })

        // Partial SAF listing: the filesystem backfills what the provider missed, but the result stays
        // incomplete so unseen cached songs are kept rather than deleted.
        val partial = assertNotNull(scanner().scan(root.path, null, emptyList(),
            treeFiles = treeFiles, treeFilesComplete = false))
        assertFalse(partial.complete)
        assertEquals(setOf(seen, unseen), partial.songs.map { it.filePath }.toSet())
    }
}
