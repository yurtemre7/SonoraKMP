package de.yurtemre.sonora.platform

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.content.ContentResolver
import de.yurtemre.sonora.permissions.StorageAccess
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import de.yurtemre.sonora.shared.fileops.AtomicFileReplace
import de.yurtemre.sonora.shared.fileops.DirSync
import de.yurtemre.sonora.shared.fileops.RepairItem
import de.yurtemre.sonora.shared.fileops.RestoreOutcome
import de.yurtemre.sonora.shared.fileops.TagWriteEntry
import de.yurtemre.sonora.shared.fileops.TagWriteJournalStore
import de.yurtemre.sonora.shared.fileops.TargetState
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.library.TagWriteRoute
import de.yurtemre.sonora.shared.scan.TagWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Scoped-storage plumbing for the tag editors (single, batch, album lookup). A file MediaStore lists is written through
 * its MediaStore URI: the user approves a system prompt, the audio is copied to a temp file, edited with jaudiotagger
 * and copied back. A file only the library folder walk found (not in MediaStore) is written the same way through a
 * `file://` URI once the app holds file access ([StorageAccess], the folder actions' grant); without it the editors
 * ask for that access instead of giving up ([TagWriteRoute]). The original is only overwritten after the temp copy was
 * edited successfully.
 */
object TagFileAccess {
    /** Where [path] can be written: [uri] is set for [TagWriteRoute.MediaStore] and [TagWriteRoute.DirectFile]. */
    class Target(val route: TagWriteRoute, val uri: Uri?)

    /** Resolves how the file at [path] can be edited (see [TagWriteRoute]); re-resolve after access was granted. */
    suspend fun resolve(context: Context, path: String): Target = withContext(Dispatchers.IO) {
        mediaStoreUri(context, path)?.let { return@withContext Target(TagWriteRoute.MediaStore, it) }
        val file = File(path)
        val writable = runCatching { file.isFile && file.canRead() && file.canWrite() }.getOrDefault(false)
        // Access only matters for a file the app can't write yet (and asking the system can throw on odd setups).
        val hasAccess = !writable && runCatching { StorageAccess.hasAccess(context) }.getOrDefault(false)
        val route = TagWriteRoute.pick(indexed = false, writable = writable, hasAccess = hasAccess)
        Target(route, if (route == TagWriteRoute.DirectFile) Uri.fromFile(file) else null)
    }

    /** One song as the batch editors see it: [tags] are the file's own, null when it can't be read (or reached yet). */
    class Loaded(val song: Song, val route: TagWriteRoute, val uri: Uri?, val tags: TagEdit?) {
        val editable: Boolean get() = uri != null && tags != null
    }

    /** Resolves and reads every song of a batch (one place for the batch sheet and the album batch apply). */
    suspend fun load(context: Context, songs: List<Song>): List<Loaded> = withContext(Dispatchers.IO) {
        songs.map { s ->
            val target = resolve(context, s.filePath)
            val u = target.uri
            Loaded(s, target.route, u, if (u != null) readEditable(context, u, s.filePath, s.title) else null)
        }
    }

    /** MediaStore URI of the file at [path] (also under its `/sdcard` alias), or null when it is not indexed. */
    private fun mediaStoreUri(context: Context, path: String): Uri? {
        val aliases = listOf(path, de.yurtemre.sonora.shared.scan.DirectoryScanner.pathKey(path)).distinct()
        return aliases.firstNotNullOfOrNull { p ->
            runCatching {
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID),
                    "${MediaStore.Audio.Media.DATA} = ?", arrayOf(p), null,
                )?.use { c -> if (c.moveToFirst()) ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0)) else null }
            }.getOrNull()
        }
    }

    /** True for a MediaStore URI (the only kind the system write prompt takes); `file://` targets need none. */
    private fun isMediaStore(uri: Uri): Boolean = uri.scheme == ContentResolver.SCHEME_CONTENT && uri.authority == MediaStore.AUTHORITY

    /**
     * The system prompt to launch before writing [uri], or null when none is needed. API 30+: write request
     * (unless this process already holds the grant); API 29: only when a probe throws RecoverableSecurityException.
     */
    fun writeRequest(context: Context, uri: Uri): IntentSender? {
        if (!isMediaStore(uri)) return null
        if (Build.VERSION.SDK_INT >= 30) {
            val granted = context.checkUriPermission(
                uri, android.os.Process.myPid(), android.os.Process.myUid(), android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            return if (granted) null else MediaStore.createWriteRequest(context.contentResolver, listOf(uri)).intentSender
        }
        if (Build.VERSION.SDK_INT == 29) {
            try {
                context.contentResolver.openFileDescriptor(uri, "rw")?.close()
            } catch (e: RecoverableSecurityException) {
                return e.userAction.actionIntent.intentSender
            } catch (_: Exception) {}
        }
        return null
    }

    /**
     * The system prompts for a whole batch, in order (empty when none is needed). API 30+: write requests for every
     * MediaStore URI this process holds no grant for yet, at most [chunk] URIs per prompt. API 29: the first file whose
     * probe throws RecoverableSecurityException (ask again after each approval; one file fits per prompt). Throws when
     * the system refuses to build a request: the caller must report it, never write without the grant.
     */
    fun writeRequests(context: Context, uris: List<Uri>, chunk: Int = WRITE_REQUEST_CHUNK): List<IntentSender> {
        val media = uris.filter(::isMediaStore).distinct()
        if (Build.VERSION.SDK_INT >= 30) {
            val missing = media.filter {
                context.checkUriPermission(
                    it, android.os.Process.myPid(), android.os.Process.myUid(), android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            return missing.chunked(chunk).map { MediaStore.createWriteRequest(context.contentResolver, it).intentSender }
        }
        return listOfNotNull(media.firstNotNullOfOrNull { writeRequest(context, it) })
    }

    /** URIs per write prompt: one request carries its URIs through binder, so huge batches are split. */
    const val WRITE_REQUEST_CHUNK = 200

    /** The file's real tags as an editable form, or null when the file can't be read (then it must not be edited). */
    suspend fun readEditable(context: Context, uri: Uri, path: String, fallbackTitle: String): TagEdit? = withContext(Dispatchers.IO) {
        val temp = copyOut(context, uri, path.substringAfterLast('.', "")) ?: return@withContext null
        try { TagWriter.readEditable(temp, fallbackTitle) } finally { temp.delete() }
    }

    /**
     * Writes [edit] into the file behind [uri], changing only fields that differ from [baseline] (plus the front
     * cover when [cover] is set, e.g. one the user picked from the Cover Art Archive). Returns the
     * failure, or null on success. The file is never left half written (D-118): a `file://` target is replaced whole
     * (temp file in its folder, then a rename); an in-place write keeps a durable, journaled backup of the original
     * until the new bytes are verified, restores it on failure, and [recoverInterrupted] restores it after a crash.
     */
    suspend fun write(context: Context, uri: Uri, path: String, edit: TagEdit, baseline: TagEdit, cover: ByteArray? = null): Throwable? =
        withContext(Dispatchers.IO) {
            // Never write while start-up recovery may still be restoring files (one gate for every editor).
            runCatching { recovery?.await() }
            val ext = path.substringAfterLast('.', "")
            var original: File? = null
            var edited: File? = null
            try {
                original = copyOut(context, uri, ext) ?: return@withContext IllegalStateException("cannot read file")
                edited = File.createTempFile("tagedit_", if (ext.isEmpty()) null else ".$ext", context.cacheDir)
                original.copyTo(edited, overwrite = true)
                TagWriter.write(edited, edit, baseline, cover) // throws on unsupported/damaged files; the original is untouched until here
                // A file written directly is swapped in whole (temp file in its folder + rename); a MediaStore URI, or a
                // folder that refuses the rename, is overwritten in place under the journal.
                val direct = uri.scheme == ContentResolver.SCHEME_FILE &&
                    uri.path?.let { AtomicFileReplace.replace(File(it), edited, OsDirSync) } == true
                if (!direct) writeJournaled(context, uri, path, original, edited)
                awaitScan(context, path)
                null
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                t
            } finally {
                edited?.delete()
                original?.delete()
            }
        }

    /** Directory sync through `fsync(2)` on the folder (a rename or new file then survives a power cut). */
    private val OsDirSync = DirSync { dir ->
        runCatching {
            val fd = Os.open(dir.path, OsConstants.O_RDONLY, 0)
            try { Os.fsync(fd) } finally { Os.close(fd) }
        }
    }

    /** The crash-safe journal of in-place writes (`files/tag_journal`, see [TagWriteJournalStore]). */
    private fun journal(context: Context) = TagWriteJournalStore(File(context.filesDir, JOURNAL_DIR), OsDirSync)

    /**
     * "rwt" truncates before writing, so the original is first backed up durably and journaled ([TagWriteJournalStore]),
     * and the entry moves to Writing before the file is opened. The new bytes are synced and verified by SHA-256 before
     * the entry goes. If the file never opened, nothing changed and the entry goes at once; otherwise a failure puts the
     * backup back (synced, verified). If even that fails, or the process dies meanwhile, the entry and backup stay and
     * [recoverInterrupted] settles the file on the next start ([TagWriteJournal.decide]).
     */
    private fun writeJournaled(context: Context, uri: Uri, path: String, original: File, edited: File) {
        val journal = journal(context)
        var entry = journal.begin(uri.toString(), path, original, edited)
        var opened = false
        try {
            entry = journal.markWriting(entry)
            overwrite(context, uri, edited) { opened = true }
            val now = hashOf(context, uri)
            if (now?.sha256 != entry.editedSha256) throw IllegalStateException("write not verified: ${now?.size} of ${entry.editedSize} bytes")
        } catch (t: Throwable) {
            if (!opened) {
                journal.finish(entry) // the file was never opened, so it is still the original
            } else if (restoreFile(context, entry, journal.backupOf(entry)) == RestoreOutcome.Restored) {
                journal.finish(entry)
            } else {
                journal.release(entry) // kept: the next start settles it
            }
            throw t
        }
        journal.finish(entry)
    }

    /** Start-up recovery; [write] waits for it. Set once by [startRecovery]. */
    @Volatile
    private var recovery: Deferred<Unit>? = null

    private val repairState = MutableStateFlow<List<RepairItem>>(emptyList())

    /** Interrupted writes recovery could not settle by itself (Settings › Library offers to repair them). */
    val repairs: StateFlow<List<RepairItem>> = repairState

    /** Runs [recoverInterrupted] once in [scope] (app start); tag writes wait for it. */
    fun startRecovery(context: Context, scope: CoroutineScope) {
        if (recovery != null) return
        recovery = scope.async(Dispatchers.IO) { recoverInterrupted(context.applicationContext); Unit }
    }

    /**
     * Settles every write that a crash or process death cut off ([TagWriteJournal.decide]): restores a file still cut
     * off by our own write, drops entries whose file is complete, sets aside files that changed since or no longer
     * exist, and publishes the rest in [repairs]. Never throws; returns the number of files restored.
     */
    fun recoverInterrupted(context: Context): Int = runCatching {
        val dir = File(context.filesDir, JOURNAL_DIR)
        if (!dir.isDirectory) { repairState.value = emptyList(); return@runCatching 0 }
        val report = TagWriteJournalStore(dir, OsDirSync).recover(
            inspect = { e -> inspect(context, e) },
            restore = { e, backup -> restoreFile(context, e, backup) },
        )
        repairState.value = report.repairs
        report.restored.size
    }.getOrDefault(0)

    /** The owner chose to restore [items] (after any write grant): returns how many were restored. */
    suspend fun restoreRepairs(context: Context, items: List<RepairItem>): Int = withContext(Dispatchers.IO) {
        val store = journal(context)
        val done = items.count { store.restoreNow(it.entry) { e, backup -> restoreFile(context, e, backup) } == RestoreOutcome.Restored }
        recoverInterrupted(context)
        done
    }

    /** The owner chose to keep [items] as they are: their backups go aside (kept 30 days, never restored by themselves). */
    suspend fun keepRepairs(context: Context, items: List<RepairItem>) = withContext(Dispatchers.IO) {
        val store = journal(context)
        items.forEach { store.setAside(it.entry) }
        recoverInterrupted(context)
    }

    /** Reads the file now: whether it exists, its size and hash, and whether it is a cut-off copy of the edit. */
    private fun inspect(context: Context, e: TagWriteEntry): TargetState {
        val file = File(e.path)
        val modified = runCatching { file.lastModified() }.getOrDefault(0L).takeIf { it > 0 }
        val stream = try {
            context.contentResolver.openInputStream(Uri.parse(e.uri))
        } catch (_: java.io.FileNotFoundException) {
            null
        } catch (_: Exception) {
            return TargetState(exists = true) // can't read it now (e.g. no permission yet): try again later
        }
        if (stream == null) {
            val exists = runCatching { file.exists() }.getOrDefault(true)
            return TargetState(exists = exists)
        }
        val d = stream.use { TagWriteJournalStore.digest(it, e.editedChunks) }
        return TargetState(exists = true, size = d.size, sha256 = d.sha256, prefixOfEdited = d.prefixOf, modifiedMs = modified)
    }

    /** Copies [backup] back over the file (synced) and checks it against the original's hash. */
    private fun restoreFile(context: Context, e: TagWriteEntry, backup: File): RestoreOutcome = try {
        val uri = Uri.parse(e.uri)
        overwrite(context, uri, backup) {}
        if (hashOf(context, uri)?.sha256 == e.originalSha256) {
            runCatching { MediaScannerConnection.scanFile(context, arrayOf(e.path), null, null) }
            RestoreOutcome.Restored
        } else {
            RestoreOutcome.Failed
        }
    } catch (_: SecurityException) {
        RestoreOutcome.NeedsGrant // e.g. a MediaStore file after a reboot: Settings › Library asks for the grant
    } catch (_: Exception) {
        RestoreOutcome.Failed
    }

    /** Size and SHA-256 of the file behind [uri], or null when it can't be read. */
    private fun hashOf(context: Context, uri: Uri): TagWriteJournalStore.Digest? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { TagWriteJournalStore.digest(it, null) }
    }.getOrNull()

    private const val JOURNAL_DIR = "tag_journal"

    /** Truncates and rewrites the file behind [uri] with [source], then `fsync`s it. [onOpened] runs once it is open. */
    private fun overwrite(context: Context, uri: Uri, source: File, onOpened: () -> Unit) {
        val pfd = context.contentResolver.openFileDescriptor(uri, "rwt") ?: throw IllegalStateException("cannot open file")
        onOpened()
        ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
            source.inputStream().use { it.copyTo(out) }
            out.flush()
            out.fd.sync()
        }
    }

    private fun copyOut(context: Context, uri: Uri, ext: String): File? {
        var t: File? = null
        return try {
            t = File.createTempFile("tagedit_", if (ext.isEmpty()) null else ".$ext", context.cacheDir)
            val ok = context.contentResolver.openInputStream(uri)?.use { i -> t.outputStream().use { i.copyTo(it) }; true } ?: false
            if (ok) t else { t.delete(); null }
        } catch (_: Exception) {
            t?.delete() // never hand back (or leak) a partial copy
            null
        }
    }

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
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(Unit) {}
                }
            }
        }
    }
}
