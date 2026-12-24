package de.yurtemre.sonora.shared.scan

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import de.yurtemre.sonora.shared.lyrics.LyricsParser
import de.yurtemre.sonora.shared.lyrics.LyricsQuality
import de.yurtemre.sonora.shared.lyrics.SidecarNames
import de.yurtemre.sonora.shared.text.decodeText
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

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
    /** The cache as read when the pass started; hand it to [LyricsFlagCache.commit] as `base`. */
    val cached: Map<String, LyricsFacts>,
    private val readSidecar: (SidecarRef) -> String? = ::readFileSidecar,
) {
    /** Facts for every song passed to [flag], ready for the cache. */
    val facts = HashMap<String, LyricsFacts>()

    /** Sidecars read and parsed in this pass (the rest came from [cached]). */
    var sidecarsParsed = 0
        private set

    /** Sidecars that could not be read in this pass (not cached; retried next pass). */
    var readFailures = 0
        private set

    fun flag(path: String, audioMtime: Long, audioSize: Long, sidecar: SidecarRef?, embeddedNow: Boolean? = null): Boolean {
        val prev = cached[path]
        val embedded = embeddedNow ?: prev?.embeddedFor(audioMtime, audioSize)
        var sidecarFacts = sidecar?.let { prev?.sidecarFor(it) }
        val fetched = fetchedHas(path)
        val isHidden = path in hidden
        var sidecarUsable = sidecarFacts?.usable == true
        if (sidecar != null && sidecarFacts == null && !fetched && !isHidden) {
            sidecarsParsed++
            val text = runCatching { readSidecar(sidecar) }.getOrNull()
            if (text != null) {
                sidecarUsable = runCatching { !LyricsQuality.isPlaceholderText(text) }.getOrDefault(false)
                sidecarFacts = SidecarFacts(sidecar.path, sidecar.mtime, sidecar.size, sidecarUsable)
            } else {
                // Unreadable right now (provider error, null SAF stream, ejected card): nothing is cached for this
                // version, so the next pass tries again. Until then the last known answer stands, else "it exists".
                val last = prev?.sidecar?.takeIf { it.path == sidecar.path }
                sidecarUsable = last?.usable ?: true
                sidecarFacts = last
                readFailures++
            }
        }
        facts[path] = LyricsFacts(audioMtime, audioSize, embedded, sidecarFacts)
        return LyricsResolver.flag(isHidden, sidecarUsable, embedded == true, fetched)
    }

    companion object {
        fun readFileSidecar(ref: SidecarRef): String? = File(ref.path).takeIf { it.isFile }?.readBytes()?.let(::decodeText)

        /** Reads a SAF-only sidecar through the [resolver] (asked for only then), else as a file. */
        fun reader(resolver: () -> ContentResolver): (SidecarRef) -> String? = { ref ->
            val uri = ref.uri
            if (uri == null) readFileSidecar(ref)
            else resolver().openInputStream(uri)?.use { decodeText(it.readBytes()) }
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
        names.pick(name)?.let { picked -> stat(File(dir, picked))?.let { return it } }
        return index?.lyricsFor(audioPath)?.let { SidecarRef(it.path, it.lastModifiedMs, it.size, it.uri) }
    }

    /** mtime and size of a listed file: one `stat` on API 26+ (java.nio), else two calls; null when it is no file. */
    private fun stat(f: File): SidecarRef? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val a = Files.readAttributes(f.toPath(), BasicFileAttributes::class.java)
                return if (a.isRegularFile) SidecarRef(f.path, a.lastModifiedTime().toMillis(), a.size()) else null
            }
        }
        val mtime = f.lastModified() // 0 when the file is gone
        return if (mtime == 0L && !f.isFile) null else SidecarRef(f.path, mtime, f.length())
    }
}
