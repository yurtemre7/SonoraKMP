package de.yurtemre.sonora.platform

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import de.yurtemre.sonora.permissions.StorageAccess
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.library.TagWriteRoute
import de.yurtemre.sonora.shared.scan.TagWriter
import kotlinx.coroutines.Dispatchers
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
    private fun isMediaStore(uri: Uri): Boolean = uri.scheme == android.content.ContentResolver.SCHEME_CONTENT && uri.authority == MediaStore.AUTHORITY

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
     * One system prompt for a whole batch, or null when none is needed. API 30+: a single write request
     * for every [uris] entry this process does not hold the grant for yet. API 29: the first file whose probe throws
     * RecoverableSecurityException (the caller asks again after each approval, since only one file fits per prompt).
     */
    fun writeRequest(context: Context, uris: List<Uri>): IntentSender? {
        val media = uris.filter(::isMediaStore)
        if (Build.VERSION.SDK_INT >= 30) {
            val missing = media.filter {
                context.checkUriPermission(
                    it, android.os.Process.myPid(), android.os.Process.myUid(), android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            return if (missing.isEmpty()) null else MediaStore.createWriteRequest(context.contentResolver, missing).intentSender
        }
        return media.firstNotNullOfOrNull { writeRequest(context, it) }
    }

    /** The file's real tags as an editable form, or null when the file can't be read (then it must not be edited). */
    suspend fun readEditable(context: Context, uri: Uri, path: String, fallbackTitle: String): TagEdit? = withContext(Dispatchers.IO) {
        val temp = copyOut(context, uri, path.substringAfterLast('.', "")) ?: return@withContext null
        try { TagWriter.readEditable(temp, fallbackTitle) } finally { temp.delete() }
    }

    /**
     * Writes [edit] into the file behind [uri], changing only fields that differ from [baseline] (plus the front
     * cover when [cover] is set, e.g. one the user picked from the Cover Art Archive). Returns the
     * failure, or null on success. The untouched original is kept in a temp copy until the new bytes are fully
     * written; if writing fails midway it is written back, and if even that fails it is kept (in `tag_recovery/`,
     * or where it already is if that copy fails too).
     */
    suspend fun write(context: Context, uri: Uri, path: String, edit: TagEdit, baseline: TagEdit, cover: ByteArray? = null): Throwable? =
        withContext(Dispatchers.IO) {
            val ext = path.substringAfterLast('.', "")
            var original: File? = null
            var edited: File? = null
            var keepOriginal = false
            try {
                original = copyOut(context, uri, ext) ?: return@withContext IllegalStateException("cannot read file")
                edited = File.createTempFile("tagedit_", if (ext.isEmpty()) null else ".$ext", context.cacheDir)
                original.copyTo(edited, overwrite = true)
                TagWriter.write(edited, edit, baseline, cover) // throws on unsupported/damaged files; the original is untouched until here
                try {
                    overwrite(context, uri, edited)
                } catch (t: Throwable) {
                    // "wt" truncated the file before failing: put the original bytes back.
                    try { overwrite(context, uri, original) } catch (restore: Throwable) {
                        t.addSuppressed(restore)
                        val kept = File(context.cacheDir, "tag_recovery").apply { mkdirs() }
                            .let { File(it, "${System.currentTimeMillis()}_${path.substringAfterLast('/')}") }
                        // Only drop the original temp copy once a recovery copy really exists.
                        if (runCatching { original.copyTo(kept, overwrite = true) }.isFailure) {
                            kept.delete()
                            keepOriginal = true
                        }
                    }
                    throw t
                }
                awaitScan(context, path)
                null
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                t
            } finally {
                edited?.delete()
                if (!keepOriginal) original?.delete()
            }
        }

    private fun overwrite(context: Context, uri: Uri, source: File) {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("cannot open file")
        out.use { o -> source.inputStream().use { it.copyTo(o) } }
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
