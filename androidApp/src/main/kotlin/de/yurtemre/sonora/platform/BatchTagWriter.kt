package de.yurtemre.sonora.platform

import android.content.Context
import android.net.Uri
import de.yurtemre.sonora.shared.library.BatchPlan
import de.yurtemre.sonora.shared.library.BatchReport
import de.yurtemre.sonora.shared.library.FileOutcome
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * The one batch tag writer (batch tag sheet, album lookup Apply and the review list's batch apply): every file of
 * [plan] goes through [TagFileAccess.write] (copy, edit, write back) and then its library row. Files, scan waits and
 * rows commit together, so a recreated activity or a left screen can't cancel the batch between a file and its row.
 * Call it after the write grant was given ([TagFileAccess.writeRequest]).
 */
object BatchTagWriter {
    suspend fun write(
        context: Context,
        library: LibraryRepository,
        plan: BatchPlan,
        uris: Map<Long, Uri>,
        songs: Map<Long, Song>,
        skipped: List<Song>,
        cover: ByteArray?,
        onFile: (done: Int) -> Unit = {},
    ): List<BatchReport.Entry> = withContext(NonCancellable) {
        val out = mutableListOf<BatchReport.Entry>()
        skipped.forEach { out += BatchReport.Entry(it.id, it.title, FileOutcome.Skipped) }
        var done = 0
        for (item in plan.toWrite) {
            val uri = uris[item.songId]
            val song = songs[item.songId]
            val outcome = if (uri == null || song == null) {
                FileOutcome.WriteFailed
            } else {
                val failure = TagFileAccess.write(context, uri, song.filePath, item.after, item.before, if (item.coverChange) cover else null)
                if (failure is de.yurtemre.sonora.shared.fileops.TagFileBusyException) FileOutcome.NeedsRepair
                else if (failure != null) FileOutcome.WriteFailed
                else try { library.updateTags(item.songId, item.after); FileOutcome.Written } catch (_: Throwable) { FileOutcome.LibraryFailed }
            }
            out += BatchReport.Entry(item.songId, item.label, outcome)
            onFile(++done)
        }
        out
    }
}
