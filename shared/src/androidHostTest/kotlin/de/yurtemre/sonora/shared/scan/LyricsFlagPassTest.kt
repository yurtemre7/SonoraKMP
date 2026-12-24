package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.model.Song
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `has_lyrics` during a sync ([LyricsFlagPass], [SidecarLookup], [LyricsFlagCache]) equals what [LyricsResolver] shows. */
class LyricsFlagPassTest {
    private val dir: File = Files.createTempDirectory("lyrics-flag").toFile()
    private val music = File(dir, "Music/Album").apply { mkdirs() }
    private val fetched = FetchedLyricsStore(File(dir, "app/lyrics"))
    private val hidden = HiddenLyricsStore(File(dir, "app/lyrics-hidden.txt"))
    private val cache = LyricsFlagCache(File(dir, "app/lyrics-flags.tsv"))
    private val resolver = LyricsResolver(fetched, hidden, cache)

    @AfterTest fun cleanUp() { dir.deleteRecursively() }

    private fun song(name: String) = File(music, name).also { it.writeBytes(ByteArray(16)) }.path

    /** One enrichment pass over [paths] as AndroidLibraryScanner runs it; returns (paths with the flag, pass). */
    private fun pass(vararg paths: String, mtime: Long = 1L, size: Long = 16L): Pair<Set<String>, LyricsFlagPass> {
        val p = LyricsFlagPass(fetched::has, hidden.all(), cache.read())
        val lookup = SidecarLookup()
        val out = paths.filter { p.flag(it, mtime, size, lookup.find(it)) }.toSet()
        cache.commit(p.facts, paths.toSet(), p.cached)
        return out to p
    }

    @Test fun placeholderSidecarsDoNotCount() {
        val ph = song("ph.mp3").also { File(music, "ph.lrc").writeText("[00:00.00]纯音乐，请欣赏") }
        val credits = song("credits.mp3").also { File(music, "credits.lrc").writeText("作词：某人\n作曲：某人") }
        val instrumental = song("inst.mp3").also { File(music, "inst.txt").writeText("Instrumental") }
        val real = song("real.mp3").also { File(music, "real.lrc").writeText("[00:01.00]Hello there") }
        val (flagged, _) = pass(ph, credits, instrumental, real)
        assertEquals(setOf(real), flagged)
        listOf(ph, credits, instrumental).forEach { assertNull(resolver.load(it), it) }
    }

    @Test fun hiddenSongsDoNotCountButAFetchedCopyDoes() {
        val a = song("a.mp3").also { File(music, "a.lrc").writeText("[00:01.00]Bad lyrics") }
        val b = song("b.mp3").also { File(music, "b.lrc").writeText("[00:01.00]Bad lyrics") }
        hidden.hide(a); hidden.hide(b)
        fetched.save(b, "[00:01.00]Good lyrics")
        assertEquals(setOf(b), pass(a, b).first)
    }

    @Test fun upperCaseSidecarIsFoundWithoutAnExactName() {
        val s = song("Song.mp3").also { File(music, "Song.LRC").writeText("[00:01.00]Shouting") }
        val ref = assertNotNull(SidecarLookup().find(s))
        assertEquals(File(music, "Song.LRC").path, ref.path)
        assertEquals(setOf(s), pass(s).first)
        assertEquals("Shouting", assertNotNull(resolver.load(s)).lyrics.lines.first().text)
    }

    @Test fun unchangedSidecarsAreNotParsedAgain() {
        val songs = (1..5).map { i -> song("s$i.mp3").also { File(music, "s$i.lrc").writeText("[00:01.00]Line $i") } }
        val (first, p1) = pass(*songs.toTypedArray())
        assertEquals(5, first.size)
        assertEquals(5, p1.sidecarsParsed)
        val (second, p2) = pass(*songs.toTypedArray())
        assertEquals(first, second)
        assertEquals(0, p2.sidecarsParsed) // only existence checks and the cache
    }

    @Test fun aChangedSidecarIsParsedAgain() {
        val s = song("s.mp3")
        val lrc = File(music, "s.lrc").apply { writeText("[00:01.00]Real words") }
        assertEquals(setOf(s), pass(s).first)
        lrc.writeText("纯音乐，请欣赏") // other size
        lrc.setLastModified(lrc.lastModified() + 5_000)
        val (flagged, p) = pass(s)
        assertEquals(emptySet(), flagged)
        assertEquals(1, p.sidecarsParsed)
    }

    @Test fun embeddedLyricsFromTheCacheCountForTheSameFileVersionOnly() {
        val s = song("e.mp3")
        cache.putAll(mapOf(s to LyricsFacts(audioMtime = 1L, audioSize = 16L, embedded = true, sidecar = null)))
        assertEquals(setOf(s), pass(s).first)
        // The audio changed: the old answer is not trusted (until the scan or the lyrics view learns it again).
        assertEquals(emptySet(), pass(s, mtime = 2L).first)
    }

    @Test fun placeholderSidecarOverEmbeddedLyricsCounts() {
        val s = song("pe.mp3").also { File(music, "pe.lrc").writeText("纯音乐，请欣赏") }
        cache.putAll(mapOf(s to LyricsFacts(1L, 16L, embedded = true, sidecar = null)))
        assertEquals(setOf(s), pass(s).first)
    }

    @Test fun loadingASongsLyricsTeachesTheSyncAboutItsEmbeddedLyrics() {
        // A MediaStore song with only embedded lyrics: the sync cannot read its tags, the lyrics view can.
        val file = AudioFixtures.mp3(File(music, "ms.mp3"), "Song", sylt = listOf("Hello there" to 1000L, "General Kenobi" to 4000L))
        val song = Song(id = 7, title = "Song", artist = "A", album = "B", durationMs = 1, filePath = file.path,
            lastModifiedMs = 1L, fileSize = 16L)
        assertEquals(emptySet(), pass(file.path).first)
        assertNotNull(resolver.load(song))
        assertEquals(setOf(file.path), pass(file.path).first) // the commit kept what the view learnt
    }

    @Test fun anUnreadableSidecarIsNotCachedAndIsReadAgainNextPass() {
        val s = song("u.mp3").also { File(music, "u.lrc").writeText("[00:01.00]Real words") }
        var fail = true
        fun failingPass(): Pair<Boolean, LyricsFlagPass> {
            val p = LyricsFlagPass(fetched::has, hidden.all(), cache.read()) { ref ->
                if (fail) throw java.io.IOException("card ejected") else LyricsFlagPass.readFileSidecar(ref)
            }
            val has = p.flag(s, 1L, 16L, SidecarLookup().find(s))
            cache.commit(p.facts, setOf(s), p.cached)
            return has to p
        }
        val (first, p1) = failingPass()
        assertTrue(first) // it exists: counted, not cached as a placeholder
        assertEquals(1, p1.readFailures)
        assertNull(cache.read().getValue(s).sidecar)
        // A null stream (SAF) behaves the same.
        val nullPass = LyricsFlagPass(fetched::has, hidden.all(), cache.read()) { null }
        assertTrue(nullPass.flag(s, 1L, 16L, SidecarLookup().find(s)))
        assertNull(nullPass.facts.getValue(s).sidecar)
        fail = false
        val (second, p2) = failingPass()
        assertTrue(second)
        assertEquals(1, p2.sidecarsParsed) // retried
        assertEquals(true, cache.read().getValue(s).sidecar?.usable)
    }

    @Test fun aFailedReadKeepsTheLastKnownAnswer() {
        val s = song("k.mp3")
        val lrc = File(music, "k.lrc").apply { writeText("纯音乐，请欣赏") }
        assertEquals(emptySet(), pass(s).first) // placeholder, cached
        lrc.writeText("纯音乐，请欣赏 ") // changed version, but unreadable now
        lrc.setLastModified(lrc.lastModified() + 5_000)
        val p = LyricsFlagPass(fetched::has, hidden.all(), cache.read()) { null }
        assertFalse(p.flag(s, 1L, 16L, SidecarLookup().find(s))) // still the placeholder answer, not "exists"
    }

    @Test fun commitKeepsWhatWasWrittenAfterThePassStarted() {
        val a = song("a.mp3").also { File(music, "a.lrc").writeText("[00:01.00]A") }
        val p = LyricsFlagPass(fetched::has, hidden.all(), cache.read())
        p.flag(a, 1L, 16L, SidecarLookup().find(a))
        // Meanwhile the next sync's directory scan stores a new song, and the lyrics view learns about song a.
        val newer = LyricsFacts(9L, 9L, embedded = true, sidecar = null)
        cache.putAll(mapOf("/m/new.mp3" to newer, a to LyricsFacts(1L, 16L, embedded = true, sidecar = null)))
        cache.commit(p.facts, setOf(a), p.cached)
        val now = cache.read()
        assertEquals(newer, now["/m/new.mp3"]) // not dropped although it is not in this pass's library
        assertEquals(true, now.getValue(a).embedded) // the newer entry wins over the pass's
    }

    @Test fun aCutShortPassKeepsTheRestOfTheCache() {
        val a = song("a.mp3").also { File(music, "a.lrc").writeText("[00:01.00]A") }
        val b = song("b.mp3").also { File(music, "b.lrc").writeText("[00:01.00]B") }
        pass(a, b)
        val before = cache.read().getValue(b)
        File(music, "a.lrc").apply { writeText("[00:01.00]A2!"); setLastModified(lastModified() + 5_000) }
        val p = LyricsFlagPass(fetched::has, hidden.all(), cache.read())
        p.flag(a, 1L, 16L, SidecarLookup().find(a)) // cancelled before b
        cache.commit(p.facts, setOf(a, b), p.cached)
        assertEquals(before, cache.read()[b])
        assertEquals(File(music, "a.lrc").length(), cache.read().getValue(a).sidecar?.size)
    }

    @Test fun commitDropsSongsThatLeftTheLibrary() {
        val a = song("a.mp3").also { File(music, "a.lrc").writeText("[00:01.00]A") }
        val b = song("b.mp3").also { File(music, "b.lrc").writeText("[00:01.00]B") }
        pass(a, b)
        assertEquals(setOf(a, b), cache.read().keys)
        pass(a)
        assertEquals(setOf(a), cache.read().keys)
    }

    @Test fun cacheSurvivesARoundTripAndFollowsMoves() {
        val facts = LyricsFacts(10L, 20L, embedded = false, sidecar = SidecarFacts("/m/x.lrc", 3L, 4L, usable = true))
        cache.putAll(mapOf("/m/x.mp3" to facts, "/m/unknown.mp3" to LyricsFacts(1L, 2L, null, null), "/m/t\tab.mp3" to facts))
        val read = LyricsFlagCache(File(dir, "app/lyrics-flags.tsv")).read()
        assertEquals(facts, read["/m/x.mp3"])
        assertNull(read.getValue("/m/unknown.mp3").embedded)
        assertFalse("/m/t\tab.mp3" in read) // not storable: simply recomputed
        cache.remapAll(mapOf("/m/x.mp3" to "/n/x.mp3"))
        val moved = assertNotNull(cache.read()["/n/x.mp3"])
        assertEquals(false, moved.embedded)
        assertNull(moved.sidecar) // looked up again next to the new path
    }

    @Test fun resolverFlagMatchesLoad() {
        val s = song("r.mp3").also { File(music, "r.lrc").writeText("纯音乐，请欣赏") }
        assertFalse(resolver.hasLyricsFlag(s))
        File(music, "r.lrc").writeText("[00:01.00]Words")
        assertTrue(resolver.hasLyricsFlag(s))
    }

    @Test fun aPlaceholderInAnOlderEncodingDoesNotCount() {
        val s = song("utf16.mp3").also { File(music, "utf16.lrc").writeBytes("[00:00.00]Instrumental".toByteArray(Charsets.UTF_16)) }
        assertEquals(emptySet(), pass(s).first)
    }
}
