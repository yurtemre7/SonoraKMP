package de.yurtemre.sonora.devicesync

import android.content.IntentSender
import android.net.Uri
import de.yurtemre.sonora.shared.devicesync.DeviceSyncAuthException
import de.yurtemre.sonora.shared.devicesync.DeviceSyncClient
import de.yurtemre.sonora.shared.devicesync.DeviceSyncProtocolException
import de.yurtemre.sonora.shared.devicesync.DeviceSyncServer
import de.yurtemre.sonora.shared.devicesync.FetchResult
import de.yurtemre.sonora.shared.devicesync.FileKind
import de.yurtemre.sonora.shared.devicesync.Hello
import de.yurtemre.sonora.shared.devicesync.Manifest
import de.yurtemre.sonora.shared.devicesync.ManifestFile
import de.yurtemre.sonora.shared.devicesync.MixtapeManifest
import de.yurtemre.sonora.shared.devicesync.MixtapePlanner
import de.yurtemre.sonora.shared.devicesync.MixtapeResult
import de.yurtemre.sonora.shared.devicesync.MixtapeSleeve
import de.yurtemre.sonora.shared.devicesync.MixtapeValidator
import de.yurtemre.sonora.shared.devicesync.MixtapeWire
import de.yurtemre.sonora.shared.devicesync.PlanItem
import de.yurtemre.sonora.shared.devicesync.ReceiverIndex
import de.yurtemre.sonora.shared.devicesync.ReceiverSong
import de.yurtemre.sonora.shared.devicesync.ServerState
import de.yurtemre.sonora.shared.devicesync.Status
import de.yurtemre.sonora.shared.devicesync.SyncPaths
import de.yurtemre.sonora.shared.devicesync.SyncStorageException
import de.yurtemre.sonora.shared.devicesync.TransferPlan
import de.yurtemre.sonora.shared.devicesync.TransferPlanner
import de.yurtemre.sonora.shared.devicesync.TransferProgress
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.DeviceSyncDataException
import de.yurtemre.sonora.shared.repo.api.DeviceSyncDataRepository
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Process-wide device sync state machine (DSYNC-01..13). The UI observes [state] and calls the commands; the
 * [DeviceSyncService] keeps the process alive while sending or transferring.
 *
 * Sender: [startSending] ([DeviceSyncState.Preparing]) builds the manifest, starts the server and advertises it
 * until [cancel].
 * Receiver: [startReceiving] (discovery stops after [DISCOVERY_TIMEOUT_MS]; [searchAgain]) → pick a sender or type
 * its address and [connect] with the code (R3) → [state] is [DeviceSyncState.Planning]; [setDestination] re-plans →
 * [startTransfer] → files, library rescan, Replace (relink, then delete the old file: R2), data bundle → DONE to
 * the sender → [DeviceSyncState.Finished]. Cancel and failures leave without DONE (the sender keeps waiting with
 * its code). Any failure → [DeviceSyncState.Failed]; [retry] reconnects with the same code while it is likely
 * still valid and re-plans (verified files are then Present).
 * [onScreenHidden] stops the states the foreground service does not cover (preparing, discovery, connecting,
 * planning).
 *
 * Work runs in [scope]; the ports do their blocking IO on Dispatchers.IO. Codes and keys are never logged.
 */
class DeviceSyncController(
    private val scope: CoroutineScope,
    private val senders: SenderSessionFactory,
    private val clients: SyncClientFactory,
    private val discovery: SenderDiscoverySource,
    private val storage: ReceiverStorage,
    private val library: ReceiverLibrary,
    private val data: DeviceSyncDataRepository,
    private val deleter: ReplacedFileDeleter,
    private val deviceName: DeviceNameSource,
    private val clock: Clock,
    private val service: DeviceSyncServiceStarter,
    /** Called once a sender accepted this phone (the receiver side): remembers it for faster searches. */
    private val onConnected: (SyncTarget) -> Unit = {},
    /** Sender side of a mixtape handoff (D-102); null = this build cannot send mixtapes. */
    private val mixtapeSenders: MixtapeSenderFactory? = null,
    /** Receiver side of a mixtape handoff; null = mixtapes are not announced in HELLO, so a sender never offers one. */
    private val mixtapePlaylists: MixtapePlaylists? = null,
) {
    private enum class Role { Sender, Receiver }
    private data class PendingMixtape(val playlistId: String, val sleeve: MixtapeSleeve)

    private val lock = Any()
    private val _state = MutableStateFlow<DeviceSyncState>(DeviceSyncState.Idle)
    val state: StateFlow<DeviceSyncState> = _state.asStateFlow()

    private val _pendingDeleteRequest = MutableStateFlow<IntentSender?>(null)

    /** MediaStore delete confirmation (API 30+) the UI launches; answer with [onDeleteResult]. */
    val pendingDeleteRequest: StateFlow<IntentSender?> = _pendingDeleteRequest.asStateFlow()

    // All fields below are guarded by [lock].
    /** Bumped whenever the session is replaced or cancelled; work of an older generation may not touch [state]. */
    private var generation = 0
    private var role: Role? = null
    private var pendingMixtape: PendingMixtape? = null
    private var discoveryJob: Job? = null
    private var workJob: Job? = null
    private var client: SyncClient? = null
    private var manifest: Manifest? = null
    private var destination: Uri? = null
    private var target: SyncTarget? = null
    private var code: String? = null
    private var codeEnteredAtMs = 0L
    /** False once the sender has seen DONE (it then shows a new code) or the code was rejected. */
    private var codeUsable = false
    /** The sink of the running transfer. */
    private var sink: CommittingSyncFileSink? = null
    private var deleteAnswer: CompletableDeferred<Boolean>? = null
    /** A [plan] loop is running; it re-reads [destination] before it publishes (cleared atomically with that). */
    private var planInFlight = false
    /** The receiver index the published plan was made from (for the rescan decision after the transfer). */
    private var plannedIndex: ReceiverIndex? = null

    // ---- commands ----------------------------------------------------------------------------------------------

    fun startSending() = startSender { senders.start(it) }

    /**
     * Sender role for one playlist (D-102): like [startSending] but the server offers only [playlistId]'s songs as a
     * mixtape with [sleeve]. False when this build has no mixtape sender.
     */
    fun startSendingMixtape(playlistId: String, sleeve: MixtapeSleeve): Boolean {
        val factory = mixtapeSenders ?: return false
        startSender(PendingMixtape(playlistId, sleeve)) { factory.start(it, playlistId, sleeve) }
        return true
    }

    private fun startSender(mixtape: PendingMixtape? = null, start: suspend (String) -> SenderSession) {
        val gen = synchronized(lock) {
            resetLocked()
            role = Role.Sender
            pendingMixtape = mixtape
            // Visible at once: the walk and the bundle export can take a while; back or Cancel stops them.
            _state.value = DeviceSyncState.Preparing
            generation
        }
        launchWork(gen) {
            val session = try {
                start(deviceName.deviceName())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw RunFailure(DeviceSyncFailure.SenderStart, 0, e)
            }
            try {
                // The service reads the state when it starts: it must already be Sending, never Idle.
                set(gen, DeviceSyncState.Sending(session.code.value, session.codeExpiresAtMs.value, session.address, session.state.value, session.unsentSongs))
                service.ensureRunning()
                combine(session.code, session.codeExpiresAtMs, session.state) { c, exp, s ->
                    DeviceSyncState.Sending(c, exp, session.address, s, session.unsentSongs)
                }.takeWhile { it.server != ServerState.Done && it.server != ServerState.Stopped }
                    .collect { set(gen, it) }
                // The receiver fetched what it wanted and sent DONE: the sending session is over.
                set(gen, DeviceSyncState.Finished(null))
            } finally {
                session.stop()
            }
        }
    }

    fun startReceiving() = synchronized(lock) {
        resetLocked()
        beginDiscoveryLocked()
    }

    /** Pairs with [target] using [code] (R3: one sender at a time, picked by the user). */
    fun connect(target: SyncTarget, code: String) = synchronized(lock) {
        this.code = code
        codeEnteredAtMs = clock.nowMs()
        codeUsable = true
        connectLocked(target, code)
    }

    /** Sets the receiver's destination (after OpenDocumentTree + persisted write access); re-plans when connected. */
    fun setDestination(uri: Uri) = synchronized(lock) {
        destination = uri
        val offered = _state.value as? DeviceSyncState.MixtapeOffered
        if (offered != null) {
            _state.value = offered.copy(destination = uri, freeBytes = null, outsideLibrary = false)
            val gen = generation
            launchWorkLocked(gen) {
                val free = storageStep { storage.freeBytes(uri) }
                val outside = !storage.isInLibrary(uri)
                update(gen) { s ->
                    (s as? DeviceSyncState.MixtapeOffered)?.takeIf { it.destination == uri }?.copy(freeBytes = free, outsideLibrary = outside)
                }
            }
            return@synchronized
        }
        val planning = _state.value as? DeviceSyncState.Planning ?: return@synchronized
        // A running plan picks the new destination up before it publishes (see plan()); never cancel it, because
        // cancelling a client call ends the session.
        if (planInFlight) return@synchronized
        planInFlight = true
        _state.value = planning.copy(destination = uri, plan = null, freeBytes = null, computing = true, outsideLibrary = false)
        val gen = generation
        launchWorkLocked(gen) { plan(gen) }
    }

    suspend fun pickerInitialUri(): Uri = storage.pickerInitialUri()

    /**
     * Starts fetching the selected New/Replace/Changed items, then applies the data bundle. Refuses (false) unless a plan
     * for a writable destination is ready and the selection fits the free space with the 200 MB margin. An empty
     * selection fetches nothing but still applies the bundle (data-only device sync).
     */
    fun startTransfer(selectedIds: Set<Int>, removeExtras: Boolean = false, songEffects: Boolean = true): Boolean {
        synchronized(lock) {
            val planning = _state.value as? DeviceSyncState.Planning ?: return false
            val plan = planning.plan ?: return false
            val dest = planning.destination ?: return false
            if (planning.computing || planInFlight) return false
            val items = plan.items.filter { it.file.id in selectedIds && it.status != Status.Present }
            val index = plannedIndex ?: return false
            // An empty selection is valid: nothing to fetch (e.g. everything already Present), but the data
            // bundle (playlists, favorites, settings, stats) is still applied.
            if (!planning.fits(selectedIds)) return false
            val ids = items.map { it.file.id }
            _state.value = DeviceSyncState.Transferring(
                TransferProgress(-1, 0, 0, 0, plan.bytesNeeded(selectedIds), 0, ids.size, 0),
            )
            val gen = generation
            launchWorkLocked(gen) { receive(gen, plan, index, items, dest, removeExtras, songEffects) }
        }
        service.ensureRunning()
        return true
    }

    /**
     * Accepts the offered mixtape (D-102) and starts receiving it. Refuses (false) unless an offer with a writable
     * destination is showing and its songs fit the free space with the 200 MB margin. Until this call nothing has
     * been written; [cancel] declines.
     */
    fun acceptMixtape(): Boolean {
        synchronized(lock) {
            val offered = _state.value as? DeviceSyncState.MixtapeOffered ?: return false
            val dest = offered.destination ?: return false
            if (!offered.fits) return false
            _state.value = DeviceSyncState.Transferring(
                TransferProgress(-1, 0, 0, 0, offered.summary.totalBytes, 0, offered.summary.songCount, 0),
            )
            val gen = generation
            launchWorkLocked(gen) { receiveMixtape(gen, offered.offer, dest) }
        }
        service.ensureRunning()
        return true
    }

    /**
     * The device sync screen left the foreground (I4): preparing, discovery (multicast lock), connecting and
     * planning (an open session that blocks the sender) stop, without DONE. Sending, transferring and applying
     * keep running under the foreground service.
     */
    fun onScreenHidden() = synchronized(lock) {
        when (_state.value) {
            DeviceSyncState.Preparing, is DeviceSyncState.Discovering, is DeviceSyncState.Connecting,
            is DeviceSyncState.Planning, is DeviceSyncState.MixtapeOffered -> resetLocked()
            else -> Unit
        }
    }

    /** Restarts discovery after it stopped ([DeviceSyncState.Discovering.searchStopped]). */
    fun searchAgain() = synchronized(lock) {
        if (_state.value is DeviceSyncState.Discovering) {
            discoveryJob?.cancel()
            beginDiscoveryLocked()
        }
    }

    /** Stops whatever runs (sender, discovery, transfer, apply) and returns to [DeviceSyncState.Idle]. */
    fun cancel() = synchronized(lock) { resetLocked() }

    /** Android's background time limit is used up: the work stops and the screen says why. */
    fun onTimeLimit(): Unit = synchronized(lock) {
        if (!_state.value.isWorking) return@synchronized
        generation++
        cancelJobsLocked()
        closeClientLocked()
        _state.value = DeviceSyncState.Failed(DeviceSyncFailure.TimeLimit, sink?.committed?.size ?: 0)
    }

    /**
     * After [DeviceSyncState.Failed]: the sender restarts; the receiver reconnects with the same code when it is
     * likely still valid (not rejected, not used up by a finished session, younger than the code lifetime),
     * otherwise it goes back to discovery for a new code.
     */
    fun retry(): Unit = synchronized(lock) {
        val failed = _state.value as? DeviceSyncState.Failed ?: return@synchronized
        if (!failed.canRetry) return@synchronized
        when (role) {
            Role.Sender -> {
                val mixtape = pendingMixtape
                if (mixtape != null) {
                    startSendingMixtape(mixtape.playlistId, mixtape.sleeve) // re-takes the (reentrant) lock
                } else {
                    startSending() // re-takes the (reentrant) lock
                }
            }
            Role.Receiver -> {
                val t = target
                val c = code
                val fresh = clock.nowMs() - codeEnteredAtMs < DeviceSyncServer.CODE_LIFETIME_MS
                if (t != null && c != null && codeUsable && fresh) {
                    connectLocked(t, c)
                } else {
                    generation++
                    cancelJobsLocked()
                    closeClientLocked()
                    beginDiscoveryLocked()
                }
            }
            null -> resetLocked()
        }
    }

    /** The answer to [pendingDeleteRequest] (RESULT_OK → true). */
    fun onDeleteResult(granted: Boolean) {
        synchronized(lock) { deleteAnswer }?.complete(granted)
    }

    // ---- receiver work -----------------------------------------------------------------------------------------

    private fun connectLocked(target: SyncTarget, code: String) {
        generation++
        cancelJobsLocked()
        closeClientLocked()
        role = Role.Receiver
        this.target = target
        manifest = null
        plannedIndex = null
        sink = null
        _state.value = DeviceSyncState.Connecting(target)
        val gen = generation
        val c = clients.create()
        client = c
        launchWorkLocked(gen) {
            val hello = Hello(
                DeviceSyncServer.PROTOCOL_VERSION, data.deviceId(), deviceName.deviceName(),
                mixtape = mixtapePlaylists != null,
            )
            val m = try {
                c.connect(target.host, target.port, code, hello)
            } catch (e: DeviceSyncAuthException) {
                synchronized(lock) { if (gen == generation) codeUsable = false }
                throw e
            }
            runCatching { onConnected(target) }
            val needsDefault = synchronized(lock) {
                if (gen != generation) return@launchWorkLocked
                manifest = m
                destination == null
            }
            if (needsDefault) {
                val d = storageStep { storage.defaultDestination() }
                synchronized(lock) { if (gen == generation && destination == null) destination = d }
            }
            if (m.mixtape != null) {
                offerMixtape(gen, m)
                return@launchWorkLocked
            }
            synchronized(lock) {
                if (gen != generation) return@launchWorkLocked
                planInFlight = true
            }
            plan(gen)
        }
    }

    /** Shows the confirm screen for a mixtape offer; nothing is written yet (D-102). */
    private suspend fun offerMixtape(gen: Int, m: Manifest) {
        // The client already checked this; a fake or future client must not skip it.
        val offer = (MixtapeValidator.validate(m.mixtape ?: return) as? MixtapeResult.Valid)?.manifest
            ?: throw DeviceSyncProtocolException(DeviceSyncServer.ERROR_MIXTAPE_INVALID)
        if (mixtapePlaylists == null || !MixtapeWire.isConsistent(m.copy(mixtape = offer))) {
            throw DeviceSyncProtocolException(DeviceSyncServer.ERROR_MIXTAPE_INVALID)
        }
        val dest = synchronized(lock) { destination }
        val free = if (dest == null) null else storageStep { storage.freeBytes(dest) }
        set(gen, DeviceSyncState.MixtapeOffered(m.deviceName, offer, dest, free, outsideLibrary = dest != null && !storage.isInLibrary(dest)))
    }

    /**
     * Writes the accepted mixtape through the safe-write sink below `Mixtapes/<name>/`, rescans, then adds ONE new
     * playlist (a "(2)" suffix on a name clash). Existing files and playlists are never touched; DONE only at the end.
     */
    private suspend fun receiveMixtape(gen: Int, offer: MixtapeManifest, dest: Uri) {
        val c = synchronized(lock) {
            if (gen != generation) return
            checkNotNull(client) { "no client" }
        }
        val playlists = checkNotNull(mixtapePlaylists) { "no playlists" }
        val sink = storageStep { storage.openSink(dest) }
        synchronized(lock) { if (gen == generation) this.sink = sink }
        try {
            val scan = storageStep { storage.scan(dest) }
            val names = storageStep { playlists.existingNames() }
            val plan = MixtapePlanner.plan(offer, scan.index.existing.keys, names)
            val files = MixtapeWire.filesFor(offer).associate { it.id to it.copy(relPath = plan.destPaths[it.id]) }
            val ids = files.keys.sorted()
            c.fetch(ids, RemappingSink(sink, files)) { set(gen, DeviceSyncState.Transferring(it)) }
            val committed = sink.committed
            val root = storage.rootPath(dest)?.trimEnd('/')
            var songIds = emptyList<Long>()
            if (root != null && committed.isNotEmpty()) {
                set(gen, DeviceSyncState.Applying(ApplyStep.LibrarySync))
                storageStep {
                    library.indexNewFiles(committed.values.map { "$root/$it" })
                    library.sync()
                }
                songIds = ids.mapNotNull { id -> committed[id]?.let { storageStep { library.songIdByPath("$root/$it") } } }
            }
            set(gen, DeviceSyncState.Applying(ApplyStep.Data))
            val name = if (songIds.isEmpty()) {
                plan.playlistName
            } else {
                dataStep { playlists.create(plan.playlistName, songIds, offer.sleeve.note.ifEmpty { null }) }
            }
            c.close()
            synchronized(lock) {
                if (client === c) client = null
                codeUsable = false
            }
            set(
                gen,
                DeviceSyncState.MixtapeReceived(
                    playlistName = name,
                    songs = songIds.size,
                    failed = ids.size - committed.size,
                    playlistSkipped = root == null && committed.isNotEmpty(),
                    songsNotInLibrary = if (root == null) 0 else committed.size - songIds.size,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw RunFailure(failureOf(e), sink.committed.size, e)
        }
    }

    /** Hands the planner's destination path (not the sender's) to the real sink; all other behaviour is the sink's. */
    private class RemappingSink(
        private val inner: CommittingSyncFileSink,
        private val files: Map<Int, ManifestFile>,
    ) : CommittingSyncFileSink {
        override val committed: Map<Int, String> get() = inner.committed
        private fun mapped(file: ManifestFile) = files[file.id] ?: throw IOException("unknown_file")
        override fun begin(file: ManifestFile) = inner.begin(mapped(file))
        override fun commit(file: ManifestFile, sha256Hex: String) = inner.commit(mapped(file), sha256Hex)
        override fun abort(file: ManifestFile) = inner.abort(mapped(file))
        override fun canWrite() = inner.canWrite()
    }

    /** Plans against the current destination, again if it changed meanwhile, and publishes [DeviceSyncState.Planning]. */
    private suspend fun plan(gen: Int) = try {
        planLoop(gen)
    } finally {
        synchronized(lock) { if (gen == generation) planInFlight = false }
    }

    private suspend fun planLoop(gen: Int) {
        while (true) {
            val (m, c, dest) = synchronized(lock) {
                if (gen != generation) return
                Triple(manifest ?: return, client ?: return, destination)
            }
            if (dest == null) {
                synchronized(lock) {
                    if (gen != generation) return
                    if (destination == null) {
                        planInFlight = false
                        _state.value = DeviceSyncState.Planning(m.deviceName, null, null, null)
                        return
                    }
                }
                continue
            }
            set(gen, DeviceSyncState.Planning(m.deviceName, dest, null, null, computing = true))
            val scan = storageStep { storage.scan(dest) }
            var plan = TransferPlanner.plan(m.files, scan.index, m.alsoHas)
            val ambiguous = plan.items.filter { it.needsFingerprint }.map { it.file.id }
            if (ambiguous.isNotEmpty()) {
                val senderFps = fetchSenderFingerprints(ambiguous) { c.fingerprints(it) }
                val candidates = fingerprintCandidates(plan.items, scan.index.existing)
                val receiverFps = storageStep { storage.fingerprints(scan, candidates) }
                // A file the fingerprints matched is on the receiver (maybe under another name): never an extra.
                val matched = receiverFps.filterValues { it in senderFps.values }.keys.mapTo(HashSet()) { it.lowercase() }
                plan = plan.copy(
                    items = resolveAmbiguous(plan.items, senderFps, receiverFps),
                    extras = plan.extras.filter { it.relPath?.lowercase() !in matched },
                )
            }
            val free = storageStep { storage.freeBytes(dest) }
            val outside = !storage.isInLibrary(dest)
            synchronized(lock) {
                if (gen != generation) return
                if (destination == dest) {
                    planInFlight = false
                    plannedIndex = scan.index
                    _state.value = DeviceSyncState.Planning(
                        m.deviceName, dest, plan, free, outsideLibrary = outside, songEffects = m.bundle.songEffects,
                    )
                    return
                }
            }
        }
    }

    private suspend fun receive(
        gen: Int, plan: TransferPlan, index: ReceiverIndex, items: List<PlanItem>, dest: Uri, removeExtras: Boolean,
        songEffects: Boolean,
    ) {
        val (m, c) = synchronized(lock) {
            if (gen != generation) return
            Pair(checkNotNull(manifest) { "no manifest" }, checkNotNull(client) { "no client" })
        }
        val replacing = items.filter { it.status == Status.Changed }.mapTo(HashSet()) { it.file.id }
        val sink = if (items.isEmpty()) null else storageStep { storage.openSink(dest, replacing) }
        synchronized(lock) { if (gen == generation) this.sink = sink }
        try {
            val result = if (sink == null) {
                FetchResult(emptyList(), emptyMap())
            } else {
                c.fetch(items.map { it.file.id }, sink) { set(gen, DeviceSyncState.Transferring(it)) }
            }
            val committed = sink?.committed.orEmpty()
            // Storage that did not take everything is no moment to delete songs from it.
            val allSaved = DeviceSyncClient.FAILURE_WRITE !in result.failed.values
            val summary = afterTransfer(gen, m, plan, index, items, dest, committed, removeExtras && allSaved, songEffects)
            // DONE only now, after a successful transfer and apply: the sender then reports "sent" and shows a
            // new code. Any failure before this leaves without DONE (onFailure → abort).
            c.close()
            synchronized(lock) {
                if (client === c) client = null
                codeUsable = false
            }
            val failed = result.failed.mapNotNull { (id, reason) ->
                items.firstOrNull { it.file.id == id }?.let { FailedFile(it.file.relPath, reason) }
            }
            set(gen, DeviceSyncState.Finished(summary.copy(failed = failed)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw RunFailure(failureOf(e), sink?.committed?.size ?: 0, e)
        }
    }

    /** Library rescan, Replace (relink first, then delete: R2), then the data bundle (DSYNC-12/13). */
    private suspend fun afterTransfer(
        gen: Int,
        m: Manifest,
        plan: TransferPlan,
        index: ReceiverIndex,
        items: List<PlanItem>,
        dest: Uri,
        committed: Map<Int, String>,
        removeExtras: Boolean,
        songEffects: Boolean,
    ): DeviceSyncSummary {
        val root = storage.rootPath(dest)?.trimEnd('/')
        fun absolute(rel: String) = "$root/$rel"
        var idRemap = emptyMap<Long, Long>()
        // I3: also rescan when files already here are missing from the library (an earlier run copied them and
        // stopped before applying) or the library lists files that are gone (a cancel during deletion).
        val updated = items.filter { it.status == Status.Changed && it.file.id in committed }
        val unindexed = if (root == null) emptyList() else presentButUnindexed(plan, index)
        if (root != null && (committed.isNotEmpty() || unindexed.isNotEmpty() || hasVanishedSongs(index))) {
            set(gen, DeviceSyncState.Applying(ApplyStep.LibrarySync))
            idRemap = storageStep {
                val paths = (committed.values + unindexed).map(::absolute)
                if (paths.isNotEmpty()) library.indexNewFiles(paths)
                val covers = updated.filter { it.file.kind == FileKind.Cover }.map { absolute(committed.getValue(it.file.id)) }
                if (covers.isNotEmpty()) library.coversChanged(covers)
                (library.sync() as? SyncOutcome.Success)?.idRemap.orEmpty()
            }
        }

        val replaceItems = items.filter { it.status == Status.Replace && it.replaces != null && it.file.id in committed }
        val oldToNew = LinkedHashMap<Long, Long>()
        val oldPathById = HashMap<Long, String>()
        if (root != null) {
            for (item in replaceItems) {
                val planned = item.replaces!!
                val newPath = absolute(committed.getValue(item.file.id))
                // Never touch the old file unless the new one is committed *and* indexed.
                val newId = storageStep { library.songIdByPath(newPath) } ?: continue
                val oldSongId = idRemap[planned.songId] ?: planned.songId
                if (CueVirtualSongs.isVirtual(oldSongId)) continue // its path is a whole album
                // Re-read the old song now: ids can shift between planning and here (another library sync).
                val old = storageStep { library.song(oldSongId) } ?: continue
                if (!stillPlannedSong(old, planned, root)) continue
                if (old.path == newPath || oldSongId == newId) continue
                oldToNew[oldSongId] = newId
                oldPathById[oldSongId] = old.path
            }
        }
        var deleted = emptySet<String>()
        if (oldToNew.isNotEmpty()) {
            set(gen, DeviceSyncState.Applying(ApplyStep.Replacing))
            dataStep { data.relinkReplaced(oldToNew) }
            deleted = try {
                storageStep { deleter.delete(oldPathById.values.toList(), dest, ::confirmDelete) }
            } catch (e: CancellationException) {
                // Files may already be gone: let the library drop them even though the run was cancelled.
                withContext(NonCancellable) { runCatching { library.sync() } }
                throw e
            }
            if (deleted.isNotEmpty()) storageStep { library.sync() } // drop the deleted songs from the library
        }
        val replaced = oldPathById.values.count { it in deleted }

        // Mirror: songs the sender does not have. Each is re-read and must still match what was planned; the files
        // replaced above and anything just written are never touched. Declined deletions simply stay.
        var removed = 0
        if (removeExtras && root != null && plan.extras.isNotEmpty()) {
            val targets = ArrayList<String>()
            val written = committed.values.mapTo(HashSet()) { absolute(it).lowercase() }
            for (extra in plan.extras) {
                val songId = idRemap[extra.songId] ?: extra.songId
                if (CueVirtualSongs.isVirtual(songId)) continue // its path is a whole album
                val current = storageStep { library.song(songId) } ?: continue
                if (!stillPlannedSong(current, extra, root)) continue
                if (current.path in oldPathById.values || current.path.lowercase() in written) continue
                targets += current.path
            }
            if (targets.isNotEmpty()) {
                set(gen, DeviceSyncState.Applying(ApplyStep.Removing))
                val gone = try {
                    storageStep { deleter.delete(targets, dest, ::confirmDelete) }
                } catch (e: CancellationException) {
                    withContext(NonCancellable) { runCatching { library.sync() } }
                    throw e
                }
                if (gone.isNotEmpty()) storageStep { library.sync() }
                removed = gone.size
            }
        }

        val audio = items.filter { it.file.kind == FileKind.Audio }.mapNotNull { committed[it.file.id] }
        val notInLibrary = if (root == null) 0 else storageStep { audio.count { library.songIdByPath(absolute(it)) == null } }

        set(gen, DeviceSyncState.Applying(ApplyStep.Data))
        val applied = dataStep { data.applyBundle(m.bundle, m.deviceId, songEffects) }
        val bytes = plan.items.filter { it.file.id in committed }.sumOf { it.file.size }
        return DeviceSyncSummary(
            filesCopied = committed.size - replaceItems.size - updated.size,
            filesReplaced = replaced,
            filesKeptBoth = replaceItems.size - replaced,
            filesRemoved = removed,
            filesUpdated = updated.size,
            failed = emptyList(),
            bytes = bytes,
            playlists = applied.playlists,
            favorites = applied.favorites,
            settings = applied.settings,
            statsSongsAdded = applied.statsSongsAdded,
            completeListensAdded = applied.completeListensAdded,
            localeChanged = applied.localeChanged,
            rescanSkipped = root == null && committed.isNotEmpty(),
            songsNotInLibrary = notInLibrary,
        )
    }

    private suspend fun confirmDelete(request: IntentSender): Boolean {
        val answer = CompletableDeferred<Boolean>()
        synchronized(lock) {
            deleteAnswer = answer
            _pendingDeleteRequest.value = request
        }
        return try {
            // No answer from the UI (screen closed, process UI recreated): count it as declined, keep both files.
            withTimeoutOrNull(DELETE_CONFIRM_TIMEOUT_MS) { answer.await() } ?: false
        } finally {
            synchronized(lock) {
                if (deleteAnswer === answer) {
                    deleteAnswer = null
                    _pendingDeleteRequest.value = null
                }
            }
        }
    }

    // ---- plumbing ----------------------------------------------------------------------------------------------

    private fun beginDiscoveryLocked() {
        generation++
        role = Role.Receiver
        _state.value = DeviceSyncState.Discovering()
        val gen = generation
        discoveryJob = scope.launch {
            val ended = withTimeoutOrNull(DISCOVERY_TIMEOUT_MS) {
                discovery.discover()
                    .catch { e ->
                        // discover() fails with an IOException when mDNS cannot run: the UI offers manual IP:port.
                        if (e is CancellationException) throw e
                        update(gen) { s -> (s as? DeviceSyncState.Discovering)?.copy(discoveryFailed = true) }
                    }
                    .collect { list ->
                        update(gen) { s -> (s as? DeviceSyncState.Discovering)?.copy(senders = list, discoveryFailed = false) }
                    }
            }
            // Timed out: discovery (and its multicast lock) stops; the senders found so far stay listed.
            if (ended == null) update(gen) { s -> (s as? DeviceSyncState.Discovering)?.copy(searchStopped = true) }
        }
    }

    /** Cancels everything, closes the connection and forgets the session. */
    private fun resetLocked() {
        generation++
        cancelJobsLocked()
        closeClientLocked()
        role = null
        pendingMixtape = null
        manifest = null
        destination = null
        target = null
        code = null
        codeUsable = false
        plannedIndex = null
        sink = null
        _state.value = DeviceSyncState.Idle
    }

    private fun cancelJobsLocked() {
        discoveryJob?.cancel()
        discoveryJob = null
        workJob?.cancel()
        workJob = null
        planInFlight = false
        deleteAnswer?.complete(false)
        deleteAnswer = null
        _pendingDeleteRequest.value = null
    }

    /** Leaves the session without DONE (cancel, replace, failure): the sender keeps waiting with its code. */
    private fun closeClientLocked() {
        val c = client ?: return
        client = null
        scope.launch { c.abort() }
    }

    private fun launchWork(gen: Int, block: suspend () -> Unit) = synchronized(lock) { launchWorkLocked(gen, block) }

    private fun launchWorkLocked(gen: Int, block: suspend () -> Unit) {
        if (gen != generation) return
        workJob = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onFailure(gen, e)
            }
        }
    }

    private fun onFailure(gen: Int, e: Exception) = synchronized(lock) {
        if (gen != generation) return@synchronized
        val reason = (e as? RunFailure)?.reason ?: failureOf(e)
        val kept = (e as? RunFailure)?.filesKept ?: 0
        // A failed client call has already ended the session; aborting is a no-op then.
        closeClientLocked()
        // After a wrong code or the cool-down the sender shows another code: the user enters the new one.
        if (reason == DeviceSyncFailure.CodeMismatch || reason == DeviceSyncFailure.TooManyAttempts) codeUsable = false
        val canRetry = reason != DeviceSyncFailure.VersionMismatch && reason != DeviceSyncFailure.LibraryTooLarge &&
            reason != DeviceSyncFailure.MixtapeUnsupported
        _state.value = DeviceSyncState.Failed(reason, kept, canRetry)
    }

    private fun set(gen: Int, s: DeviceSyncState) = synchronized(lock) {
        if (gen == generation) _state.value = s
    }

    private fun update(gen: Int, f: (DeviceSyncState) -> DeviceSyncState?) = synchronized(lock) {
        if (gen == generation) f(_state.value)?.let { _state.value = it }
    }

    private suspend fun <T> storageStep(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw StorageFailure(e)
    }

    private suspend fun <T> dataStep(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: DeviceSyncDataException) {
        throw e
    } catch (e: Exception) {
        throw DataFailure(e)
    }

    private class StorageFailure(cause: Exception) : Exception(cause)

    private class DataFailure(cause: Exception) : Exception(cause)

    private class RunFailure(val reason: DeviceSyncFailure, val filesKept: Int, cause: Exception) : Exception(cause)

    companion object {
        const val DELETE_CONFIRM_TIMEOUT_MS = 2 * 60_000L
        /** Discovery stops after this (I4); the UI offers "Search again" and manual entry. */
        const val DISCOVERY_TIMEOUT_MS = 2 * 60_000L

        /**
         * Relative paths (as they exist in the destination) of Present audio files found there by path that the
         * library does not list (case-insensitive).
         */
        internal fun presentButUnindexed(plan: TransferPlan, index: ReceiverIndex): List<String> {
            val existing = index.existing.keys.associateBy { it.lowercase() }
            val inLibrary = index.library.mapNotNullTo(HashSet()) { it.relPath?.lowercase() }
            return plan.items.mapNotNull { item ->
                if (item.status != Status.Present || item.file.kind != FileKind.Audio) return@mapNotNull null
                val key = SyncPaths.sanitize(item.file.relPath)?.lowercase() ?: return@mapNotNull null
                existing[key]?.takeIf { key !in inLibrary }
            }.distinct()
        }

        /** The library lists songs in the destination whose files are gone. */
        internal fun hasVanishedSongs(index: ReceiverIndex): Boolean {
            val existing = index.existing.keys.mapTo(HashSet()) { it.lowercase() }
            return index.library.any { s -> s.relPath?.let { it.lowercase() !in existing } == true }
        }

        /** The planned old song is still the same file: same tags and format, and the same path when known. */
        internal fun stillPlannedSong(current: LibrarySongInfo, planned: ReceiverSong, root: String): Boolean {
            fun norm(v: String) = v.trim().lowercase() // as SongMatcher's tag key
            if (norm(current.title) != norm(planned.title) || norm(current.artist) != norm(planned.artist) ||
                norm(current.album) != norm(planned.album)
            ) return false
            if (SyncPaths.extension(current.path) != planned.extension) return false
            return planned.relPath == null || ReceiverIndexBuilder.relativeTo(root, current.path) == planned.relPath
        }

        /**
         * Client calls are not wrapped, so a plain IOException there is the connection; local storage and data
         * steps are wrapped ([StorageFailure], [DataFailure]) before they reach this.
         */
        fun failureOf(e: Throwable): DeviceSyncFailure = when (e) {
            is StorageFailure, is SyncStorageException, is SecurityException -> DeviceSyncFailure.Storage
            is DataFailure -> DeviceSyncFailure.DataApply
            // Only the handshake's mismatch is a wrong code; a record that fails its tag after pairing is data.
            is DeviceSyncAuthException ->
                if (e.message == DeviceSyncServer.ERROR_CODE_MISMATCH) DeviceSyncFailure.CodeMismatch
                else DeviceSyncFailure.Protocol
            is DeviceSyncProtocolException -> when (e.message) {
                DeviceSyncServer.ERROR_VERSION_MISMATCH -> DeviceSyncFailure.VersionMismatch
                DeviceSyncServer.ERROR_TOO_MANY_ATTEMPTS -> DeviceSyncFailure.TooManyAttempts
                DeviceSyncServer.ERROR_LIBRARY_TOO_LARGE -> DeviceSyncFailure.LibraryTooLarge
                DeviceSyncServer.ERROR_MIXTAPE_UNSUPPORTED -> DeviceSyncFailure.MixtapeUnsupported
                else -> DeviceSyncFailure.Protocol
            }
            is DeviceSyncDataException -> DeviceSyncFailure.DataApply
            is IOException -> DeviceSyncFailure.Network // SocketException, SocketTimeoutException, ConnectException, ...
            else -> DeviceSyncFailure.Unknown
        }
    }
}
