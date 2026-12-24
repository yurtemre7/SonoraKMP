package de.yurtemre.sonora.devicesync

import de.yurtemre.sonora.shared.devicesync.FileKind
import de.yurtemre.sonora.shared.model.Song
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SenderManifestBuilderTest {
    private fun song(path: String, size: Long? = null, title: String = "T") = Song(
        id = 1, title = title, artist = "A", album = "B", durationMs = 1000, filePath = path,
        fileSize = size, lastModifiedMs = if (size != null) 5L else null,
    )

    private fun walked(path: String, size: Long = 10, mod: Long = 1) = WalkedFile(path, size, mod)

    @Test fun commonRootIsLongestCommonParentDirectory() {
        assertEquals(
            "/storage/emulated/0/Music",
            SenderManifestBuilder.commonRoot(listOf("/storage/emulated/0/Music/A/a.mp3", "/storage/emulated/0/Music/B/b.mp3")),
        )
        assertEquals("/m/A", SenderManifestBuilder.commonRoot(listOf("/m/A/a.mp3", "/m/A/b.mp3")))
        assertEquals("/m/A", SenderManifestBuilder.commonRoot(listOf("/m/A/a.mp3")))
        assertEquals("/", SenderManifestBuilder.commonRoot(listOf("/storage/x/a.mp3", "/other/b.mp3")))
        assertNull(SenderManifestBuilder.commonRoot(emptyList()))
    }

    @Test fun includesSongsSidecarsAndCoversWithSortedStableIds() {
        val root = "/m"
        val plan = SenderManifestBuilder.plan(
            root,
            listOf(song("/m/B/b.mp3", title = "bt"), song("/m/A/a.flac")),
            listOf(
                walked("/m/B/b.mp3", 20), walked("/m/A/a.flac", 30),
                walked("/m/A/a.lrc"), walked("/m/B/b.txt"), walked("/m/A/Cover.JPG"),
                walked("/m/A/notes.txt"), walked("/m/A/random.jpg"), walked("/m/A/doc.pdf"),
                walked("/m/Other/c.mp3"),
            ),
        )
        assertEquals(
            listOf("A/Cover.JPG", "A/a.flac", "A/a.lrc", "B/b.mp3", "B/b.txt"),
            plan.files.map { it.relPath },
        )
        assertEquals(listOf(0, 1, 2, 3, 4), plan.files.map { it.id })
        assertEquals(FileKind.Cover, plan.files[0].kind)
        assertEquals(FileKind.Audio, plan.files[1].kind)
        assertEquals(FileKind.Lyrics, plan.files[2].kind)
        assertEquals(30L, plan.files[1].size)
        assertEquals("bt", plan.files[3].audio?.title)
        assertNull(plan.files[2].audio)
        assertEquals("/m/A/a.flac", plan.absPathById[1])
    }

    @Test fun skipsSongsOutsideRootAndPathsThatCannotBeSent() {
        val plan = SenderManifestBuilder.plan(
            "/m",
            listOf(song("/m/ok.mp3"), song("/elsewhere/x.mp3"), song("/m/$long.mp3"), song("/mother/y.mp3")),
            listOf(walked("/m/ok.mp3"), walked("/elsewhere/x.mp3"), walked("/m/$long.mp3"), walked("/mother/y.mp3")),
        )
        assertEquals(listOf("ok.mp3"), plan.files.map { it.relPath })
    }

    /** S-3: such a song used to be left out without a word. */
    @Test fun songsWithNamesOtherPhonesMayRefuseAreSentUnderASafeName() {
        val plan = plan("/m/R.E.M./What?.mp3", "/m/R.E.M./What?.lrc", "/m/R.E.M./cover.jpg", "/m/R.E.M./Other?.lrc", "/m/ok.mp3")
        assertEquals(listOf("R.E.M/What_.lrc", "R.E.M/What_.mp3", "R.E.M/cover.jpg", "ok.mp3"), plan.files.map { it.relPath })
        assertEquals("/m/R.E.M./What?.mp3", plan.absPathById[1])
    }

    @Test fun aSafeNameNeverTakesTheNameOfAnotherSong() {
        val plan = plan("/m/A/What?.mp3", "/m/A/What?.lrc", "/m/A/what_.mp3", "/m/A/what_.lrc", "/m/A/What*.flac", "/m/A/What*.lrc")
        val byPath = plan.files.associate { plan.absPathById.getValue(it.id) to it.relPath }
        assertEquals("A/what_.mp3", byPath["/m/A/what_.mp3"])
        assertEquals("A/what_.lrc", byPath["/m/A/what_.lrc"])
        assertEquals(6, byPath.values.map { it.lowercase() }.distinct().size)
        // Lyrics keep the name of their own song, also when only the extension tells two songs apart.
        fun stem(path: String) = byPath.getValue(path).substringBeforeLast('.')
        assertEquals(stem("/m/A/What?.mp3"), stem("/m/A/What?.lrc"))
        assertEquals(stem("/m/A/What*.flac"), stem("/m/A/What*.lrc"))
        assertEquals(3, listOf("/m/A/What?.mp3", "/m/A/what_.mp3", "/m/A/What*.flac").map { stem(it).lowercase() }.distinct().size)
    }

    @Test fun aCoverOfAFolderThatSharesItsSafeNameIsLeftOut() {
        val plan = plan("/m/R.E.M/a.mp3", "/m/R.E.M/cover.jpg", "/m/R.E.M./b.mp3", "/m/R.E.M./cover.jpg")
        assertEquals(listOf("R.E.M/a.mp3", "R.E.M/b.mp3", "R.E.M/cover.jpg"), plan.files.map { it.relPath })
        assertEquals("/m/R.E.M/cover.jpg", plan.absPathById[2])
    }

    @Test fun songsThatStillCannotBeSentAreCounted() {
        val songs = listOf(song("/m/ok.mp3"), song("/m/What?.mp3"), song("/m/$long.mp3"), song("/elsewhere/x.mp3"))
        val plan = SenderManifestBuilder.plan("/m", songs, songs.map { walked(it.filePath) })
        assertEquals(2, SenderManifestBuilder.unsentSongs(plan, songs))
    }

    private val long = "x".repeat(256)

    private fun plan(vararg paths: String) =
        SenderManifestBuilder.plan("/m", paths.filter { it.endsWith(".mp3") || it.endsWith(".flac") }.map { song(it) }, paths.map { walked(it) })

    @Test fun songNotWalkedUsesSongSizeOrIsSkipped() {
        val plan = SenderManifestBuilder.plan(
            "/m",
            listOf(song("/m/known.mp3", size = 77), song("/m/unknown.mp3"), song("/m/zero.mp3", size = 0)),
            emptyList(),
        )
        assertEquals(listOf("known.mp3"), plan.files.map { it.relPath })
        assertEquals(77L, plan.files[0].size)
    }

    @Test fun lyricsNeedSiblingIncludedAudioInSameDirectory() {
        val plan = SenderManifestBuilder.plan(
            "/m",
            listOf(song("/m/A/a.mp3")),
            listOf(walked("/m/A/a.mp3"), walked("/m/A/a.lrc"), walked("/m/B/a.lrc"), walked("/m/A/b.lrc")),
        )
        assertEquals(listOf("A/a.lrc", "A/a.mp3"), plan.files.map { it.relPath })
    }

    @Test fun rootWithTrailingSlashAndSlashRootWork() {
        val a = SenderManifestBuilder.plan("/m/", listOf(song("/m/a.mp3")), listOf(walked("/m/a.mp3")))
        assertEquals(listOf("a.mp3"), a.files.map { it.relPath })
        val b = SenderManifestBuilder.plan("/", listOf(song("/m/a.mp3")), listOf(walked("/m/a.mp3")))
        assertEquals(listOf("m/a.mp3"), b.files.map { it.relPath })
    }

    @Test fun emptyInputGivesEmptyPlan() {
        assertTrue(SenderManifestBuilder.plan("/m", emptyList(), emptyList()).files.isEmpty())
    }

    @Test fun coversNeedAnIncludedAudioFileInTheSameDirectory() {
        val plan = SenderManifestBuilder.plan(
            "/m",
            listOf(song("/m/A/a.mp3")),
            listOf(walked("/m/A/a.mp3"), walked("/m/A/cover.jpg"), walked("/m/DCIM/cover.jpg"), walked("/m/cover.png")),
        )
        assertEquals(listOf("A/a.mp3", "A/cover.jpg"), plan.files.map { it.relPath })
    }

    @Test fun lyricsBaseNameWithDotsMatches() {
        val plan = SenderManifestBuilder.plan(
            "/m", listOf(song("/m/a.b.mp3")), listOf(walked("/m/a.b.mp3"), walked("/m/a.b.lrc"), walked("/m/a.lrc")),
        )
        assertEquals(listOf("a.b.lrc", "a.b.mp3"), plan.files.map { it.relPath })
    }

    @Test fun alsoHasNamesEverythingThatIsNotOffered() {
        val ok = song("/m/ok.mp3", title = "Ok")
        val unsafe = song("/m/${"x".repeat(256)}.mp3", title = "Unsafe")
        val outside = song("/elsewhere/x.mp3", title = "Outside")
        val album = song("/m/Album.flac", title = "Album")
        val tracks = listOf(album.copy(id = -1, title = "One"), album.copy(id = -2, title = "Two"))
        val songs = listOf(FileSong(ok), FileSong(unsafe), FileSong(outside), FileSong(album, tracks))
        val plan = SenderManifestBuilder.plan("/m", songs.map { it.song }, songs.map { walked(it.song.filePath) })
        assertEquals(listOf("Album.flac", "ok.mp3"), plan.files.map { it.relPath })
        assertEquals("Album", plan.files[0].audio?.title) // the file's own tags, not one of its tracks
        assertEquals(
            listOf("Unsafe", "Outside", "One", "Two", "Hidden"),
            SenderManifestBuilder.alsoHas(plan, songs, listOf(song("/m/h.mp3", title = "Hidden"))).map { it.title },
        )
    }
}
