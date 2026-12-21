package de.yurtemre.sonora.platform

import android.content.Context
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.whileFileReleased
import de.yurtemre.sonora.shared.fileops.TagProblem
import de.yurtemre.sonora.shared.library.BatchPlan
import de.yurtemre.sonora.shared.library.BatchReport
import de.yurtemre.sonora.shared.library.FileOutcome
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * The one batch tag writer (batch tag sheet, album lookup Apply and the review list's batch apply): every file of
 * [plan] goes through [TagFileAccess.write] (re-resolved channel, copy, edit, write back in place) and then its library
 * row. Files, scan waits and rows commit together, so a recreated activity or a left screen can't cancel the batch
 * between a file and its row. Call it after any grant the batch needed was given.
 */
object BatchTagWriter {
    suspend fun write(
        context: Context,
        library: LibraryRepository,
        plan: BatchPlan,
        songs: Map<Long, Song>,
        skipped: List<TagFileAccess.Loaded>,
        cover: ByteArray?,
        playback: PlaybackConnection? = null,
        onFile: (done: Int) -> Unit = {},
    ): List<BatchReport.Entry> = withContext(NonCancellable) {
        val out = mutableListOf<BatchReport.Entry>()
        skipped.forEach { out += BatchReport.Entry(it.song.id, it.song.title, FileOutcome.Skipped, it.problem ?: TagProblem(TagProblem.Kind.NoAccess)) }
        var done = 0
        for (item in plan.toWrite) {
            val song = songs[item.songId]
            var problem: TagProblem? = null
            val outcome = if (song == null) {
                FileOutcome.WriteFailed
            } else {
                problem = playback.whileFileReleased(song.id) { TagFileAccess.write(context, song, item.after, item.before, if (item.coverChange) cover else null) }
                when {
                    problem?.kind == TagProblem.Kind.NeedsRepair -> FileOutcome.NeedsRepair
                    problem != null -> FileOutcome.WriteFailed
                    else -> try { library.updateTags(item.songId, item.after); FileOutcome.Written } catch (_: Throwable) { FileOutcome.LibraryFailed }
                }
            }
            out += BatchReport.Entry(item.songId, item.label, outcome, problem)
            onFile(++done)
        }
        out
    }
}
