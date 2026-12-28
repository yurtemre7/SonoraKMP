package de.yurtemre.sonora.devicesync

import android.content.ContentResolver
import android.net.Uri
import de.yurtemre.sonora.shared.devicesync.AudioMeta
import de.yurtemre.sonora.shared.devicesync.DeviceSyncServer
import de.yurtemre.sonora.shared.devicesync.FileKind
import de.yurtemre.sonora.shared.devicesync.Manifest
import de.yurtemre.sonora.shared.devicesync.ManifestFile
import de.yurtemre.sonora.shared.devicesync.MixtapeSleeve
import de.yurtemre.sonora.shared.devicesync.MixtapeSong
import de.yurtemre.sonora.shared.devicesync.MixtapeWire
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.devicesync.SyncPaths
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.DeviceSyncDataRepository
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.scan.TreeWalker
import de.yurtemre.sonora.shared.settings.SettingsRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A file found on disk during the walk: absolute [path] plus its size and modification time. */
data class WalkedFile(val path: String, val size: Long, val modifiedMs: Long)

/** Pure result of [SenderManifestBuilder.plan]: the manifest files and the absolute path behind each id. */
data class SenderPlan(val files: List<ManifestFile>, val absPathById: Map<Int, String>)

/** What a library sync offers; [unsentSongs] of the library are not in it. */
data class SenderOffer(val manifest: Manifest, val source: AndroidSyncFileSource, val unsentSongs: Int)

/**
 * Builds the sender manifest (DSYNC-03) and the matching [AndroidSyncFileSource]. Music root: the scan folder in
 * folder mode, otherwise the common parent directory of all library songs (a song set spanning storage volumes
 * yields a shallow root such as "/", which is fine).
 */
class SenderManifestBuilder(
    private val resolver: ContentResolver,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
    private val repo: DeviceSyncDataRepository,
    private val playlists: PlaylistRepository? = null,
) {
    /**
     * D-102: the offer for one playlist: only its songs' files (no lyrics, covers, bundle or stats), in playlist order.
     * Null when the playlist is missing or has nothing sendable.
     */
    suspend fun buildMixtape(
        deviceName: String,
        playlistId: String,
        sleeve: MixtapeSleeve,
    ): Pair<Manifest, AndroidSyncFileSource>? = withContext(Dispatchers.IO) {
        val playlist = playlists?.playlist(playlistId)?.first() ?: return@withContext null
        val byId = library.allSongs.first().associateBy { it.id }
        val songs = playlist.songIds.mapNotNull { byId[it] }
        val sources = songs.map { MixtapeSong(it.filePath, it.fileSize ?: File(it.filePath).length(), it.title, it.artist, it.durationMs) }
        val root = commonRoot(sources.map { it.path })
        val offer = MixtapeWire.build(
            DeviceSyncServer.PROTOCOL_VERSION, playlist.name, sleeve, sources, repo.deviceId(), deviceName, root,
        ) ?: return@withContext null
        val entries = offer.manifest.files.associate { f ->
            f.id to AndroidSyncFileSource.Entry(f.relPath, offer.absPathById.getValue(f.id), null, root.orEmpty())
        }
        offer.manifest to AndroidSyncFileSource(resolver, entries)
    }

    suspend fun build(deviceName: String): SenderOffer = withContext(Dispatchers.IO) {
        val fileSongs = library.fileSongs()
        val songs = fileSongs.map { it.song }
        val s = settings.settings.first()
        val folderPath = s.scanFolderPath?.takeIf { it.isNotBlank() }
        val treeUri = if (folderPath != null) s.scanFolderUri?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() } else null
        val root = folderPath?.let { it.trimEnd('/').ifEmpty { "/" } } ?: commonRoot(songs.map { it.filePath })
        val walked = ArrayList<WalkedFile>()
        val uris = HashMap<String, Uri>()
        if (root != null) {
            if (treeUri != null) {
                TreeWalker.walk(resolver, treeUri) { f ->
                    // Keep the first entry per path so size, mtime and Uri always come from the same document.
                    val uri = f.uri
                    if (uri != null && uris.putIfAbsent(f.path, uri) == null) walked += WalkedFile(f.path, f.size, f.lastModifiedMs)
                }
            } else {
                // Only the song directories, non-recursively: lyrics and covers matter only next to audio, and the
                // root of a MediaStore library can be as shallow as "/".
                val prefix = if (root.endsWith("/")) root else "$root/"
                val dirs = songs.map { it.filePath }.filter { it.startsWith(prefix) }
                    .mapTo(LinkedHashSet()) { it.substringBeforeLast('/') }
                for (dir in dirs) {
                    ensureActive()
                    val dirCanon = try { File(dir).canonicalPath } catch (_: Exception) { continue }
                    val kids = try { File(dir).listFiles() } catch (_: Exception) { null } ?: continue
                    for (k in kids) {
                        try {
                            // A symlinked entry canonicalises to somewhere other than <dir>/<name> (API 24-safe, no java.nio).
                            if (k.canonicalPath != File(dirCanon, k.name).path || !k.isFile) continue
                            walked += WalkedFile(k.path, k.length(), k.lastModified())
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
        val plan = if (root == null) SenderPlan(emptyList(), emptyMap()) else plan(root, songs, walked)
        val entries = plan.files.associate { f ->
            val path = plan.absPathById.getValue(f.id)
            f.id to AndroidSyncFileSource.Entry(f.relPath, path, uris[path], root.orEmpty())
        }
        val manifest = Manifest(
            protocol = DeviceSyncServer.PROTOCOL_VERSION,
            deviceId = repo.deviceId(),
            deviceName = deviceName,
            bundle = repo.exportBundle(),
            files = plan.files,
            alsoHas = alsoHas(plan, fileSongs, settings.hiddenSongPaths.first().mapNotNull { library.getSongByPath(it) }),
        )
        SenderOffer(manifest, AndroidSyncFileSource(resolver, entries), unsentSongs(plan, songs))
    }

    /** [manifest] for the phone that paired: it does not get its own plays back (DSYNC-18). Mixtapes carry none. */
    suspend fun forReceiver(manifest: Manifest, receiverDeviceId: String): Manifest =
        manifest.copy(bundle = repo.bundleFor(manifest.bundle, receiverDeviceId))

    companion object {
        private const val MAX_NAME_ATTEMPTS = 99

        /** [Manifest.alsoHas]: what is in the library but not in [plan], so the receiver does not take it for missing. */
        fun alsoHas(plan: SenderPlan, songs: List<FileSong>, hidden: List<Song>): List<AudioMeta> {
            val offered = plan.absPathById.values.toSet()
            return (songs.map { it.song }.filter { it.filePath !in offered } + songs.flatMap { it.cueTracks } + hidden)
                .map { it.audioMeta() }.distinct()
        }

        /** How many of the library's [songs] are not in [plan]. */
        fun unsentSongs(plan: SenderPlan, songs: List<Song>): Int {
            val offered = plan.absPathById.values.toSet()
            return songs.count { it.filePath !in offered }
        }

        /** Longest common parent directory of [paths] ("/" when they share nothing); null for an empty list. */
        fun commonRoot(paths: List<String>): String? {
            if (paths.isEmpty()) return null
            val dirs = paths.map { p -> p.trimEnd('/').split('/').dropLast(1).filter { it.isNotEmpty() } }
            var common = dirs.first()
            for (d in dirs.drop(1)) {
                var n = 0
                while (n < common.size && n < d.size && common[n] == d[n]) n++
                common = common.take(n)
            }
            return if (common.isEmpty()) "/" else "/" + common.joinToString("/")
        }

        /**
         * Pure inclusion logic. Audio: library songs under [root] (meta from the song; size/mtime from the walk, else
         * from the song, else skipped). Lyrics: `.lrc`/`.txt` walked files next to an included audio file with the
         * same base name. Covers: walked images with a cover file name in a directory that holds an included audio file. A path that other phones may refuse is offered under
         * its [SyncPaths.sendable] name, a song's lyrics under the name of that song; [SenderPlan.absPathById] keeps the
         * real path. Ids are indexes in the relPath-sorted list.
         */
        fun plan(root: String, songs: List<Song>, walked: List<WalkedFile>): SenderPlan {
            val prefix = if (root.endsWith("/")) root else "$root/"
            fun rel(path: String): String? = if (path.startsWith(prefix)) path.substring(prefix.length) else null
            fun folderAndStem(path: String) = path.substring(0, path.length - SyncPaths.baseName(path).length) +
                SyncPaths.baseName(path).substringBeforeLast('.')
            val walkedByPath = LinkedHashMap<String, WalkedFile>()
            walked.forEach { walkedByPath.putIfAbsent(it.path, it) }

            class Item(val abs: String, val rel: String, val size: Long, val mod: Long, val kind: FileKind, val audio: AudioMeta?)
            val items = LinkedHashMap<String, Item>()
            val taken = HashSet<String>() // lowercase names in the manifest
            val stemOwner = HashMap<String, String>() // lowercase folder and stem in the manifest -> the real ones
            val sentStem = HashMap<String, String>() // real folder and stem of included audio -> those in the manifest
            fun add(song: Song, real: String, name: String) {
                if (SyncPaths.kindOf(name) != FileKind.Audio) return
                val w = walkedByPath[song.filePath]
                val size = w?.size?.takeIf { it > 0 } ?: song.fileSize?.takeIf { it > 0 } ?: return
                val mod = w?.modifiedMs ?: song.lastModifiedMs ?: 0L
                items[song.filePath] = Item(song.filePath, name, size, mod, FileKind.Audio, song.audioMeta())
                taken += name.lowercase()
                stemOwner.putIfAbsent(folderAndStem(name).lowercase(), folderAndStem(real))
                sentStem.putIfAbsent(folderAndStem(real), folderAndStem(name))
            }
            val (safe, others) = songs.mapNotNull { s -> rel(s.filePath)?.let { s to it } }
                .partition { (_, real) -> SyncPaths.sendable(real) == real }
            for ((song, real) in safe) add(song, real, real)
            // After all names that can stay: a changed one gets " (2)" instead of the name (or the lyrics) of another song.
            for ((song, real) in others.sortedBy { it.second }) {
                val wanted = SyncPaths.sendable(real) ?: continue
                val name = (1..MAX_NAME_ATTEMPTS).firstNotNullOfOrNull { n ->
                    SyncNames.candidate(wanted, n)?.takeIf {
                        it.lowercase() !in taken && (stemOwner[folderAndStem(it).lowercase()] ?: folderAndStem(real)) == folderAndStem(real)
                    }
                } ?: continue
                add(song, real, name)
            }
            val audioDirs = items.keys.mapTo(HashSet()) { it.substringBeforeLast('/') }
            for (w in walkedByPath.values) {
                if (w.path in items || w.size <= 0) continue
                val real = rel(w.path) ?: continue
                val kind = SyncPaths.kindOf(real) ?: continue
                val name = when (kind) {
                    FileKind.Audio -> null
                    FileKind.Lyrics -> sentStem[folderAndStem(real)]?.let { it + "." + real.substringAfterLast('.') }
                    FileKind.Cover -> SyncPaths.sendable(real).takeIf { w.path.substringBeforeLast('/') in audioDirs }
                }
                if (name == null || SyncPaths.sendable(name) != name) continue
                // Only a renamed folder can meet another one's files; those keep their own.
                if (!taken.add(name.lowercase()) && name != real) continue
                items[w.path] = Item(w.path, name, w.size, w.modifiedMs, kind, null)
            }
            val sorted = items.values.sortedBy { it.rel }
            val files = sorted.mapIndexed { i, it -> ManifestFile(i, it.rel, it.size, it.mod, it.kind, it.audio) }
            return SenderPlan(files, sorted.mapIndexed { i, it -> i to it.abs }.toMap())
        }
    }
}
