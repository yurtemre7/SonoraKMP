package de.yurtemre.sonora.shared.repo.impl

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import de.yurtemre.sonora.shared.backup.BackupCodec
import de.yurtemre.sonora.shared.backup.BackupDocument
import de.yurtemre.sonora.shared.backup.BackupError
import de.yurtemre.sonora.shared.backup.BackupPlay
import de.yurtemre.sonora.shared.backup.BackupUserData
import de.yurtemre.sonora.shared.backup.PlayKey
import de.yurtemre.sonora.shared.backup.RestorePlanner
import de.yurtemre.sonora.shared.backup.SettingsWhitelist
import de.yurtemre.sonora.shared.backup.SongMatcher
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.devicesync.DeviceSyncSettings
import de.yurtemre.sonora.shared.devicesync.PlayLedger
import de.yurtemre.sonora.shared.devicesync.StatsDelta
import de.yurtemre.sonora.shared.devicesync.SyncBundle
import de.yurtemre.sonora.shared.devicesync.SyncStats
import de.yurtemre.sonora.shared.devicesync.fromSnapshot
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.DeviceSyncApplyResult
import de.yurtemre.sonora.shared.repo.api.DeviceSyncDataException
import de.yurtemre.sonora.shared.repo.api.DeviceSyncDataRepository
import de.yurtemre.sonora.shared.repo.api.FileStore
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlin.uuid.Uuid

/**
 * DSYNC-05/06/12 over Room + DataStore, reusing the backup v1 pipeline ([BackupCodec], [RestorePlanner],
 * [BackupDataAccess]).
 *
 * The bundle's backup JSON carries an empty `stats` section; the planner's stats replacement is always dropped
 * on apply, stats travel only as [SyncBundle.stats] with [SyncBundle.origins] and are added as a difference against the
 * [PlayLedger] (DSYNC-18), written after a successful apply. It advances only for songs that matched here, so a song that
 * arrives later still gets its plays. `files/device_sync/peers/<senderDeviceId>.json` is the baseline of versions before
 * the ledger: still read, never written.
 */
class DeviceSyncDataRepositoryImpl(
    private val db: SonoraDatabase,
    settings: SettingsRepository,
    private val stats: StatsRepository,
    private val files: FileStore,
    private val ledger: PlayLedgerStore,
    private val clock: Clock,
    /** `<VERSION_NAME>+<VERSION_CODE>`. */
    private val appVersion: String,
) : DeviceSyncDataRepository {
    private val data = BackupDataAccess(db, settings, clock)
    private val idLock = Mutex()
    private val applyLock = Mutex()

    override suspend fun deviceId(): String = idLock.withLock {
        val path = files.filesPath(DEVICE_ID_FILE)
        if (files.exists(path)) {
            files.readText(path).trim().takeIf(::isValidId)?.let { return@withLock it }
        }
        Uuid.random().toString().also { files.writeText(path, it) }
    }

    override suspend fun exportBundle(): SyncBundle {
        val library = data.library()
        val prefs = data.readPrefs()
        val stored = data.storedSettings(prefs).filterKeys { !DeviceSyncSettings.isExcluded(it) }
        val snapshot = stats.currentSnapshot()
        val doc = if (library.isEmpty()) {
            BackupDocument(createdAtMs = clock.nowMs(), appVersion = appVersion, songs = emptyMap(),
                settings = SettingsWhitelist.toBackup(stored))
        } else {
            // Built with the real stats so every stats song gets a song ref, then the stats section is emptied.
            BackupCodec.buildExport(
                library = library, playlists = data.playlists(),
                favoriteAlbums = data.favoriteAlbums(), favoriteArtists = data.favoriteArtists(),
                stats = snapshot, storedSettings = stored, appVersion = appVersion, nowMs = clock.nowMs(),
                userData = data.userData(prefs).let { it.copy(plays = it.plays.newest(MAX_PLAYS)) },
            ).copy(stats = null)
        }
        val pathById = library.associate { it.id to it.filePath }
        val origins = ledger.read().locatedIn(library).export(deviceId(), pathById.values.toSet())
        return SyncBundle(BackupCodec.encode(doc), SyncStats.fromSnapshot(snapshot, pathById::get), origins, songEffects = doc.userData.effects.size)
    }

    override suspend fun bundleFor(bundle: SyncBundle, receiverDeviceId: String): SyncBundle {
        if (!isValidId(receiverDeviceId)) return bundle
        val legacy = if (ledger.read().legacyDropped) null else readBaseline(receiverDeviceId)
        return PlayLedger.forReceiver(bundle, receiverDeviceId, legacy)
    }

    override suspend fun applyBundle(bundle: SyncBundle, senderDeviceId: String, songEffects: Boolean): DeviceSyncApplyResult {
        if (!isValidId(senderDeviceId)) throw DeviceSyncDataException.InvalidPeerId()
        val doc = try {
            // Left out as if never sent, so a later sync that wants them still gets them all.
            BackupCodec.parse(bundle.backupJson).let { if (songEffects) it else it.copy(userData = it.userData.copy(effects = emptyMap())) }
        } catch (e: BackupError) {
            throw DeviceSyncDataException.InvalidBundle(e)
        }
        return applyLock.withLock {
            stats.pauseRecording()
            try {
                apply(doc, bundle, senderDeviceId)
            } finally {
                stats.resumeRecording()
            }
        }
    }

    private suspend fun apply(doc: BackupDocument, bundle: SyncBundle, senderId: String): DeviceSyncApplyResult {
        val receivedPath = files.filesPath("$PEERS_DIR/$senderId.data.json")
        val prefsBefore = data.readPrefs()
        val state = data.restoreState(prefsBefore)
        val libraryEmpty = state.library.isEmpty()
        // Empty library: settings only; stats and the ledger wait for a sync that can map songs.
        val source = if (libraryEmpty) BackupDocument(doc.createdAtMs, doc.appVersion, emptyMap(), doc.settings, doc.hasSettings) else doc
        val idByPath = SongMatcher.match(source.songs.values, state.library, samePhone = false).entries
            .associate { (ref, id) -> source.songs.getValue(ref).path to id }
        val raw = RestorePlanner.plan(
            source, state, clock.nowMs(), requireMatches = false,
            lastReceived = readReceived(receivedPath, idByPath, state.library), samePhone = false,
        )
        val plan = raw.copy(
            settingWrites = raw.settingWrites.filterKeys { !DeviceSyncSettings.isExcluded(it) },
            settingRemovals = raw.settingRemovals.filterNot(DeviceSyncSettings::isExcluded).toSet(),
            stats = null,
        )
        try {
            data.applySettings(plan)
            data.applyDb(plan)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Room rolled its transaction back itself; restore DataStore from the snapshot.
            val rolledBack = runCatching { data.writePrefs(prefsBefore) }.isSuccess
            throw DeviceSyncDataException.WriteFailed(e, rolledBack)
        }

        var statsSongs = 0
        var listens = 0
        if (!libraryEmpty) {
            try {
                // An older sender has no such sections: what it sent before the downgrade stays remembered.
                if (!doc.userData.isEmpty) writeReceived(receivedPath, doc, plan.idMap.keys)
                val pathById = state.library.associate { it.id to it.filePath }
                val localPath = plan.idMap.mapNotNull { (ref, id) -> doc.songs[ref]?.let { it.path to pathById.getValue(id) } }.toMap()
                val origins = listOf(senderId) + bundle.origins?.relayed.orEmpty().keys
                val baselines = origins.filter(::isValidId).distinct().associateWith { readBaseline(it) }
                val own = deviceId()
                // Cut off between the two, the next sync would add the same plays again.
                withContext(NonCancellable) {
                    ledger.update { old ->
                        val received = old.locatedIn(state.library)
                            .receive(bundle, senderId, own, localPath, state.library, baselines::get)
                        val delta = StatsDelta.toSnapshotDelta(received.delta, state.library.associate { it.filePath to it.id })
                        stats.mergeDelta(delta)
                        statsSongs = delta.songs.values.count { it.plays > 0 || it.skips > 0 || it.restarts > 0 }
                        listens = delta.completeListens
                        received.ledger
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                throw DeviceSyncDataException.WriteFailed(e, rolledBack = false)
            }
        }
        val c = plan.counts
        return DeviceSyncApplyResult(
            playlists = c.playlistsRestored,
            favorites = c.favoriteSongsRestored + c.favoriteAlbumsAndArtistsRestored,
            settings = plan.settingWrites.size,
            statsSongsAdded = statsSongs,
            completeListensAdded = listens,
            localeChanged = c.localeChanged,
        )
    }

    /** What a version before the [PlayLedger] last imported from [deviceId] (a valid id); missing or unreadable = none. */
    private suspend fun readBaseline(deviceId: String): SyncStats? {
        val path = files.filesPath("$PEERS_DIR/$deviceId.json")
        return if (!files.exists(path)) null
        else runCatching { json.decodeFromString(SyncStats.serializer(), files.readText(path)) }.getOrNull()
    }

    /**
     * The user data this sender sent last time, for the songs that matched here, as a backup document without any other
     * section. Read back through the sender's song paths ([idByPath]: sender path → song here), and by tags for songs the
     * sender has moved since, so it survives a rescan on either phone. Missing or unreadable = none.
     */
    private suspend fun readReceived(path: String, idByPath: Map<String, Long>, library: List<Song>): BackupUserData {
        if (!files.exists(path)) return BackupUserData()
        val doc = runCatching { BackupCodec.parse(files.readText(path)) }.getOrNull() ?: return BackupUserData()
        val known = doc.songs.mapNotNull { (ref, song) -> idByPath[song.path]?.let { ref to it } }.toMap()
        val taken = known.values.toSet()
        val moved = SongMatcher.match(doc.songs.values.filter { it.id !in known }, library.filter { it.id !in taken }, samePhone = false)
        return doc.userData.remap { ref -> known[ref] ?: moved[ref] }
    }

    private suspend fun writeReceived(path: String, doc: BackupDocument, matched: Set<Long>) {
        val data = doc.userData.remap { id -> id.takeIf { it in matched } }
        files.writeText(path, BackupCodec.encode(BackupDocument(
            createdAtMs = doc.createdAtMs, appVersion = doc.appVersion,
            songs = doc.songs.filterKeys(data.songIds::contains), settings = emptyMap(), userData = data,
        )))
    }

    override suspend fun relinkReplaced(oldToNew: Map<Long, Long>) {
        if (oldToNew.isEmpty()) return
        val relinkDao = db.relinkDao()
        val playlistDao = db.playlistDao()
        val songDao = db.songDao()
        val paths = (oldToNew.keys + oldToNew.values).distinct().chunked(DB_CHUNK)
            .flatMap { songDao.getByIds(it) }.associate { it.id to it.filePath }
        db.useWriterConnection { c ->
            c.immediateTransaction {
                val existingNew = oldToNew.values.distinct().chunked(DB_CHUNK)
                    .flatMap { songDao.getByIds(it) }
                    .mapTo(HashSet()) { it.id }
                val pairs = oldToNew.filter { (old, new) -> old != new && new in existingNew }
                if (pairs.isEmpty()) return@immediateTransaction
                for ((old, new) in pairs) {
                    relinkDao.relinkFavorite(old, new)
                    playlistDao.relinkSongId(old, new)
                    relinkDao.relinkRating(old, new)
                    relinkDao.relinkEffects(old, new)
                    relinkDao.relinkCue(old, new)
                    relinkDao.relinkLinerNotes(old, new)
                    relinkDao.relinkPlayEvents(old, new)
                }
                db.statsDao().moveSongStats(pairs)
                val newIds = pairs.values.distinct()
                newIds.chunked(DB_CHUNK).forEach { chunk ->
                    relinkDao.refreshFavoritePaths(chunk)
                    relinkDao.refreshPlaylistPaths(chunk)
                    relinkDao.refreshStatsPaths(chunk)
                    relinkDao.refreshRatingPaths(chunk)
                    relinkDao.refreshEffectsPaths(chunk)
                    relinkDao.refreshCuePaths(chunk)
                    relinkDao.refreshLinerNotePaths(chunk)
                }
            }
        }
        val renamed = oldToNew.mapNotNull { (old, new) -> paths[old]?.let { from -> paths[new]?.let { from to it } } }.toMap()
        ledger.update { it.renamed(renamed) }
    }

    private companion object {
        const val DB_CHUNK = 500
        const val DEVICE_ID_FILE = "device_sync/device_id"
        const val PEERS_DIR = "device_sync/peers"

        /** Newest diary rows sent (about 15 MB of JSON), so a huge diary never pushes the manifest over its size cap. */
        const val MAX_PLAYS = 200_000

        fun Map<PlayKey, BackupPlay>.newest(max: Int): Map<PlayKey, BackupPlay> =
            if (size <= max) this else entries.sortedByDescending { it.key.startedAtMs }.take(max).associate { it.toPair() }

        val ID_PATTERN = Regex("[A-Za-z0-9-]{1,64}")
        val json = Json { ignoreUnknownKeys = true }

        fun isValidId(id: String) = ID_PATTERN.matches(id)
    }
}
