package de.yurtemre.sonora.shared.repo.impl

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import de.yurtemre.sonora.shared.db.PlaylistEntity
import de.yurtemre.sonora.shared.db.PlaylistEntryEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.db.buildPlaylists
import de.yurtemre.sonora.shared.db.toEntity
import de.yurtemre.sonora.shared.db.toEntryEntities
import de.yurtemre.sonora.shared.db.toModel
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.playlist.M3uCodec
import de.yurtemre.sonora.shared.playlist.PlaylistCopy
import de.yurtemre.sonora.shared.playlist.PlaylistEdits
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.FileStore
import de.yurtemre.sonora.shared.repo.api.M3uImport
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.RemovedPlaylistEntry
import de.yurtemre.sonora.shared.text.decodeText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** LIB-16..19 over Room; covers and M3U files via [FileStore]. */
class PlaylistRepositoryImpl(
    private val db: SonoraDatabase,
    private val files: FileStore,
    private val clock: Clock,
) : PlaylistRepository {
    private val dao = db.playlistDao()
    private val songs = db.songDao()

    override val playlists: Flow<List<Playlist>> =
        combine(dao.observePlaylists(), dao.observeEntries()) { p, e -> buildPlaylists(p, e) }.distinctUntilChanged()

    override fun playlist(id: String): Flow<Playlist?> = playlists.map { l -> l.firstOrNull { it.id == id } }.distinctUntilChanged()

    private suspend inline fun <T> tx(crossinline block: suspend () -> T): T =
        db.useWriterConnection { c -> c.immediateTransaction { block() } }

    private suspend fun pathsOf(ids: Collection<Long>): Map<Long, String> {
        if (ids.isEmpty()) return emptyMap()
        return buildMap {
            ids.distinct().chunked(DB_CHUNK).forEach { chunk ->
                songs.getByIds(chunk).forEach { put(it.id, it.filePath) }
            }
        }
    }

    /**
     * Replaces the entries of [id] with [entries] in list order. Paths are refreshed from the library; a song that is away
     * (e.g. on an unmounted card) keeps its stored path, which is what links it again when it returns (D-49).
     */
    private suspend fun writeEntries(id: String, entries: List<PlaylistEntryEntity>) {
        val paths = pathsOf(entries.map { it.songId })
        dao.setEntries(id, entries.map { it.copy(filePath = paths[it.songId] ?: it.filePath) })
    }

    private fun newEntry(id: String, songId: Long) = PlaylistEntryEntity(id, 0, songId)

    override suspend fun create(name: String, songIds: List<Long>, description: String?): Playlist =
        insertNew(name, songIds.distinct(), description)

    override suspend fun createFromQueue(name: String, songIds: List<Long>): Playlist = insertNew(name, songIds, null)

    private suspend fun insertNew(name: String, songIds: List<Long>, description: String?): Playlist = tx {
        val now = clock.nowMs()
        var id = now
        while (dao.getPlaylist(id.toString()) != null) id++ // D-24
        val p = Playlist(id.toString(), name, songIds, null, description)
        dao.insertPlaylist(p.toEntity(now, dao.maxPosition() + 1))
        writeEntries(p.id, songIds.map { newEntry(p.id, it) })
        p
    }

    override suspend fun delete(id: String) {
        val cover = dao.getPlaylist(id)?.coverPath
        tx { dao.deleteEntries(id); dao.deletePlaylist(id) }
        cover?.let { files.delete(it) }
    }

    override suspend fun rename(id: String, name: String) = dao.rename(id, name)
    override suspend fun setDescription(id: String, description: String?) = dao.updateDescription(id, description)

    override suspend fun setCover(id: String, jpegBytes: ByteArray?) {
        val playlist = dao.getPlaylist(id) ?: return
        // New name per write so image caches keyed by path invalidate (LIB-17). The old cover goes last: saving can fail.
        val path = jpegBytes?.let { files.filesPath("playlist_covers/${id}_${clock.nowMs()}.jpg").also { p -> files.writeBytes(p, it) } }
        dao.updateCover(id, path)
        playlist.coverPath?.takeIf { it != path }?.let { files.delete(it) }
    }

    override suspend fun addSongs(id: String, songIds: List<Long>) = tx {
        val current = dao.getEntries(id)
        val seen = current.mapTo(HashSet()) { it.songId }
        val added = songIds.filter { seen.add(it) }
        if (added.isNotEmpty()) writeEntries(id, current + added.map { newEntry(id, it) })
    }

    override suspend fun removeSongs(id: String, songIds: List<Long>) = tx {
        val drop = songIds.toSet()
        writeEntries(id, dao.getEntries(id).filterNot { it.songId in drop })
    }

    override suspend fun removeEntries(id: String, copies: Collection<PlaylistCopy>): List<RemovedPlaylistEntry> = tx {
        val (kept, removed) = PlaylistEdits.remove(dao.getEntries(id), copies) { it.songId }
        if (removed.isNotEmpty()) writeEntries(id, kept)
        removed.map { (at, e) -> RemovedPlaylistEntry(at, e.songId, e.filePath) }
    }

    override suspend fun restoreEntries(id: String, removed: List<RemovedPlaylistEntry>) = tx {
        if (removed.isNotEmpty() && dao.getPlaylist(id) != null) {
            val back = removed.map { it.position to PlaylistEntryEntity(id, it.position, it.songId, it.filePath) }
            writeEntries(id, PlaylistEdits.restore(dao.getEntries(id), back))
        }
    }

    override suspend fun reorder(id: String, songIds: List<Long>) = tx {
        writeEntries(id, PlaylistEdits.reorder(dao.getEntries(id), songIds) { it.songId })
    }

    override suspend fun exportM3u(id: String, relativeTo: String?): String {
        val p = dao.getPlaylist(id) ?: error("No playlist $id")
        val entries = dao.getEntries(id)
        val byId = buildMap {
            entries.map { it.songId }.distinct().chunked(DB_CHUNK).forEach { chunk ->
                songs.getByIds(chunk).forEach { put(it.id, it.toModel()) }
            }
        }
        val list = entries.mapNotNull { byId[it.songId] }
        val path = files.cachePath("share/" + M3uCodec.exportFileName(p.name))
        files.writeText(path, M3uCodec.encode(list, m3uDir = relativeTo, musicRoot = relativeTo))
        return path
    }

    override suspend fun importM3u(uri: String, fileName: String, description: String): M3uImport? {
        if (!M3uCodec.isM3uFile(fileName)) return null
        val text = decodeText(files.readUriBytes(uri))
        val paths = M3uCodec.decodePaths(text)
        val matched = M3uCodec.match(paths, songs.getAll().map { it.toModel() })
        val playlist = if (matched.isEmpty()) null
        else insertNew(M3uCodec.playlistNameFromFile(fileName), matched.map { it.id }, description)
        return M3uImport(playlist, matched.size, paths.size)
    }

    override suspend fun relinkSongIds(idRemap: Map<Long, Long>) {
        if (idRemap.isEmpty()) return
        tx {
            for (p in dao.getPlaylists()) {
                val entries = dao.getEntries(p.id)
                if (entries.any { it.songId in idRemap }) {
                    writeEntries(p.id, entries.map { it.copy(songId = idRemap[it.songId] ?: it.songId) })
                }
            }
        }
    }

    override suspend fun upsertAll(playlists: List<Playlist>) = tx {
        val paths = dao.storedPaths().associate { it.id to it.filePath } + pathsOf(playlists.flatMap { it.songIds })
        var pos = dao.maxPosition()
        for (p in playlists) {
            val existing: PlaylistEntity? = dao.getPlaylist(p.id)
            val entity = p.toEntity(existing?.createdAtMs ?: (p.id.toLongOrNull() ?: clock.nowMs()), existing?.position ?: ++pos)
            dao.upsertWithEntries(entity, p.toEntryEntities { paths[it] })
        }
    }

    override suspend fun clearAll() {
        val covers = dao.getPlaylists().mapNotNull { it.coverPath }
        dao.clearAll()
        covers.forEach { files.delete(it) }
    }

    private companion object {
        const val DB_CHUNK = 500
    }
}
