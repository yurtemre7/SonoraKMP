package de.yurtemre.sonora.shared.scan

import android.content.ContentResolver
import android.net.Uri
import de.yurtemre.sonora.shared.lyrics.LyricsParser
import de.yurtemre.sonora.shared.lyrics.LyricsQuality
import de.yurtemre.sonora.shared.lyrics.SidecarNames
import java.io.File

/** A song's sidecar as a listing saw it: [uri] is set for a SAF-only file (null = readable as a [File]). */
data class SidecarRef(val path: String, val mtime: Long, val size: Long, val uri: Uri? = null)

/**
 * The `has_lyrics` flag of many songs, equal to "[LyricsResolver.load] would show lyrics" (see [LyricsResolver.flag]),
 * at the cost of existence checks for songs that did not change. Content is read only when the facts in [cached] do not
 * cover the current file versions: a sidecar is parsed (placeholder check) when it is new or its mtime / size changed;
 * embedded lyrics come from [embeddedNow] (the directory scan reads the tags anyway) or from [cached], else they count
 * as none until the song's lyrics are first loaded ([LyricsResolver.load] with a song records them). A song showing a
 * fetched LRCLIB copy, or hidden by the user, needs no content at all. Collect [facts] and store them with
 * [LyricsFlagCache.commit] / [LyricsFlagCache.putAll].
 */
class LyricsFlagPass(
    private val fetchedHas: (String) -> Boolean,
    private val hidden: Set<String>,
    private val cached: Map<String, LyricsFacts>,
    private val readSidecar: (SidecarRef) -> String? = ::readFileSidecar,
) {
    /** Facts for every song passed to [flag], ready for the cache. */
    val facts = HashMap<String, LyricsFacts>()

    /** Sidecars read and parsed in this pass (the rest came from [cached]). */
    var sidecarsParsed = 0
        private set

    fun flag(path: String, audioMtime: Long, audioSize: Long, sidecar: SidecarRef?, embeddedNow: Boolean? = null): Boolean {
        val prev = cached[path]
        val embedded = embeddedNow ?: prev?.embeddedFor(audioMtime, audioSize)
        var sidecarFacts = sidecar?.let { prev?.sidecarFor(it) }
        val fetched = fetchedHas(path)
        val isHidden = path in hidden
        if (sidecar != null && sidecarFacts == null && !fetched && !isHidden) {
            sidecarsParsed++
            val text = runCatching { readSidecar(sidecar) }.getOrNull()
            val usable = text != null && runCatching { !LyricsQuality.isPlaceholderText(text) }.getOrDefault(false)
            sidecarFacts = SidecarFacts(sidecar.path, sidecar.mtime, sidecar.size, usable)
        }
        facts[path] = LyricsFacts(audioMtime, audioSize, embedded, sidecarFacts)
        return LyricsResolver.flag(isHidden, sidecarFacts?.usable == true, embedded == true, fetched)
    }

    companion object {
        fun readFileSidecar(ref: SidecarRef): String? = File(ref.path).takeIf { it.isFile }?.readText()

        /** Reads a SAF-only sidecar through the [resolver] (asked for only then), else as a file. */
        fun reader(resolver: () -> ContentResolver): (SidecarRef) -> String? = { ref ->
            val uri = ref.uri
            if (uri == null) readFileSidecar(ref)
            else resolver().openInputStream(uri)?.use { it.readBytes().decodeToString() }
        }
    }
}

/**
 * Finds songs' sidecars, ignoring letter case, from folder listings: one `File.list()` per folder (cached for the pass,
 * which replaces the two exact-name checks per song it used to cost), then the SAF [index] for files `java.io.File`
 * cannot see (API 30+ scoped storage). Only a found sidecar is stat'ed (mtime, size: the cache key).
 */
class SidecarLookup(private val index: TreeSidecarIndex? = null) {
    private val dirs = HashMap<String, SidecarNames>()

    fun find(audioPath: String): SidecarRef? {
        val dir = audioPath.substringBeforeLast('/', "")
        val name = audioPath.substringAfterLast('/')
        val names = dirs.getOrPut(dir) {
            SidecarNames(runCatching { File(dir.ifEmpty { "/" }).list()?.asList() }.getOrNull().orEmpty())
        }
        names.pick(name)?.let { picked ->
            val f = File(dir, picked)
            if (f.isFile) return SidecarRef(f.path, f.lastModified(), f.length())
        }
        return index?.lyricsFor(audioPath)?.let { SidecarRef(it.path, it.lastModifiedMs, it.size, it.uri) }
    }
}
