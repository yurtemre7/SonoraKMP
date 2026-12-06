package de.yurtemre.sonora.shared.devicesync

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** One song of a mixtape. [relPath] is the sender-side relative path; only its file name is ever used on the receiver. */
@Serializable
data class MixtapeTrack(
    val relPath: String,
    val size: Long,
    val title: String = "",
    val artist: String = "",
    val durationMs: Long = 0,
)

/** The typographic sleeve: title, a short note and who it is from. All plain text, never rendered as markup. */
@Serializable
data class MixtapeSleeve(val title: String = "", val note: String = "", val fromName: String = "")

/** Scoped manifest of a gifted playlist (ROADMAP rank 52, D-100). Track order is list order. */
@Serializable
data class MixtapeManifest(
    val version: Int = MixtapeLimits.VERSION,
    val playlistName: String,
    val sleeve: MixtapeSleeve = MixtapeSleeve(),
    val tracks: List<MixtapeTrack>,
)

object MixtapeLimits {
    const val VERSION = 1
    const val MAX_TRACKS = 2000
    const val MAX_NAME = 100
    const val MAX_SLEEVE_TITLE = 100
    const val MAX_NOTE = 280
    const val MAX_FROM = 60
    const val MAX_FIELD = 300
    const val MAX_FILE_BYTES = 4L * 1024 * 1024 * 1024
    const val MAX_TOTAL_BYTES = 64L * 1024 * 1024 * 1024
    const val MAX_MANIFEST_JSON_BYTES = 1024 * 1024

    /** Folder (below the receiver's destination) every mixtape file is written into. */
    const val ROOT_FOLDER = "Mixtapes"
}

enum class MixtapeError {
    TooLarge, Malformed, UnsupportedVersion, EmptyName, NoTracks, TooManyTracks, TextTooLong,
    ControlCharacters, UnsafePath, NotAudio, BadSize, TotalTooLarge, DuplicateFile,
}

sealed interface MixtapeResult {
    data class Valid(val manifest: MixtapeManifest) : MixtapeResult
    data class Invalid(val error: MixtapeError) : MixtapeResult
}

/** Summary shown on the confirm screen before anything is written. */
data class MixtapeSummary(val songCount: Int, val totalBytes: Long) {
    /** Whole megabytes (1 MB = 1,000,000 bytes), rounded up; 0 when there is no data. */
    val megabytes: Long get() = if (totalBytes <= 0) 0 else (totalBytes + 999_999) / 1_000_000
}

object MixtapeValidator {
    private val json = Json { ignoreUnknownKeys = true }

    /** Parses and validates untrusted manifest JSON from the wire. Never throws. */
    fun parse(text: String): MixtapeResult {
        if (text.encodeToByteArray().size > MixtapeLimits.MAX_MANIFEST_JSON_BYTES) {
            return MixtapeResult.Invalid(MixtapeError.TooLarge)
        }
        val manifest = try {
            json.decodeFromString(MixtapeManifest.serializer(), text)
        } catch (_: SerializationException) {
            return MixtapeResult.Invalid(MixtapeError.Malformed)
        } catch (_: IllegalArgumentException) {
            return MixtapeResult.Invalid(MixtapeError.Malformed)
        }
        return validate(manifest)
    }

    fun encode(manifest: MixtapeManifest): String = json.encodeToString(MixtapeManifest.serializer(), manifest)

    /** Returns the manifest with trimmed text and normalized (sanitized) paths, or the first error found. */
    fun validate(m: MixtapeManifest): MixtapeResult {
        fun bad(e: MixtapeError) = MixtapeResult.Invalid(e)
        if (m.version != MixtapeLimits.VERSION) return bad(MixtapeError.UnsupportedVersion)
        val name = m.playlistName.trim()
        if (name.isEmpty()) return bad(MixtapeError.EmptyName)
        if (m.tracks.isEmpty()) return bad(MixtapeError.NoTracks)
        if (m.tracks.size > MixtapeLimits.MAX_TRACKS) return bad(MixtapeError.TooManyTracks)
        val sleeve = MixtapeSleeve(m.sleeve.title.trim(), m.sleeve.note.trim(), m.sleeve.fromName.trim())
        if (name.length > MixtapeLimits.MAX_NAME || sleeve.title.length > MixtapeLimits.MAX_SLEEVE_TITLE ||
            sleeve.note.length > MixtapeLimits.MAX_NOTE || sleeve.fromName.length > MixtapeLimits.MAX_FROM
        ) return bad(MixtapeError.TextTooLong)
        // Newlines are fine in the note only.
        if (hasControl(name) || hasControl(sleeve.title) || hasControl(sleeve.fromName) ||
            hasControl(sleeve.note, allowNewline = true)
        ) return bad(MixtapeError.ControlCharacters)
        var total = 0L
        val seen = HashSet<String>()
        val tracks = ArrayList<MixtapeTrack>(m.tracks.size)
        for (t in m.tracks) {
            val path = SyncPaths.sanitize(t.relPath) ?: return bad(MixtapeError.UnsafePath)
            if (SyncPaths.kindOf(path) != FileKind.Audio) return bad(MixtapeError.NotAudio)
            if (t.size <= 0 || t.size > MixtapeLimits.MAX_FILE_BYTES || t.durationMs < 0) return bad(MixtapeError.BadSize)
            if (t.title.length > MixtapeLimits.MAX_FIELD || t.artist.length > MixtapeLimits.MAX_FIELD) return bad(MixtapeError.TextTooLong)
            if (hasControl(t.title) || hasControl(t.artist)) return bad(MixtapeError.ControlCharacters)
            // The sender sends each file once; an ambiguous manifest naming a file twice is rejected.
            if (!seen.add(path.lowercase())) return bad(MixtapeError.DuplicateFile)
            total += t.size
            if (total > MixtapeLimits.MAX_TOTAL_BYTES) return bad(MixtapeError.TotalTooLarge)
            tracks += t.copy(relPath = path)
        }
        return MixtapeResult.Valid(MixtapeManifest(m.version, name, sleeve, tracks))
    }

    fun summarize(m: MixtapeManifest): MixtapeSummary = MixtapeSummary(m.tracks.size, m.tracks.sumOf { it.size })

    private fun hasControl(s: String, allowNewline: Boolean = false): Boolean =
        s.any { (it.code < 0x20 && !(allowNewline && it == '\n')) || it.code == 0x7F }
}

/** Where each received track goes, in playlist order. [destPaths] are relative to the receiver's destination folder. */
data class MixtapeImportPlan(
    val playlistName: String,
    val folder: String,
    val destPaths: List<String>,
)

/**
 * Receive-side planning. Pure: callers pass what already exists, nothing is read or written here.
 * Guarantees: every destination is `Mixtapes/<folder>/<file name>` (the sender's folders are dropped), never overwrites an
 * existing file (collision suffix), and the playlist name never equals an existing one (the receiver's playlists are only added to).
 */
object MixtapePlanner {
    /** [existingFiles] are destination-relative paths (compared ignoring case); [existingPlaylistNames] compared ignoring case. */
    fun plan(
        manifest: MixtapeManifest,
        existingFiles: Set<String>,
        existingPlaylistNames: Set<String>,
    ): MixtapeImportPlan {
        val valid = (MixtapeValidator.validate(manifest) as? MixtapeResult.Valid)?.manifest
            ?: throw IllegalArgumentException("manifest not validated")
        val taken = existingFiles.mapTo(HashSet()) { it.lowercase() }
        val folder = folderName(valid.playlistName)
        val dests = valid.tracks.map { t ->
            val base = "${MixtapeLimits.ROOT_FOLDER}/$folder/${SyncPaths.baseName(t.relPath)}"
            var attempt = 1
            var candidate = base
            while (candidate.lowercase() in taken) {
                attempt++
                candidate = SyncPaths.collisionName(base, attempt)
            }
            taken += candidate.lowercase()
            candidate
        }
        val names = existingPlaylistNames.mapTo(HashSet()) { it.lowercase() }
        var name = valid.playlistName
        var n = 1
        while (name.lowercase() in names) {
            n++
            name = "${valid.playlistName} ($n)"
        }
        return MixtapeImportPlan(name, folder, dests)
    }

    /** A safe single folder name derived from the playlist name; never empty, never a dot name, no separators. */
    fun folderName(playlistName: String): String {
        val cleaned = buildString {
            for (c in playlistName.trim()) append(if (c.code < 0x20 || c.code == 0x7F || c in "<>:\"|?*/\\") '_' else c)
        }.trimEnd('.', ' ').take(60).trimEnd('.', ' ')
        return if (cleaned.isEmpty()) "Mixtape" else cleaned
    }
}

/** Seam for the transport (not wired yet, see D-100): the receiver asks the user before anything is written. */
fun interface MixtapeConfirm {
    /** Returns true when the user accepted "Receive mixtape ..." for [summary] from [senderName]. */
    suspend fun confirm(manifest: MixtapeManifest, summary: MixtapeSummary, senderName: String): Boolean
}
