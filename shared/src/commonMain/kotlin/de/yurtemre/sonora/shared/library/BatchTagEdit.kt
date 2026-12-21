package de.yurtemre.sonora.shared.library

/**
 * The fields a batch edit can set. [Title] is never typed into the batch form: only an album lookup supplies per-song
 * titles (see `BatchTagEdit.plan`). Track and lyrics are per song and never part of a batch.
 */
enum class BatchField { Artist, AlbumArtist, Album, Genre, Year, Disc, Title }

/**
 * What the user typed into the batch form. A blank field means "keep what each song has"; there is no way to
 * clear a field for many songs at once on purpose (one tap should not wipe a library).
 */
data class BatchTagFields(
    val artist: String = "",
    val albumArtist: String = "",
    val album: String = "",
    val genre: String = "",
    val year: String = "",
    val disc: String = "",
) {
    enum class Error { BadYear, BadDisc }

    fun normalized(): BatchTagFields = copy(
        artist = artist.trim(), albumArtist = albumArtist.trim(), album = album.trim(),
        genre = genre.trim(), year = year.trim(), disc = disc.trim(),
    )

    /** True when every field is blank, i.e. nothing would change (a cover alone can still be written). */
    fun isEmpty(): Boolean = normalized().let {
        it.artist.isEmpty() && it.albumArtist.isEmpty() && it.album.isEmpty() &&
            it.genre.isEmpty() && it.year.isEmpty() && it.disc.isEmpty()
    }

    /** The first problem that blocks the batch (same number rules as the single-song editor), else null. */
    fun error(): Error? {
        val n = normalized()
        return when (TagEdit(title = "x", year = n.year, disc = n.disc).error()) {
            TagEdit.Error.BadYear -> Error.BadYear
            TagEdit.Error.BadDisc -> Error.BadDisc
            else -> null
        }
    }

    /** [current] with every non-blank field replaced; everything else (title, track, lyrics...) stays. */
    fun applyTo(current: TagEdit): TagEdit {
        val n = normalized()
        val c = current.normalized()
        return c.copy(
            artist = n.artist.ifEmpty { c.artist },
            albumArtist = n.albumArtist.ifEmpty { c.albumArtist },
            album = n.album.ifEmpty { c.album },
            genre = n.genre.ifEmpty { c.genre },
            year = n.year.ifEmpty { c.year },
            disc = n.disc.ifEmpty { c.disc },
        )
    }
}

/** One field of one song that would change. Blank text means "not set". */
data class FieldChange(val field: BatchField, val before: String, val after: String)

/** A song as the plan sees it: [current] is what the file itself holds. */
data class BatchTarget(val songId: Long, val label: String, val current: TagEdit)

/** What the batch would do to one song. [after] is the full form to write (diffed against [before] on write). */
data class SongPlan(
    val songId: Long,
    val label: String,
    val before: TagEdit,
    val after: TagEdit,
    val changes: List<FieldChange>,
    val coverChange: Boolean,
) {
    /** Nothing to write for this song. */
    val isNoop: Boolean get() = changes.isEmpty() && !coverChange
}

/** One line of the preview summary: [songCount] songs get [after] for [field]. */
data class FieldSummary(val field: BatchField, val after: String, val songCount: Int)

data class BatchPlan(val items: List<SongPlan>) {
    val toWrite: List<SongPlan> get() = items.filter { !it.isNoop }
    val unchanged: Int get() = items.count { it.isNoop }
    val coverCount: Int get() = items.count { it.coverChange }

    /** Per field and new value, how many songs change; ordered by field, then by count. */
    fun summary(): List<FieldSummary> = items.flatMap { it.changes }
        .filter { it.field != BatchField.Title } // titles differ per song; the per-song list shows them
        .groupBy { it.field to it.after }
        .map { (k, v) -> FieldSummary(k.first, k.second, v.size) }
        .sortedWith(compareBy({ it.field.ordinal }, { -it.songCount }, { it.after }))
}

object BatchTagEdit {
    /** The preview's primary action. */
    enum class PreviewAction {
        /** Files (or a `folder.jpg`) to write: *Write to N files*. */
        Write,

        /** Some songs need file access first: *Allow file access* (anything already writable can still be written). */
        AskAccess,

        /** Nothing to write and nothing to unlock: only *Close*, with the reason. */
        Nothing,
    }

    fun previewAction(filesToWrite: Int, folderRequested: Boolean, needAccess: Int): PreviewAction = when {
        needAccess > 0 -> PreviewAction.AskAccess
        filesToWrite > 0 || folderRequested -> PreviewAction.Write
        else -> PreviewAction.Nothing
    }

    /**
     * Builds the preview. Pure: it reads nothing and writes nothing. A song whose values already equal the
     * request has no changes (so a repeat of the same batch is a no-op); [withCover] marks every song for a new cover.
     * [titles] (song id to new title, from an album lookup) sets a title per song; a blank or missing entry keeps it.
     *
     * [keepEquivalent] (on for album lookup proposals, D-118): a text field whose new value differs from the song's
     * only in letter case, diacritics or spacing ([sameText]) keeps the song's value, so it is neither previewed nor
     * written. Off for the batch form, where a typed case fix is what the user asked for.
     */
    fun plan(
        fields: BatchTagFields,
        targets: List<BatchTarget>,
        withCover: Boolean,
        titles: Map<Long, String> = emptyMap(),
        keepEquivalent: Boolean = false,
    ): BatchPlan =
        BatchPlan(
            targets.map { t ->
                val before = t.current.normalized()
                val newTitle = titles[t.songId]?.trim().orEmpty()
                val raw = fields.applyTo(before).let { if (newTitle.isNotEmpty()) it.copy(title = newTitle) else it }
                val after = if (keepEquivalent) keepingEquivalent(before, raw) else raw
                SongPlan(t.songId, t.label, before, after, diff(before, after), withCover)
            },
        )

    /**
     * True when [a] and [b] are the same text apart from letter case, diacritics and surrounding or repeated spaces
     * (the library search's folding). Two blank values are the same; a blank and a set value are not.
     */
    fun sameText(a: String, b: String): Boolean = fold(a) == fold(b)

    private val SPACES = Regex("\\s+")

    private fun fold(s: String): String = normalizeForSearch(s.trim().replace(SPACES, " "))

    private fun keepingEquivalent(before: TagEdit, after: TagEdit): TagEdit {
        fun keep(old: String, new: String) = if (old.isNotBlank() && sameText(old, new)) old else new
        return after.copy(
            title = keep(before.title, after.title),
            artist = keep(before.artist, after.artist),
            albumArtist = keep(before.albumArtist, after.albumArtist),
            album = keep(before.album, after.album),
            genre = keep(before.genre, after.genre),
        )
    }

    private fun diff(b: TagEdit, a: TagEdit): List<FieldChange> = buildList {
        if (a.title != b.title) add(FieldChange(BatchField.Title, b.title, a.title))
        if (a.artist != b.artist) add(FieldChange(BatchField.Artist, b.artist, a.artist))
        if (a.albumArtist != b.albumArtist) add(FieldChange(BatchField.AlbumArtist, b.albumArtist, a.albumArtist))
        if (a.album != b.album) add(FieldChange(BatchField.Album, b.album, a.album))
        if (a.genre != b.genre) add(FieldChange(BatchField.Genre, b.genre, a.genre))
        if (a.yearOrNull() != b.yearOrNull()) add(FieldChange(BatchField.Year, b.year, a.year))
        if (a.discOrNull() != b.discOrNull()) add(FieldChange(BatchField.Disc, b.disc, a.disc))
    }
}

/** How one file ended up. */
/** [NeedsRepair]: not written because the file has an interrupted tag write to settle first (D-118). */
enum class FileOutcome { Written, WriteFailed, LibraryFailed, Skipped, NeedsRepair }

/** Per-file results of a batch run, for the report. */
data class BatchReport(val entries: List<Entry>) {
    /** [problem] is why a file was skipped or not written (D-121), shown in the report; null when written. */
    data class Entry(
        val songId: Long,
        val label: String,
        val outcome: FileOutcome,
        val problem: de.yurtemre.sonora.shared.fileops.TagProblem? = null,
    )

    fun count(o: FileOutcome): Int = entries.count { it.outcome == o }
    val succeeded: Int get() = count(FileOutcome.Written)
    val failed: Int get() = entries.size - succeeded - count(FileOutcome.Skipped)
    val allSucceeded: Boolean get() = entries.isNotEmpty() && failed == 0 && count(FileOutcome.Skipped) == 0
}

/** Checks for a cover image picked from the device. */
object CoverImage {
    /** Larger images bloat every file of the batch; refuse rather than write them. */
    const val MAX_BYTES = 8 * 1024 * 1024

    enum class Problem { Empty, TooLarge, NotJpegOrPng }

    fun mimeOf(bytes: ByteArray): String? = when {
        bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        bytes.size > 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "image/png"
        else -> null
    }

    fun problem(bytes: ByteArray): Problem? = when {
        bytes.isEmpty() -> Problem.Empty
        bytes.size > MAX_BYTES -> Problem.TooLarge
        mimeOf(bytes) == null -> Problem.NotJpegOrPng
        else -> null
    }
}
