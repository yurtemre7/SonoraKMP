package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.library.chapters.RandomAccessByteSource
import de.yurtemre.sonora.shared.lyrics.LyricsParser
import de.yurtemre.sonora.shared.lyrics.SidecarNames
import de.yurtemre.sonora.shared.lyrics.SyltReader
import de.yurtemre.sonora.shared.model.Lyrics
import android.content.ContentResolver
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.io.RandomAccessFile
import java.util.logging.Level
import java.util.logging.Logger

/**
 * LIB-24 sidecar lookup: `<path-no-ext>.lrc` else `.txt`, letter case ignored ([SidecarNames]). Uses java.io.File — on API 30+
 * non-media sidecars are only visible with direct file access to the folder (scoped storage); missing
 * access simply yields "no lyrics". Lyrics embedded in the file's tags (ID3 USLT, Vorbis LYRICS, MP4 ©lyr)
 * are the fallback when there is no usable sidecar.
 */
object LyricsLocator {
    init {
        try { Logger.getLogger("org.jaudiotagger").level = Level.OFF } catch (_: Throwable) {}
    }

    /**
     * Lyrics stored inside the audio file's tags; null if none. Order: ID3 `SYLT` (synchronised, own frame reader as
     * jaudiotagger does not expose it) first, then the text tag (USLT / Vorbis LYRICS / MP4 ©lyr) parsed like a
     * sidecar (plain or `[mm:ss]` synced).
     */
    fun loadEmbedded(songPath: String): Lyrics? = embeddedSylt(songPath) ?: try {
        val text = AudioFileIO.read(File(songPath)).tag?.getFirst(FieldKey.LYRICS)
        text?.takeIf { it.isNotBlank() }?.let { LyricsParser.parse(it) }
    } catch (e: Throwable) { null }

    private fun embeddedSylt(songPath: String): Lyrics? = try {
        RandomAccessFile(File(songPath), "r").use { SyltReader.read(RandomAccessByteSource(it)) }
    } catch (e: Throwable) { null }

    /**
     * The exact `<base>.lrc` first (one stat call, the common case); otherwise one listing of the folder picks the
     * sidecar in any letter case, `.lrc` before `.txt`, like the scan does ([SidecarLookup]).
     */
    fun find(songPath: String): File? = try {
        val paths = LyricsParser.sidecarPaths(songPath)
        paths.firstOrNull()?.let(::File)?.takeIf { it.isFile } ?: run {
            val song = File(songPath)
            val dir = song.parentFile
            val listed = dir?.list()
            if (dir == null || listed == null) paths.drop(1).map(::File).firstOrNull { it.isFile }
            else SidecarNames(listed.asList()).pick(song.name)?.let { File(dir, it) }?.takeIf { it.isFile }
        }
    } catch (e: Exception) { null }

    /**
     * Embedded lyrics from tags [TagReader] already read (no second parse of the file): the `SYLT` frame (read from
     * [file] only when the tag has one) else the text tag, as [loadEmbedded] would return them.
     */
    fun embeddedFromTags(file: File, tags: AudioTags): Lyrics? =
        (if (tags.hasSyltFrame) embeddedSylt(file.path) else null)
            ?: tags.embeddedLyrics?.takeIf { it.isNotBlank() }?.let { runCatching { LyricsParser.parse(it) }.getOrNull() }

    fun hasLyrics(songPath: String): Boolean = find(songPath) != null

    fun readText(songPath: String): String? = try { find(songPath)?.readText() } catch (e: Exception) { null }

    fun load(songPath: String): Lyrics? =
        readText(songPath)?.let { runCatching { LyricsParser.parse(it) }.getOrNull() } ?: loadEmbedded(songPath)

    // SAF fallback (API 30+): File lookup first, then the tree index built from the onboarding tree URI.
    fun hasLyrics(songPath: String, index: TreeSidecarIndex?): Boolean =
        hasLyrics(songPath) || index?.lyricsUriFor(songPath) != null

    fun readText(songPath: String, resolver: ContentResolver, index: TreeSidecarIndex?): String? =
        readText(songPath) ?: try {
            index?.lyricsUriFor(songPath)?.let { u -> resolver.openInputStream(u)?.use { it.readBytes().decodeToString() } }
        } catch (e: Exception) { null }

    fun load(songPath: String, resolver: ContentResolver, index: TreeSidecarIndex?): Lyrics? =
        readText(songPath, resolver, index)?.let { runCatching { LyricsParser.parse(it) }.getOrNull() }
            ?: loadEmbedded(songPath)
}
