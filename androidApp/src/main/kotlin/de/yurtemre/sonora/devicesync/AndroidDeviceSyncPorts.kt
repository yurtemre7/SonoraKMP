package de.yurtemre.sonora.devicesync

import android.content.ContentResolver
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import coil3.SingletonImageLoader
import de.yurtemre.sonora.permissions.StorageAccess
import de.yurtemre.sonora.shared.fileops.TrashEntry
import de.yurtemre.sonora.shared.fileops.TrashStore
import de.yurtemre.sonora.shared.devicesync.DeviceSyncClient
import de.yurtemre.sonora.shared.devicesync.DeviceSyncServer
import de.yurtemre.sonora.shared.devicesync.FetchResult
import de.yurtemre.sonora.shared.devicesync.Hello
import de.yurtemre.sonora.shared.devicesync.Manifest
import de.yurtemre.sonora.shared.devicesync.ServerState
import de.yurtemre.sonora.shared.devicesync.SyncFileSink
import de.yurtemre.sonora.shared.devicesync.SyncFileSource
import de.yurtemre.sonora.shared.devicesync.MixtapeSleeve
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.devicesync.TransferProgress
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.settings.SettingsRepository
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Sender: manifest + [DeviceSyncServer] + NSD advertisement (DSYNC-01..04). */
class AndroidSenderSessionFactory(
    private val builder: SenderManifestBuilder,
    private val discovery: DeviceSyncDiscovery,
    private val clock: Clock,
    private val remembered: RememberedPeers? = null,
) : SenderSessionFactory {
    override suspend fun start(deviceName: String): SenderSession {
        val (manifest, source, unsent) = builder.build(deviceName)
        return startWith(manifest, source, deviceName, unsent) { hello -> builder.forReceiver(manifest, hello.deviceId) }
    }

    /**
     * Starts the server for an already built [manifest] (a library sync or a mixtape offer) and advertises it.
     * [forReceiver] adapts the manifest to the phone that paired.
     */
    suspend fun startWith(
        manifest: Manifest,
        source: SyncFileSource,
        deviceName: String,
        unsent: Int = 0,
        forReceiver: suspend (Hello) -> Manifest = { manifest },
    ): SenderSession {
        val server = DeviceSyncServer(forReceiver, source, clock::nowMs)
        var advertisement: AutoCloseable? = null
        val stopAll = {
            runCatching { advertisement?.close() }
            server.stop() // also fine before or during start()
        }
        // Once start() binds, the server listens with a live code: any failure or cancellation must stop it,
        // including a cancellation that surfaces when withContext returns.
        return stopOnFailure(stopAll) {
            val port = withContext(Dispatchers.IO) { server.start(remembered?.listenPort() ?: 0) }
            remembered?.rememberListenPort(port)
            advertisement = try {
                discovery.advertise(port, manifest.deviceId, deviceName)
            } catch (e: Exception) {
                null // best effort: without mDNS the receiver can still enter IP:port by hand
            }
            val ip = withContext(Dispatchers.IO) { discovery.localIpv4() }
            object : SenderSession {
                override val code: StateFlow<String> = server.code
                override val codeExpiresAtMs: StateFlow<Long> = server.codeExpiresAtMs
                override val state: StateFlow<ServerState> = server.state
                override val address: String? = ip?.let { "$it:$port" }
                override val unsentSongs: Int = unsent
                override fun stop() = stopAll()
            }
        }
    }
}

/**
 * Runs a sender start whose server may already be listening; if it throws or is cancelled, [stop] runs
 * (server and advertisement) before the failure propagates, so nothing keeps listening unseen.
 */
suspend fun <T> stopOnFailure(stop: () -> Unit, block: suspend () -> T): T = try {
    block()
} catch (t: Throwable) {
    stop()
    throw t
}

/** [SyncClient] over a fresh [DeviceSyncClient]. */
class DeviceSyncClientAdapter(private val client: DeviceSyncClient) : SyncClient {
    override suspend fun connect(host: String, port: Int, code: String, hello: Hello): Manifest =
        client.connect(host, port, code, hello)

    override suspend fun fingerprints(ids: List<Int>): Map<Int, String> = client.fingerprints(ids)

    override suspend fun fetch(ids: List<Int>, sink: SyncFileSink, onProgress: (TransferProgress) -> Unit): FetchResult =
        client.fetch(ids, sink, onProgress)

    override suspend fun close() = client.close()

    override suspend fun abort() = client.abort()
}

class AndroidSenderDiscovery(
    private val discovery: DeviceSyncDiscovery,
    private val remembered: RememberedPeers? = null,
) : SenderDiscoverySource {
    override fun discover(): Flow<List<DiscoveredSender>> {
        val found = discovery.discover()
        val peers = remembered ?: return found
        return found.mergeRemembered(
            peers = peers::peers,
            probe = { tcpProbe(it) },
            toItem = { DiscoveredSender("remembered:${it.host}:${it.port}", it.name, it.host, it.port) },
            endpoint = { it.host to it.port },
            onLan = LanSockets::isOnLan,
        )
    }
}

/** DSYNC-08..11 on SAF: destination from the scan folder, index, fingerprints, free space, sink. */
class AndroidReceiverStorage(
    private val context: Context,
    private val settings: SettingsRepository,
    private val folder: DestinationFolder,
    private val indexBuilder: ReceiverIndexBuilder,
    private val cache: FingerprintCache,
    private val trash: TrashStore,
) : ReceiverStorage {
    private suspend fun scanFolderUri() = settings.settings.first().scanFolderUri

    override suspend fun defaultDestination(): Uri? {
        val scan = scanFolderUri()
        return withContext(Dispatchers.IO) { folder.defaultDestination(scan) }
    }

    override suspend fun pickerInitialUri(): Uri = folder.initialUri(scanFolderUri())

    override fun rootPath(destination: Uri): String? = TreeUriPaths.treeUriToPath(destination)

    override suspend fun isInLibrary(destination: Uri): Boolean {
        val library = settings.settings.first().scanFolderPath?.takeIf { it.isNotBlank() } ?: return true // the whole phone
        val path = rootPath(destination)?.trimEnd('/') ?: return true // the result screen explains that case
        return "$path/".startsWith("${library.trimEnd('/')}/", ignoreCase = true)
    }

    override suspend fun scan(destination: Uri): ReceiverScan = indexBuilder.build(destination)

    override suspend fun fingerprints(scan: ReceiverScan, relPaths: List<String>): Map<String, String> {
        val wanted = relPaths.toHashSet()
        return receiverFingerprints(context.contentResolver, cache, scan.files.filterKeys { it in wanted })
    }

    override suspend fun freeBytes(destination: Uri): Long? = withContext(Dispatchers.IO) { folder.freeBytes(destination) }

    override fun openSink(destination: Uri, replacing: Set<Int>): CommittingSyncFileSink =
        SafSyncFileSink(context, destination, replacing, trash)
}

/** Library access after a transfer: media index, rescan, ids by path. */
class AndroidReceiverLibrary(
    private val context: Context,
    private val library: LibraryRepository,
) : ReceiverLibrary {
    override suspend fun indexNewFiles(paths: List<String>) = scanMediaFiles(context, paths)

    override suspend fun coversChanged(paths: List<String>) {
        if (paths.isEmpty()) return
        val changed = paths.mapTo(HashSet()) { it.lowercase() }
        // The path stays the same, so neither the scan nor the image loader notices: the next scan finds the new colour.
        library.allSongs.first().filter { it.artworkPath?.lowercase() in changed }.forEach { library.updateSeedColor(it.id, null) }
        SingletonImageLoader.get(context).memoryCache?.clear()
    }

    override suspend fun sync(): SyncOutcome = library.sync()

    override suspend fun songIdByPath(path: String): Long? = library.getSongByPath(path)?.id

    override suspend fun song(songId: Long): LibrarySongInfo? =
        library.getSong(songId)?.let { LibrarySongInfo(it.filePath, it.title, it.artist, it.album) }
}

/**
 * DSYNC-12 deletion of replaced files. Folder mode: `DocumentsContract.deleteDocument` through the destination or
 * scan tree that contains the file (files outside both are kept). MediaStore mode: one batched
 * `MediaStore.createDeleteRequest` on API 30+, else `File.delete` when the file is writable. Only [delete]'s
 * paths are ever touched. Every deleted file goes to Recently deleted (D-132): moved there with file access, copied first
 * otherwise.
 */
class AndroidReplacedFileDeleter(
    private val context: Context,
    private val settings: SettingsRepository,
    private val trash: TrashStore,
    /** Tells MediaStore about files that are gone, before the library rescans. */
    private val forget: suspend (List<String>) -> Unit = { scanMediaFiles(context, it) },
) : ReplacedFileDeleter {
    private val resolver: ContentResolver get() = context.contentResolver

    override suspend fun delete(
        paths: List<String>,
        destination: Uri,
        confirm: suspend (IntentSender) -> Boolean,
    ): Set<String> {
        if (paths.isEmpty()) return emptySet()
        val moved = withContext(Dispatchers.IO) {
            trash.purgeExpired()
            if (StorageAccess.hasAccess(context)) paths.filterTo(HashSet()) { trash.trash(listOf(it)) != null } else HashSet()
        }
        forget(moved.toList())
        // The other routes can only delete, so a copy goes to the trash first. No copy (storage full): the file stays.
        val copies = LinkedHashMap<String, TrashEntry>()
        try {
            withContext(Dispatchers.IO) {
                for (p in paths) if (p !in moved) {
                    currentCoroutineContext().ensureActive()
                    trash.copyIn(p)?.let { copies[p] = it }
                }
            }
            return moved + deleteForGood(copies.keys.toList(), destination, confirm)
        } finally {
            // Declined, refused or cancelled: the file is still in its place and needs no copy.
            withContext(NonCancellable + Dispatchers.IO) { copies.forEach { (p, e) -> if (File(p).exists()) trash.delete(e.id) } }
        }
    }

    private suspend fun deleteForGood(paths: List<String>, destination: Uri, confirm: suspend (IntentSender) -> Boolean): Set<String> {
        if (paths.isEmpty()) return emptySet()
        val s = settings.settings.first()
        val deleted = if (!s.scanFolderPath.isNullOrBlank()) {
            val scanTree = s.scanFolderUri?.takeIf { it.isNotBlank() }?.let { runCatching { it.toUri() }.getOrNull() }
            withContext(Dispatchers.IO) { deleteViaSaf(paths, listOfNotNull(destination, scanTree).distinct()) }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return deleteViaMediaStore(paths, confirm) // MediaStore removes its own rows
        } else {
            withContext(Dispatchers.IO) { paths.filterTo(HashSet()) { p -> File(p).let { it.canWrite() && it.delete() } } }
        }
        forget(deleted.toList())
        return deleted
    }

    private fun deleteViaSaf(paths: List<String>, trees: List<Uri>): Set<String> {
        val out = HashSet<String>()
        for (path in paths) {
            for (tree in trees) {
                val root = TreeUriPaths.treeUriToPath(tree) ?: continue
                if (ReceiverIndexBuilder.relativeTo(root, path) == null) continue
                val docId = TreeUriPaths.pathToDocId(path) ?: continue
                val ok = try {
                    DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, docId))
                } catch (_: Exception) {
                    false // no write grant on this tree, or already gone: keep both
                }
                if (ok) {
                    out += path
                    break
                }
            }
        }
        return out
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun deleteViaMediaStore(paths: List<String>, confirm: suspend (IntentSender) -> Boolean): Set<String> {
        val uris = withContext(Dispatchers.IO) { paths.mapNotNull { p -> mediaStoreUri(p)?.let { p to it } } }
        if (uris.isEmpty()) return emptySet()
        val request = MediaStore.createDeleteRequest(resolver, uris.map { it.second }).intentSender
        if (!confirm(request)) return emptySet()
        // Deleted = the row is verifiably gone; a failed query proves nothing, so that file counts as kept.
        return withContext(Dispatchers.IO) {
            uris.filter { (p, _) -> runCatching { queryMediaStoreUri(p) }.getOrDefault(Uri.EMPTY) == null }
                .mapTo(HashSet()) { it.first }
        }
    }

    private fun mediaStoreUri(path: String): Uri? = try {
        queryMediaStoreUri(path)
    } catch (_: Exception) {
        null
    }

    /** The MediaStore Uri of [path], null when there is no row; throws when the query fails. */
    private fun queryMediaStoreUri(path: String): Uri? {
        val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val cursor = resolver.query(base, arrayOf(MediaStore.Audio.Media._ID), "${MediaStore.Audio.Media.DATA} = ?", arrayOf(path), null)
            ?: throw IllegalStateException("MediaStore query failed")
        return cursor.use { c -> if (c.moveToFirst()) Uri.withAppendedPath(base, c.getLong(0).toString()) else null }
    }
}

/** `Settings.Global.DEVICE_NAME` (API 25+), else the model name. */
class AndroidDeviceName(private val context: Context) : DeviceNameSource {
    override fun deviceName(): String {
        val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
        } else {
            null
        }
        return name?.takeIf { it.isNotBlank() } ?: Build.MODEL
    }
}

/**
 * Asks MediaStore to (re)index [paths] and waits for it (at most [MEDIA_SCAN_TIMEOUT_MS] plus
 * [MEDIA_SCAN_PER_FILE_MS] per file, so large batches are not cut off).
 */
suspend fun scanMediaFiles(context: Context, paths: List<String>) {
    if (paths.isEmpty()) return
    withTimeoutOrNull(MEDIA_SCAN_TIMEOUT_MS + MEDIA_SCAN_PER_FILE_MS * paths.size) {
        suspendCancellableCoroutine { cont ->
            val left = AtomicInteger(paths.size)
            MediaScannerConnection.scanFile(context.applicationContext, paths.toTypedArray(), null) { _, _ ->
                if (left.decrementAndGet() == 0 && cont.isActive) cont.resume(Unit)
            }
        }
    }
}

private const val MEDIA_SCAN_TIMEOUT_MS = 60_000L
private const val MEDIA_SCAN_PER_FILE_MS = 50L

/** D-102 sender: the scoped offer for one playlist, served by the same server, pairing and encryption as a library sync. */
class AndroidMixtapeSenderFactory(
    private val builder: SenderManifestBuilder,
    private val sessions: AndroidSenderSessionFactory,
) : MixtapeSenderFactory {
    override suspend fun start(deviceName: String, playlistId: String, sleeve: MixtapeSleeve): SenderSession {
        val (manifest, source) = builder.buildMixtape(deviceName, playlistId, sleeve)
            ?: throw IllegalStateException("Nothing to send in this playlist")
        return sessions.startWith(manifest, source, deviceName)
    }
}

/** D-102 receiver: adds the mixtape as a new playlist; existing playlists are only read (names). */
class AndroidMixtapePlaylists(private val playlists: PlaylistRepository) : MixtapePlaylists {
    override suspend fun existingNames(): Set<String> = playlists.playlists.first().mapTo(HashSet()) { it.name }

    override suspend fun create(name: String, songIds: List<Long>, description: String?): String =
        playlists.create(name, songIds, description).name
}
