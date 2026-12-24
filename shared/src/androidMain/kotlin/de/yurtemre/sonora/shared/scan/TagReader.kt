package de.yurtemre.sonora.shared.scan

import android.media.MediaMetadataRetriever
import de.yurtemre.sonora.shared.fileops.AudioContainer
import de.yurtemre.sonora.shared.fileops.AudioFormatSniffer
import de.yurtemre.sonora.shared.repo.impl.FileDetails
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.id3.AbstractID3v2Tag
import org.jaudiotagger.tag.reference.GenreTypes
import java.io.File

/** Tags read from a file (LIB-06). All fields nullable; blank strings normalised to null. */
data class AudioTags(
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val genre: String? = null,
    val year: Int? = null,
    val durationMs: Long? = null,
    /** kbps. */
    val bitrate: Int? = null,
    val sampleRate: Int? = null,
    val format: String? = null,
    val picture: ByteArray? = null,
    /** The text lyrics tag (ID3 USLT, Vorbis LYRICS, MP4 ©lyr); read by jaudiotagger only. */
    val embeddedLyrics: String? = null,
    /** True when the ID3v2 tag holds a synchronised lyrics frame (`SYLT`, ID3v2.2 `SLT`). */
    val hasSyltFrame: Boolean = false,
    /** True when jaudiotagger read the tags, so [embeddedLyrics] / [hasSyltFrame] are known (false: retriever only). */
    val lyricsChecked: Boolean = false,
) {
    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)
}

/** jaudiotagger first, [MediaMetadataRetriever] fallback/fill-in. Never throws. */
object TagReader {
    init {
        Jaudiotagger.configure()
    }

    fun read(file: File, withPicture: Boolean = true): AudioTags {
        val (tags, pictureChecked) = readTags(file, withPicture)
        // The Opus parser already looked for METADATA_BLOCK_PICTURE, so re-reading the same comment
        // header would find nothing new. Vorbis keeps the rescue: jaudiotagger can miss its picture.
        if (!withPicture || tags.picture != null || pictureChecked || file.extension.lowercase() !in OGG_EXTENSIONS) return tags
        return OggPictureReader.read(file)?.let { tags.copy(picture = it) } ?: tags
    }

    /** The [FileDetails] of [file]; null when it cannot be opened now (its card is out, no access). */
    fun details(file: File): FileDetails? {
        if (!file.canRead()) return null
        val t = read(file, withPicture = false)
        val known = t.title != null || t.durationMs != null || t.bitrate != null || t.lyricsChecked
        return FileDetails(t.genre?.trim()?.ifEmpty { null }, t.bitrate, t.sampleRate, known)
    }

    private val OGG_EXTENSIONS = setOf("opus", "ogg", "oga")

    /** The tags, plus whether the Opus parser already checked for an embedded picture. */
    private fun readTags(file: File, withPicture: Boolean): Pair<AudioTags, Boolean> {
        // jaudiotagger has no Opus reader: Opus (also inside `.ogg`) is read with our own OpusTags parser (D-121).
        var pictureChecked = false
        val primary = try {
            if (isOpus(file)) readOpus(file, withPicture).also { pictureChecked = withPicture } else readJaudiotagger(file, withPicture)
        } catch (_: Throwable) { null }
        // A missing picture alone is not a reason to re-parse the whole file with the retriever:
        // art-less files are common, and album art has its own multi-source extraction anyway.
        val needsFallback = primary == null || primary.title == null || primary.durationMs == null
        if (!needsFallback) return primary!! to pictureChecked
        val fb = try { readRetriever(file, withPicture) } catch (_: Throwable) { null }
        val tags = when {
            primary == null -> fb ?: AudioTags(format = file.extension.lowercase().ifEmpty { null })
            fb == null -> primary
            else -> primary.copy(
                title = primary.title ?: fb.title,
                artist = primary.artist ?: fb.artist,
                albumArtist = primary.albumArtist ?: fb.albumArtist,
                album = primary.album ?: fb.album,
                trackNumber = primary.trackNumber ?: fb.trackNumber,
                discNumber = primary.discNumber ?: fb.discNumber,
                genre = primary.genre ?: fb.genre,
                year = primary.year ?: fb.year,
                durationMs = primary.durationMs ?: fb.durationMs,
                bitrate = primary.bitrate ?: fb.bitrate,
                sampleRate = primary.sampleRate ?: fb.sampleRate,
                picture = primary.picture ?: fb.picture,
            )
        }
        return tags to pictureChecked
    }

    private fun isOpus(file: File): Boolean {
        val ext = file.extension.lowercase()
        if (ext !in OGG_EXTENSIONS) return false
        val head = ByteArray(AudioFormatSniffer.HEAD_BYTES)
        val n = file.inputStream().use { input ->
            var read = 0
            while (read < head.size) { val r = input.read(head, read, head.size - read); if (r < 0) break; read += r }
            read
        }
        return AudioFormatSniffer.sniff(head.copyOf(n), ext) == AudioContainer.OggOpus
    }

    private fun readOpus(file: File, withPicture: Boolean): AudioTags {
        val c = OggOpusTags.read(file)
        fun f(vararg keys: String) = c.first(*keys)?.trim()?.ifEmpty { null }
        // Duration from the last page's granule position, so a titled Opus file needs no retriever
        // pass at all. When it can't be derived safely this stays null and the fallback fills it in.
        val durationMs = OggOpusTags.durationMs(file)
        return AudioTags(
            title = f("TITLE"),
            artist = f("ARTIST"),
            albumArtist = f("ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST"),
            album = f("ALBUM"),
            trackNumber = leadingInt(f("TRACKNUMBER", "TRACK")),
            discNumber = leadingInt(f("DISCNUMBER", "DISC")),
            genre = f("GENRE"),
            year = leadingInt(f("DATE", "YEAR")),
            durationMs = durationMs,
            // Container estimate (what the retriever reports for Opus is likewise derived, not stored).
            bitrate = durationMs?.let { ((file.length() - c.bytesInFile) * 8 / it).toInt() }?.takeIf { it > 0 },
            // Opus always decodes at 48 kHz.
            sampleRate = durationMs?.let { 48_000 },
            format = file.extension.lowercase().ifEmpty { null },
            picture = if (withPicture) OggOpusTags.picture(c) else null,
            embeddedLyrics = c.first("LYRICS", "UNSYNCEDLYRICS")?.takeIf { it.isNotBlank() },
            lyricsChecked = true,
        )
    }

    private fun readJaudiotagger(file: File, withPicture: Boolean): AudioTags {
        val af = AudioFileIO.read(file)
        val h = af.audioHeader
        val t: Tag? = af.tag
        fun f(k: FieldKey) = try { t?.getFirst(k)?.trim()?.ifEmpty { null } } catch (_: Throwable) { null }
        val durMs = h?.let { runCatching { (it.preciseTrackLength * 1000).toLong() }.getOrNull() }?.takeIf { it > 0 }
        return AudioTags(
            title = f(FieldKey.TITLE),
            artist = f(FieldKey.ARTIST),
            albumArtist = f(FieldKey.ALBUM_ARTIST),
            album = f(FieldKey.ALBUM),
            trackNumber = leadingInt(f(FieldKey.TRACK)),
            discNumber = leadingInt(f(FieldKey.DISC_NO)),
            genre = genreName(f(FieldKey.GENRE)),
            year = leadingInt(f(FieldKey.YEAR)),
            durationMs = durMs,
            bitrate = h?.let { runCatching { it.bitRateAsNumber.toInt() }.getOrNull() }?.takeIf { it > 0 },
            sampleRate = h?.let { runCatching { it.sampleRateAsNumber }.getOrNull() }?.takeIf { it > 0 },
            format = file.extension.lowercase().ifEmpty { null },
            picture = if (withPicture) try { t?.firstArtwork?.binaryData?.takeIf { it.isNotEmpty() } } catch (_: Throwable) { null } else null,
            // Same tag object, no extra IO: lets the scan know about embedded lyrics without opening the file again.
            embeddedLyrics = try { t?.getFirst(FieldKey.LYRICS)?.takeIf { it.isNotBlank() } } catch (_: Throwable) { null },
            hasSyltFrame = try { (t as? AbstractID3v2Tag)?.let { it.hasFrame("SYLT") || it.hasFrame("SLT") } == true } catch (_: Throwable) { false },
            lyricsChecked = true,
        )
    }

    private fun readRetriever(file: File, withPicture: Boolean): AudioTags {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.absolutePath)
            fun m(k: Int) = r.extractMetadata(k)?.trim()?.ifEmpty { null }
            val sr = if (android.os.Build.VERSION.SDK_INT >= 31) leadingInt(m(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)) else null
            return AudioTags(
                title = m(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = m(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                albumArtist = m(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                album = m(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                trackNumber = leadingInt(m(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)),
                discNumber = leadingInt(m(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)),
                genre = m(MediaMetadataRetriever.METADATA_KEY_GENRE),
                year = leadingInt(m(MediaMetadataRetriever.METADATA_KEY_YEAR)),
                durationMs = m(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 },
                bitrate = m(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { (it / 1000).toInt() }?.takeIf { it > 0 },
                sampleRate = sr,
                format = file.extension.lowercase().ifEmpty { null },
                picture = if (withPicture) r.embeddedPicture?.takeIf { it.isNotEmpty() } else null,
            )
        } finally {
            try { r.release() } catch (_: Throwable) {}
        }
    }

    private val numberedGenre = Regex("""\((\d{1,3})\)(.*)|(\d{1,3})""")

    /** ID3 tags may hold a genre as its number, `17`, `(17)` or `(17)Rock`; jaudiotagger translates only some of these. */
    private fun genreName(raw: String?): String? {
        val m = raw?.let(numberedGenre::matchEntire) ?: return raw
        val (inBrackets, text, bare) = m.destructured
        return text.trim().ifEmpty { GenreTypes.getInstanceOf().getValueForId(inBrackets.ifEmpty { bare }.toInt()) ?: raw }
    }

    private val leading = Regex("^\\s*(\\d+)")
    internal fun leadingInt(s: String?): Int? = s?.let { leading.find(it)?.groupValues?.get(1)?.toIntOrNull() }
}
