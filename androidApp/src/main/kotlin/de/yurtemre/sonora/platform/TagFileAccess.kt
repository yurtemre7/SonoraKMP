package de.yurtemre.sonora.platform

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.system.Os
import android.system.OsConstants
import android.util.Log
import de.yurtemre.sonora.shared.fileops.AccessChannel
import de.yurtemre.sonora.shared.fileops.AccessDecision
import de.yurtemre.sonora.shared.fileops.AccessGrant
import de.yurtemre.sonora.shared.fileops.AudioContainer
import de.yurtemre.sonora.shared.fileops.AudioFormatSniffer
import de.yurtemre.sonora.shared.fileops.DirSync
import de.yurtemre.sonora.shared.fileops.FileAccessPolicy
import de.yurtemre.sonora.shared.fileops.RepairItem
import de.yurtemre.sonora.shared.fileops.RepairOutcome
import de.yurtemre.sonora.shared.fileops.TagFileBusyException
import de.yurtemre.sonora.shared.fileops.TagProblem
import de.yurtemre.sonora.shared.fileops.TagTarget
import de.yurtemre.sonora.shared.fileops.TagWriteEngine
import de.yurtemre.sonora.shared.fileops.TagWriteEntry
import de.yurtemre.sonora.shared.fileops.TagWriteJournalStore
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.scan.Mp4LongOffsetsException
import de.yurtemre.sonora.shared.scan.OggOpusDamagedException
import de.yurtemre.sonora.shared.scan.OggOpusException
import de.yurtemre.sonora.shared.fileops.TagFileChangedException
import de.yurtemre.sonora.shared.scan.TagFormatException
import de.yurtemre.sonora.shared.scan.TagWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileNotFoundException

/**
 * The tag editors' file access (single, batch, album lookup, repair), D-121. [WriteAccess] picks the channel by probe
 * (All files access first); the file is copied to the cache under the name its real container needs, read or edited
 * there (jaudiotagger, or our Opus writer), and written back in place by [TagWriteEngine] under the D-118 journal.
 * Every failure comes back as a [TagProblem] with its cause and is logged under [WriteAccess.LOG_TAG]; nothing is
 * swallowed.
 */
object TagFileAccess {
    /** One song as the editors see it: its file's own [tags], or the [problem] why it can't be edited. */
    class Loaded(
        val song: Song,
        val access: WriteAccess.Resolved?,
        val tags: TagEdit?,
        val container: AudioContainer?,
        val problem: TagProblem?,
    ) {
        val write: AccessDecision? get() = access?.write

        /** Writable now, or after the per-file MediaStore prompt (its URI is [mediaUri]). */
        val editable: Boolean get() = tags != null && problem == null && when (val w = write) {
            is AccessDecision.Ready -> true
            is AccessDecision.NeedsGrant -> w.fallback == AccessChannel.MediaStore
            else -> false
        }

        /** What would unblock this song (All files access, a restart, a folder, the legacy dialog), or null. */
        val grant: AccessGrant?
            get() = when {
                problem?.kind == TagProblem.Kind.NoAccess || problem?.kind == TagProblem.Kind.RestartToApply ->
                    (access?.read as? AccessDecision.NeedsGrant)?.grant ?: (access?.write as? AccessDecision.NeedsGrant)?.grant
                tags != null -> (write as? AccessDecision.NeedsGrant)?.grant
                else -> null
            }

        /** Needs a grant before it can be read or written (and has no prompt-only fallback). */
        val needsAccess: Boolean get() = grant != null && !editable

        /** The MediaStore URI to ask a write prompt for, when that fallback is what this song needs. */
        val mediaUri: Uri? get() = (write as? AccessDecision.NeedsGrant)?.takeIf { it.fallback == AccessChannel.MediaStore }?.let { access?.mediaUri }
    }

    /** Reads one song for editing (never throws). */
    suspend fun open(context: Context, song: Song): Loaded = withContext(Dispatchers.IO) {
        if (CueVirtualSongs.isVirtual(song.id)) return@withContext Loaded(song, null, null, null, TagProblem(TagProblem.Kind.VirtualTrack))
        val resolved = try {
            WriteAccess.resolve(context, song.filePath)
        } catch (t: Throwable) {
            return@withContext Loaded(song, null, null, null, problemOf(t, "resolve", song.filePath))
        }
        val read = resolved.read
        if (read !is AccessDecision.Ready) {
            val p = FileAccessPolicy.problemOf(read)
            Log.w(WriteAccess.LOG_TAG, "can't read ${resolved.path}: $read")
            return@withContext Loaded(song, resolved, null, null, p)
        }
        val target = resolved.target(context, read.channel)
        var temp: File? = null
        try {
            val container = containerOf(target)
            if (!container.editable) {
                Log.w(WriteAccess.LOG_TAG, "format ${container.label} can't be edited: ${resolved.path}")
                return@withContext Loaded(song, resolved, null, container, TagProblem(TagProblem.Kind.UnsupportedFormat, format = container.label))
            }
            temp = cacheFile(context, container)
            TagWriteEngine.copyOut(target, temp)
            val tags = TagWriter.read(temp, container, song.title)
            Loaded(song, resolved, tags, container, null)
        } catch (t: Throwable) {
            Loaded(song, resolved, null, null, problemOf(t, "read", resolved.path))
        } finally {
            temp?.delete()
        }
    }

    /** Reads every song of a batch (the batch sheet and the album batch apply). */
    suspend fun load(context: Context, songs: List<Song>): List<Loaded> = songs.map { open(context, it) }

    /** The container of the target, by its first bytes (the name only breaks a tie). */
    private fun containerOf(target: TagTarget): AudioContainer =
        AudioFormatSniffer.sniff(TagWriteEngine.head(target, AudioFormatSniffer.HEAD_BYTES), target.path.substringAfterLast('.', ""))

    /** A private cache file named with the container's extension, so the tag library picks the right reader. */
    private fun cacheFile(context: Context, container: AudioContainer): File =
        File.createTempFile("tagedit_", ".${container.taggerExt ?: "bin"}", context.cacheDir)

    /**
     * Writes [edit] into the song's file, changing only fields that differ from [baseline] (plus the front cover when
     * [cover] is set). Returns the problem, or null on success. Re-resolves the channel now (a grant may have changed
     * since the file was read). The file is never left half written ([TagWriteEngine], D-118).
     */
    suspend fun write(context: Context, song: Song, edit: TagEdit, baseline: TagEdit, cover: ByteArray? = null): TagProblem? =
        withContext(Dispatchers.IO) {
            if (CueVirtualSongs.isVirtual(song.id)) return@withContext TagProblem(TagProblem.Kind.VirtualTrack)
            // Never write while start-up recovery may still be restoring files (one gate for every editor).
            runCatching { recovery?.await() }
            var path = song.filePath
            var original: File? = null
            var edited: File? = null
            try {
                val resolved = WriteAccess.resolve(context, song.filePath)
                path = resolved.path
                val decision = resolved.write
                if (decision !is AccessDecision.Ready) {
                    Log.w(WriteAccess.LOG_TAG, "can't write $path: $decision")
                    return@withContext FileAccessPolicy.problemOf(decision)
                }
                val target = resolved.target(context, decision.channel)
                // One write or restore at a time: copy-out, write and verify happen under the lock.
                fileLock.withLock {
                    if (journal(context).unfinishedFor(target.id, path) != null) throw TagFileBusyException(unfinished = true)
                    val container = containerOf(target)
                    if (!container.editable) return@withContext TagProblem(TagProblem.Kind.UnsupportedFormat, format = container.label)
                    val o = cacheFile(context, container).also { original = it }
                    TagWriteEngine.copyOut(target, o)
                    val e = cacheFile(context, container).also { edited = it }
                    o.copyTo(e, overwrite = true)
                    TagWriter.write(e, container, edit, baseline, cover) // the original is untouched until here
                    TagWriteEngine.write(target, o, e, journal(context)) { recoverLocked(context) }
                }
                awaitScan(context, path)
                null
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                problemOf(t, "write", path)
            } finally {
                edited?.delete()
                original?.delete()
            }
        }

    /** A failure as a [TagProblem], logged with its cause. */
    private fun problemOf(t: Throwable, what: String, path: String): TagProblem {
        Log.w(WriteAccess.LOG_TAG, "$what failed for $path", t)
        val detail = WriteAccess.describe(t) + (WriteAccess.errnoOf(t)?.let { " [$it]" } ?: "")
        return when (t) {
            is TagFileBusyException -> TagProblem(TagProblem.Kind.NeedsRepair)
            is OggOpusDamagedException -> TagProblem(TagProblem.Kind.Damaged, detail)
            is Mp4LongOffsetsException -> TagProblem(TagProblem.Kind.AudioAtRisk)
            is TagFileChangedException -> TagProblem(TagProblem.Kind.ChangedWhileEditing, detail)
            is TagFormatException, is OggOpusException -> TagProblem(TagProblem.Kind.Unreadable, detail)
            is SecurityException -> TagProblem(TagProblem.Kind.NoAccess, detail)
            is FileNotFoundException -> when (WriteAccess.classify(t).outcome) {
                de.yurtemre.sonora.shared.fileops.Probe.Outcome.Missing -> TagProblem(TagProblem.Kind.Missing, detail)
                de.yurtemre.sonora.shared.fileops.Probe.Outcome.Denied -> TagProblem(TagProblem.Kind.NoAccess, detail)
                else -> TagProblem(TagProblem.Kind.IoError, detail)
            }
            else -> TagProblem(TagProblem.Kind.IoError, detail)
        }
    }

    /** Serializes every tag write, restore and recovery pass of the process (writes are one file at a time anyway). */
    private val fileLock = Mutex()

    /**
     * Runs [action], which renames, moves or deletes music files, while no tag write is going on, so it never takes a
     * half-written file away. It returns where files went (old path to new one): interrupted writes stay repairable there.
     */
    suspend fun <T> whileNoWrites(context: Context, movedBy: (T) -> Map<String, String>, action: suspend () -> T): T = fileLock.withLock {
        action().also { result ->
            runCatching { journal(context).follow(movedBy(result)) { Uri.fromFile(File(it)).toString() } }.onFailure { Log.w(WriteAccess.LOG_TAG, "interrupted writes can't follow", it) }
        }
    }

    /** Directory sync through `fsync(2)` on the folder (a rename or new file then survives a power cut). */
    internal val OsDirSync = DirSync { dir ->
        runCatching {
            val fd = Os.open(dir.path, OsConstants.O_RDONLY, 0)
            try { Os.fsync(fd) } finally { Os.close(fd) }
        }
    }

    /** The crash-safe journal of in-place writes (`files/tag_journal`, see [TagWriteJournalStore]). */
    private fun journal(context: Context) = TagWriteJournalStore(File(context.filesDir, JOURNAL_DIR), OsDirSync)

    /**
     * The channel to inspect or restore a journaled file through. With All files access the real path works without
     * any per-file grant (also after a reboot, unlike a MediaStore grant); otherwise the URI the write used.
     */
    private fun targetFor(context: Context, e: TagWriteEntry): TagTarget {
        val uri = Uri.parse(e.uri)
        if (uri.scheme == "file") return FileTarget(uri.path ?: e.path)
        if (WriteAccess.hasFileAccess(context) && File(e.path).exists()) return FileTarget(e.path)
        return ContentTarget(context, uri, e.path)
    }

    /** Start-up recovery; [write] waits for it. Set once by [startRecovery]. */
    @Volatile
    private var recovery: Deferred<Unit>? = null

    private val repairState = MutableStateFlow<List<RepairItem>>(emptyList())

    /** Interrupted writes recovery could not settle by itself (Settings › Cleanup and files offers to repair them). */
    val repairs: StateFlow<List<RepairItem>> = repairState

    /** Runs recovery once in [scope] (app start); tag writes wait for it. */
    fun startRecovery(context: Context, scope: CoroutineScope) {
        if (recovery != null) return
        val app = context.applicationContext
        recovery = scope.async(Dispatchers.IO) { fileLock.withLock { recoverLocked(app) }; Unit }
    }

    /** Re-checks the repair list (after a grant changed what recovery can reach). */
    suspend fun recheckRepairs(context: Context) = withContext(Dispatchers.IO) { fileLock.withLock { recoverLocked(context) } }

    /**
     * Settles every write that a crash or process death cut off (D-118 decide table, unchanged), and publishes the rest
     * in [repairs]. Never throws; returns the number of files restored. Hold [fileLock].
     */
    private fun recoverLocked(context: Context): Int = try {
        val dir = File(context.filesDir, JOURNAL_DIR)
        if (!dir.isDirectory) {
            repairState.value = emptyList()
            0
        } else {
            val report = TagWriteJournalStore(dir, OsDirSync).recover(
                inspect = { e -> TagWriteEngine.inspect(targetFor(context, e), e) },
                restore = { e, backup -> restoreAndScan(context, e, backup) },
            )
            repairState.value = report.repairs
            report.restored.size
        }
    } catch (t: Throwable) {
        Log.w(WriteAccess.LOG_TAG, "recovery failed", t)
        0
    }

    private fun restoreAndScan(context: Context, e: TagWriteEntry, backup: File) =
        TagWriteEngine.restore(targetFor(context, e), e, backup).also {
            if (it == de.yurtemre.sonora.shared.fileops.RestoreOutcome.Restored) {
                runCatching { MediaScannerConnection.scanFile(context, arrayOf(e.path), null, null) }
            }
        }

    /** What the owner's *Restore originals* did, per file. */
    class RepairSummary(val restored: Int, val changed: Int, val failed: Int)

    /** URIs among [items] that only a MediaStore write prompt can reach (no file access held). */
    fun repairGrantUris(context: Context, items: List<RepairItem>): List<Uri> =
        if (WriteAccess.hasFileAccess(context)) emptyList()
        else items.map { Uri.parse(it.entry.uri) }.filter { it.scheme == "content" && it.authority == android.provider.MediaStore.AUTHORITY }

    /**
     * The owner chose to restore [items], the ones they were shown (after any grant). Each is decided again with the
     * file as it is now ([TagWriteJournalStore.restoreNow]); the list is rebuilt afterwards.
     */
    suspend fun restoreRepairs(context: Context, items: List<RepairItem>): RepairSummary = withContext(Dispatchers.IO) {
        fileLock.withLock {
            val store = journal(context)
            val outcomes = items.map { item ->
                runCatching {
                    store.restoreNow(
                        item,
                        inspect = { e -> TagWriteEngine.inspect(targetFor(context, e), e) },
                        restore = { e, backup -> restoreAndScan(context, e, backup) },
                    )
                }.getOrElse { t ->
                    Log.w(WriteAccess.LOG_TAG, "repair failed for ${item.entry.path}", t)
                    RepairOutcome.Failed
                }
            }
            recoverLocked(context)
            RepairSummary(
                restored = outcomes.count { it == RepairOutcome.Restored || it == RepairOutcome.Settled },
                changed = outcomes.count { it == RepairOutcome.Changed },
                failed = outcomes.count { it == RepairOutcome.Failed || it == RepairOutcome.NeedsGrant },
            )
        }
    }

    /** The owner chose to keep [items] as they are: their backups go aside (deleted after 30 days, never restored). */
    suspend fun keepRepairs(context: Context, items: List<RepairItem>) = withContext(Dispatchers.IO) {
        fileLock.withLock {
            val store = journal(context)
            items.forEach { runCatching { store.setAside(it.entry, expires = true) } }
            recoverLocked(context)
        }
    }

    private const val JOURNAL_DIR = "tag_journal"

    /**
     * Asks the media scanner to re-index [path] and waits (bounded) for it, so a library sync that runs right
     * after a save reads the new tags instead of the stale index.
     */
    private suspend fun awaitScan(context: Context, path: String) {
        withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine<Unit> { cont ->
                try {
                    MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, _ ->
                        if (cont.isActive) cont.resume(Unit) {}
                    }
                } catch (t: Throwable) {
                    Log.w(WriteAccess.LOG_TAG, "media scan request failed for $path", t)
                    if (cont.isActive) cont.resume(Unit) {}
                }
            }
        }
    }
}
