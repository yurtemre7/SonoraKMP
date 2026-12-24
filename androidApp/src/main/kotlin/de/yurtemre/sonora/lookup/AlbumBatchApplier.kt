package de.yurtemre.sonora.lookup

import android.content.Context
import de.yurtemre.sonora.files.FileService
import de.yurtemre.sonora.platform.BatchTagWriter
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.platform.TagFileAccess
import de.yurtemre.sonora.shared.fileops.FolderCoverResult
import de.yurtemre.sonora.shared.library.BatchReport
import de.yurtemre.sonora.shared.library.CoverImage
import de.yurtemre.sonora.shared.metadata.AlbumApplyPlan
import de.yurtemre.sonora.shared.metadata.AlbumApplyResult
import de.yurtemre.sonora.shared.metadata.AlbumBatchApply
import de.yurtemre.sonora.shared.metadata.CombinedApplyReport
import de.yurtemre.sonora.shared.metadata.ImageResult
import de.yurtemre.sonora.shared.metadata.MusicBrainzClient
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** A `folder.jpg` the owner ticked for one album of a batch apply; saved only when the downloaded cover is a JPEG. */
class FolderChoice(val dir: String, val replaceExisting: Boolean)

/** One album of a confirmed batch apply: its plan plus the files as read for the preview. */
class AlbumApplyJob(
    val plan: AlbumApplyPlan,
    val songs: Map<Long, Song>,
    /** Songs of the album that can't be edited, with the reason (shown in the report). */
    val skipped: List<TagFileAccess.Loaded>,
    val folder: FolderChoice?,
)

sealed interface BatchApplyState {
    data object Idle : BatchApplyState

    data class Writing(
        val album: String,
        val albumsDone: Int,
        val albumsTotal: Int,
        val filesDone: Int,
        val filesTotal: Int,
        val cancelling: Boolean,
    ) : BatchApplyState

    data class Done(val report: CombinedApplyReport) : BatchApplyState
}

/**
 * Batch apply of the review list (D-118), on an app-level scope so leaving the screen does not lose it, with
 * [AlbumApplyService] keeping the process in the foreground while it writes. Starts only
 * after the combined preview's single confirm and the write grant; then, album by album: downloads the 500 px cover
 * only when that album embeds it or saves a `folder.jpg`, writes the files with the one batch writer
 * ([BatchTagWriter]), saves the `folder.jpg`, and marks the row applied only on full success
 * ([AlbumBatchApply.run]). Cancel stops after the current album.
 */
class AlbumBatchApplier(
    private val context: Context,
    private val library: LibraryRepository,
    private val files: FileService,
    private val client: MusicBrainzClient,
    private val controller: AlbumLookupController,
    /** The song being played is released from the player while its file is written (D-121). */
    private val playback: PlaybackConnection? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancel = AtomicBoolean(false)

    private val _state = MutableStateFlow<BatchApplyState>(BatchApplyState.Idle)
    val state: StateFlow<BatchApplyState> = _state.asStateFlow()

    /** Starts writing [jobs]; ignored while a batch is being written. */
    fun start(jobs: List<AlbumApplyJob>) {
        if (_state.value is BatchApplyState.Writing || jobs.isEmpty()) return
        cancel.set(false)
        val filesTotal = jobs.sumOf { it.plan.files }
        var filesBefore = 0
        _state.value = BatchApplyState.Writing(jobs.first().plan.request.albumName, 0, jobs.size, 0, filesTotal, false)
        // A foreground service holds the process while files are written (D-118); the writes themselves are journaled.
        AlbumApplyService.start(context)
        scope.launch {
            val finished = ArrayList<AlbumApplyResult>(jobs.size)
            var report: CombinedApplyReport? = null
            try {
                client.resume() // the user confirmed this batch
                report = AlbumBatchApply.run(
                    jobs,
                    nameOf = { it.plan.request.albumName },
                    isCancelled = { cancel.get() },
                    write = { job ->
                        progress(job.plan.request.albumName, filesBefore)
                        writeAlbum(job) { n -> progress(job.plan.request.albumName, filesBefore + n) }
                            .also { filesBefore += job.plan.files; finished += it }
                    },
                    onApplied = { key -> controller.markApplied(key) },
                    onProgress = { done -> _state.update { s -> if (s is BatchApplyState.Writing) s.copy(albumsDone = done) else s } },
                )
            } finally {
                // Always end in Done (the service, wake lock and sheet follow the state), even if the run threw.
                _state.value = BatchApplyState.Done(
                    report ?: CombinedApplyReport(finished.toList(), jobs.drop(finished.size).map { it.plan.request.albumName }),
                )
            }
        }
    }

    /** Stops after the album being written now. */
    fun cancel() {
        cancel.set(true)
        _state.update { s -> if (s is BatchApplyState.Writing) s.copy(cancelling = true) else s }
    }

    /** Hides the report. */
    fun dismiss() {
        if (_state.value is BatchApplyState.Done) _state.value = BatchApplyState.Idle
    }

    private fun progress(album: String, filesDone: Int) {
        _state.update { s -> if (s is BatchApplyState.Writing) s.copy(album = album, filesDone = filesDone) else s }
    }

    private suspend fun writeAlbum(job: AlbumApplyJob, onFile: (Int) -> Unit): AlbumApplyResult {
        val p = job.plan
        val url = p.request.coverImageUrl
        var jpeg: ByteArray? = null
        if (url != null && (p.embedCover || job.folder != null)) {
            val bytes = (client.fetchImage(url) as? ImageResult.Ok)?.bytes
            if (bytes == null || CoverImage.problem(bytes) != null) {
                // Same rule as the single sheet: no usable cover, nothing of this album is written.
                return AlbumApplyResult(p.key, p.request.albumName, BatchReport(emptyList()), job.folder != null, null, coverFailed = true)
            }
            jpeg = bytes
        }
        val entries = BatchTagWriter.write(context, library, p.plan, job.songs, job.skipped, if (p.embedCover) jpeg else null, playback, onFile)
        // A folder.jpg is only ever a JPEG (as in the single sheet): a PNG cover is embedded but not saved there.
        val folder = job.folder?.takeIf { jpeg != null && CoverImage.mimeOf(jpeg) == "image/jpeg" }
        val folderResult: FolderCoverResult? = if (folder != null && jpeg != null) {
            files.saveFolderCover(folder.dir, jpeg, folder.replaceExisting)
        } else null
        return AlbumApplyResult(p.key, p.request.albumName, BatchReport(entries), folder != null, folderResult)
    }
}
