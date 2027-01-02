package de.yurtemre.sonora.shared.repo.impl

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import de.yurtemre.sonora.shared.audio.Mp3Duration
import de.yurtemre.sonora.shared.audio.ReplayGainMath
import de.yurtemre.sonora.shared.audio.replaygain.ReplayGainReader
import kotlin.math.abs
import de.yurtemre.sonora.shared.db.ArtistImageEntity
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SongPathRow
import de.yurtemre.sonora.shared.db.SongRenumbering
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.db.toEntity
import de.yurtemre.sonora.shared.db.toModel
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.cue.CueSheetSource
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.library.ArtistGrouper
import de.yurtemre.sonora.shared.library.SplitRules
import de.yurtemre.sonora.shared.library.LibrarySearchIndex
import de.yurtemre.sonora.shared.library.searchIndexes
import de.yurtemre.sonora.shared.library.shareHot
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.BackgroundWork
import de.yurtemre.sonora.shared.repo.api.BackgroundWork.Stage
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.LibraryScanner
import de.yurtemre.sonora.shared.repo.api.NoMusicAccessException
import de.yurtemre.sonora.shared.repo.api.EnrichmentPart
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.scan.ArtworkPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.updateAndGet
import de.yurtemre.sonora.shared.library.LibraryFilter
import de.yurtemre.sonora.shared.library.sameFileTime
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** LIB-04/08/21/22/23 library cache + sync orchestration (D-19, D-20, D-49). */
class LibraryRepositoryImpl(
    private val db: SonoraDatabase,
    private val scanner: LibraryScanner,
    private val settings: LibrarySettings,
    private val platform: LibraryPlatform,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val seedStartDelayMs: Long = 3_000,
    private val seedItemDelayMs: Long = 100,
    /** Reads the `.cue` files of a picked SAF folder; null = no CUE support on this platform. */
    private val cueSource: CueSheetSource? = null,
    /** Tells whether files changed since the last sync; null = [syncIfChanged] does nothing. */
    private val mediaIndex: MediaIndex? = null,
    /** Translates song ids stored outside the database (the saved queue); same map as [renumbered], which follows. */
    private val onRenumbered: suspend (Map<Long, Long>) -> Unit = {},
) : LibraryRepository {
    private val songDao = db.songDao()
    private val syncMutex = Mutex()
    private val queueLock = Mutex()
    /** The sync that waits for its turn: whoever asks before it has begun gets this one. */
    private var waitingSync: Deferred<SyncOutcome>? = null
    /** Syncs somebody asked for that are not through yet, also those that wait for another one. */
    private val syncsAsked = MutableStateFlow(0)
    private var seedJob: Job? = null
    private var enrichJob: Job? = null
    private var rgJob: Job? = null
    private var durationJob: Job? = null
    private var tagJob: Job? = null

    /** Counts the changes that have to show at once (see [pacedRows]). */
    private val urgentChanges = MutableStateFlow(0)
    override fun showChangesNow() = urgentChanges.update { it + 1 }

    /**
     * LIB-33: every reload reads and regroups the whole library, and the background passes write hundreds of small
     * batches. So after each reload the next one waits, longer the larger the library is, unless [showChangesNow] says
     * that somebody is looking for a change. Room keeps one pending change meanwhile and reads the rows only when asked
     * for the next list, so the last change always arrives.
     */
    private fun pacedRows(): Flow<List<SongEntity>> = flow {
        var seen = urgentChanges.value
        songDao.observeAll().collect { rows ->
            emit(rows)
            withTimeoutOrNull(reloadPauseMs(rows.size)) { urgentChanges.first { it != seen } }
            seen = urgentChanges.value
        }
    }

    /** The songs of the library without favourites, which change on their own and often: a tap must not map every row again. */
    private fun librarySongs(): Flow<List<Song>> = combine(
        pacedRows(), db.cueTrackDao().observeAll(), settings.cueTracksVisible(),
    ) { rows, cueRows, cueVisible ->
        // Tag first, else the computed loudness (R128 scan): playback, SongInfo and the ledger all read `replayGain`.
        val models = ReplayGainMath.withComputed(rows.map { it.toModel() })
        // CUE tracks replace their audio file while visible; they carry their own (negative) favorite ids.
        if (cueRows.isEmpty() || !cueVisible) models else CueVirtualSongs.apply(models, cueRows)
    }.keepingSongs()

    /** D1: one hot upstream (DB join + entity mapping on [Dispatchers.Default]) shared by every collector; replay = 1. */
    override val allSongs: SharedFlow<List<Song>> = combine(
        librarySongs(), db.favoritesDao().observeSongs(), settings.hiddenSongPaths(),
    ) { songs, favs, hiddenPaths ->
        val byId = favs.associateBy { it.songId }
        val shown = if (hiddenPaths.isEmpty()) songs else songs.filterNot { it.filePath in hiddenPaths }
        shown.map { s -> byId[s.id]?.let { s.copy(isFavorite = true, favoriteDateMs = it.favoritedAtMs) } ?: s }
    }.keepingSongs().flowOn(Dispatchers.Default).shareHot(scope)

    /** Music and podcasts: one split for everybody. */
    private val split: SharedFlow<Pair<List<Song>, List<Song>>> =
        combine(allSongs, podcastRule(db.podcastChoiceDao(), settings.podcastMinutes())) { songs, rule -> songs.partition { !rule.isPodcast(it) } }
            .flowOn(Dispatchers.Default).shareHot(scope)
    override val songs: SharedFlow<List<Song>> =
        split.map { it.first }.distinctUntilChanged().flowOn(Dispatchers.Default).shareHot(scope)
    override val podcasts: Flow<List<Song>> = split.map { it.second }.distinctUntilChanged().flowOn(Dispatchers.Default)
    override val artistImages: Flow<Map<String, String>> =
        db.artistImageDao().observeAll().map { l -> l.associate { it.artistKey to it.path } }
    override val isSyncing: Flow<Boolean> = syncsAsked.map { it > 0 }.distinctUntilChanged()
    private val _renumbered = MutableSharedFlow<Map<Long, Long>>(extraBufferCapacity = 16)
    override val renumbered: SharedFlow<Map<Long, Long>> = _renumbered.asSharedFlow()

    /** Running stages → latest progress; published (lowest stage first) at most every [PROGRESS_THROTTLE_MS]. */
    private val activeWork = MutableStateFlow<Map<Stage, BackgroundWork>>(emptyMap())
    private val _backgroundWork = MutableStateFlow<BackgroundWork?>(null)
    override val backgroundWork: StateFlow<BackgroundWork?> = _backgroundWork.asStateFlow()
    private val _backgroundTasks = MutableStateFlow<List<BackgroundWork>>(emptyList())
    override val backgroundTasks: StateFlow<List<BackgroundWork>> = _backgroundTasks.asStateFlow()

    /** `total <= 0` = amount unknown (indeterminate). Indexing has no items: it ends with its closing report. */
    private fun report(stage: Stage, done: Int, total: Int) {
        if (stage == Stage.Indexing && total > 0 && done >= total) return finish(Stage.Indexing)
        if (total <= 0) activeWork.update { it + (stage to BackgroundWork(stage, 0, 0)) }
        else activeWork.update { it + (stage to BackgroundWork(stage, done.coerceIn(0, total), total)) }
    }
    private fun advance(stage: Stage, total: Int) =
        activeWork.update { m -> m + (stage to BackgroundWork(stage, ((m[stage]?.done ?: 0) + 1).coerceAtMost(total), total)) }
    private fun finish(vararg stages: Stage) = activeWork.update { it - stages.toSet() }

    // Grouping reads the artist split rules; a rules change re-emits from here (one regroup, no rescan).
    val albums: Flow<List<AlbumGroup>> = combine(songs, SplitRules.artist) { s, _ -> AlbumGrouper.build(s) }
    val artists: Flow<List<ArtistGroup>> =
        combine(songs, artistImages, SplitRules.artist) { s, img, _ -> ArtistGrouper.build(s, AlbumGrouper.build(s), img) }
    /** One index for the Home search and the library tabs, folded on [Dispatchers.Default] (LIB-13). */
    override val searchIndex: SharedFlow<LibrarySearchIndex> = songs.searchIndexes().flowOn(Dispatchers.Default).shareHot(scope)

    init {
        // D-20: patch rows when background art extraction finishes.
        scope.launch { platform.backgroundArt.collect { m -> m.forEach { (album, path) -> songDao.updateArtworkForAlbum(album, path) } } }
        // StateFlow collection is conflated, so the delay throttles emissions to >= 150 ms apart.
        scope.launch {
            activeWork.collect { m ->
                _backgroundTasks.value = m.values.sortedBy { it.stage.ordinal }
                _backgroundWork.value = _backgroundTasks.value.firstOrNull()
                delay(PROGRESS_THROTTLE_MS)
            }
        }
    }

    override suspend fun getSong(id: Long): Song? = if (CueVirtualSongs.isVirtual(id)) getVirtualSong(id) else songDao.getById(id)?.let { e ->
        // Alone, a song only gets its track gain from computed loudness (the album gain needs the whole album).
        ReplayGainMath.withComputed(listOf(e.toModel(db.favoritesDao().getSong(id)))).single()
    }
    /** A virtual CUE track by its id, wherever the CUE setting stands (a saved queue may still hold it). */
    private suspend fun getVirtualSong(id: Long): Song? {
        val row = db.cueTrackDao().get(id) ?: return null
        val parent = songDao.getByPath(row.filePath)?.toModel() ?: return null
        val fav = db.favoritesDao().getSong(id)
        return CueVirtualSongs.toSong(parent, row)?.let { s -> if (fav == null) s else s.copy(isFavorite = true, favoriteDateMs = fav.favoritedAtMs) }
    }
    override suspend fun getSongByPath(filePath: String): Song? = songDao.getByPath(filePath)?.let { getSong(it.id) }

    /** Runs in the library's own scope: a page that asked for it can be left without cutting the scan off. */
    override suspend fun sync(): SyncOutcome = queueLock.withLock { waitingSync ?: startSync().also { waitingSync = it } }.await()

    private fun startSync(): Deferred<SyncOutcome> {
        syncsAsked.update { it + 1 }
        report(Stage.Scanning, 0, 0)
        return scope.async(Dispatchers.Default) { runSync() } // compares every song: not on the main thread
    }

    private suspend fun runSync(): SyncOutcome {
        return try {
            syncMutex.withLock {
                queueLock.withLock { waitingSync = null } // the settings are read from here on
                report(Stage.Scanning, 0, 0) // the one before has ended the stage
                scanAndStore(mediaIndex?.token(settings.scanFolder().first), keep = null)
            }
        } finally {
            if (syncsAsked.updateAndGet { it - 1 } == 0) finish(Stage.Scanning)
        }
    }

    override suspend fun syncIfChanged(): SyncOutcome? = syncMutex.withLock {
        val index = mediaIndex ?: return null
        if (settings.lastSyncMs() == null) return null // the first scan is the user's
        val token = index.token(settings.scanFolder().first)
        if (token == null) return null
        if (token == settings.syncedIndexToken() && (enrichJob?.isActive == true || (settings.enrichmentDone() && !coversLost()))) {
            resumePasses()
            return null
        }
        // Also when the covers of the last scan were cut short or Android removed them: the scan checks that the folder is there first.
        val filter = settings.libraryFilter().prepare()
        val root = settings.scanFolder().first?.let(LibraryFilter::normalize)
        withContext(Dispatchers.Default) {
            // A song that no longer belongs to the library (another folder, excluded since) is not kept because its file is there.
            scanAndStore(token) { song ->
                (root == null || LibraryFilter.normalize(song.filePath).startsWith("$root/")) &&
                    filter.accepts(song.filePath, song.durationMs) && !index.isGone(song.filePath)
            }
        }
    }

    /**
     * LIB-32: nothing to scan, but the app may have been closed before the passes of the last scan were through. Each
     * takes up the songs it has not done yet. Once per start, because a file it can't read would come up every time;
     * the tag pass tries those again.
     */
    private fun resumePasses() {
        if (rgJob == null) startGainPass()
        if (durationJob == null) startDurationPass()
        if (tagJob?.isActive != true) startTagPass()
        if (seedJob == null && enrichJob?.isActive != true) startSeedPass()
    }

    private suspend fun lostCovers(): List<String> =
        withContext(Dispatchers.IO) { songDao.getArtworkPaths().filter(platform.isLostCover) }
    private suspend fun coversLost() = lostCovers().isNotEmpty()

    /** [keep]: cached songs the scan did not see that stay anyway; null = a complete scan is authoritative. */
    private suspend fun scanAndStore(indexToken: String?, keep: ((Song) -> Boolean)?): SyncOutcome {
        val start = clock.nowMs()
        return try {
            val cachedEntities = songDao.getAll()
            val cached = cachedEntities.map { it.toModel() }
            val (path, uri) = settings.scanFolder()
            val result = try {
                scanner.scan(path, uri, cached, settings.libraryFilter())
            } catch (c: CancellationException) { throw c } catch (_: NoMusicAccessException) {
                return SyncOutcome.NoAccess
            } catch (t: Throwable) {
                return SyncOutcome.Failed(t) // D-19: cache untouched
            } ?: return SyncOutcome.FolderMissing
            // A partial scan (part of the tree unlistable) only adds/updates: cached songs it did not see
            // are kept, not deleted as stale. A complete scan — including a genuinely empty folder — is
            // authoritative and clears what is gone.
            val scanned = when {
                !result.complete -> retainUnseen(cached, result.songs)
                keep != null -> retainUnseen(cached.filter(keep), result.songs)
                else -> result.songs
            }
            val merged = merge(cached, scanned, result.complete)
            val next = merged.map { it.toEntity() }
            // Write only the difference: an unchanged library issues no write, so nothing re-emits and nothing is relinked.
            val oldById = cachedEntities.associateBy { it.id }
            val nextById = next.associateBy { it.id }
            // Rows gone or moved to another path go first, so a reused path can't hit the unique file_path index.
            val stale = cachedEntities.filter { nextById[it.id]?.filePath != it.filePath }.map { it.id }
            // The same files under another spelling. A library can also hold a file under two: both rows' data goes to the one that stays.
            val pathByKey = merged.associate { LibraryFilter.normalize(it.filePath) to it.filePath }
            val respelled = cached.mapNotNull { s ->
                pathByKey[LibraryFilter.normalize(s.filePath)]?.takeIf { it != s.filePath }?.let { s.filePath to it }
            }
            // Bringing two rows together can take the one that stays with it, so it is written in any case.
            val rewritten = respelled.mapTo(HashSet()) { it.second }
            val changed = next.filter { oldById[it.id] != it || it.filePath in rewritten }
            // Once written, whoever keeps song ids must hear of it: a cancelled caller can't stop in between.
            val idRemap = withContext(NonCancellable) {
                var before = emptyMap<Long, String>()
                db.useWriterConnection { c ->
                    c.immediateTransaction {
                        val relink = db.relinkDao()
                        // Everything stored for them follows (Android ignores letter case).
                        respelled.forEach { (old, new) -> relink.remapPath(old, new) }
                        // Read here, not before the scan: a file renamed meanwhile is already known at its new path.
                        before = relink.songPaths().associate { it.id to it.filePath }
                        stale.chunked(DB_CHUNK).forEach { songDao.deleteByIds(it) }
                        if (changed.isNotEmpty()) songDao.upsertAll(changed)
                        if (stale.isNotEmpty() || changed.isNotEmpty()) db.songShapeDao().deleteOrphans()
                        result.artistImages?.let { m -> replaceArtistImages(m) }
                        if (stale.isNotEmpty() || changed.isNotEmpty()) relink.relinkAll(before) // D-49, D-136
                    }
                }
                val now = SongRenumbering(next.map { SongPathRow(it.id, it.filePath) })
                val changes = now.changesSince(before)
                if (changes.isNotEmpty()) {
                    onRenumbered(changes)
                    _renumbered.emit(changes)
                }
                now.moves(before.keys, before)
            }
            showChangesNow()
            val duration = clock.nowMs() - start
            settings.setEnrichmentDone(false) // before the token: closed from here on, the next start goes on with the covers
            settings.recordSync(clock.nowMs(), duration)
            indexToken?.let { settings.recordIndexToken(it) }
            finish(Stage.Scanning)
            // Only MediaStore rows + one DB write block; everything slow runs after the songs are shown.
            // A replacement joins the cancelled pass first, so that pass's cleanup can't clear the new pass's progress.
            // The wait is non-cancellable, so a pass cancelled before it started still holds the chain until its
            // predecessor has cleaned up.
            startGainPass()
            startDurationPass()
            startTagPass()
            indexCueSheets(uri, merged)
            startEnrichment(path, uri, merged)
            SyncOutcome.Success(merged.size, duration, idRemap)
        } catch (c: CancellationException) { throw c } catch (t: Throwable) {
            SyncOutcome.Failed(t)
        }
    }

    private fun startGainPass() {
        val prev = rgJob?.also { it.cancel() }
        rgJob = scope.launch(start = CoroutineStart.ATOMIC) { withContext(NonCancellable) { prev?.join() }; fillReplayGain() }
    }

    private fun startDurationPass() {
        val prev = durationJob?.also { it.cancel() }
        durationJob = scope.launch(start = CoroutineStart.ATOMIC) { withContext(NonCancellable) { prev?.join() }; fillDurations() }
    }

    /**
     * CUE discovery (roadmap rank 46): only in a SAF tree picked with the folder picker, and only when the setting is
     * on. Replaces the stored tracks, writing nothing when they did not change. A failure never fails the sync.
     */
    private suspend fun indexCueSheets(treeUri: String?, songs: List<Song>) {
        val source = cueSource ?: return
        if (treeUri == null || !settings.cueScanEnabled()) return
        try {
            val rows = CueVirtualSongs.index(source.read(treeUri), songs)
            val dao = db.cueTrackDao()
            if (dao.getAll().toSet() != rows.toSet()) db.useWriterConnection { c -> c.immediateTransaction { dao.replaceAll(rows) } }
        } catch (c: CancellationException) { throw c } catch (_: Throwable) {}
    }

    /**
     * Partial scan: [scanned] plus every cached song it did not see (by path), so an unlistable subtree
     * cannot delete its songs. A retained song whose id a scanned song now owns (a MediaStore `_ID`
     * handed out later) is renumbered above every id in play; relinking by path carries its stats over.
     */
    private fun retainUnseen(cached: List<Song>, scanned: List<Song>): List<Song> {
        val seenPaths = scanned.mapTo(HashSet()) { LibraryFilter.normalize(it.filePath) }
        val usedIds = scanned.mapTo(HashSet()) { it.id }
        var nextId = maxOf(scanned.maxOfOrNull { it.id } ?: 0L, cached.maxOfOrNull { it.id } ?: 0L) + 1
        val retained = cached.filter { seenPaths.add(LibraryFilter.normalize(it.filePath)) }
            .map { if (usedIds.add(it.id)) it else it.copy(id = nextId++).also { s -> usedIds += s.id } }
        return scanned + retained
    }

    /** LIB-04 unchanged rule; changed rows carry seed colour by path. */
    private fun merge(cached: List<Song>, scanned: List<Song>, complete: Boolean): List<Song> {
        val byPath = cached.associateBy { it.filePath }
        val byKey = cached.associateBy { LibraryFilter.normalize(it.filePath) }
        return scanned.map { s ->
            val old = byPath[s.filePath] ?: byKey[LibraryFilter.normalize(s.filePath)] ?: return@map s
            val unchanged = sameFileTime(old.lastModifiedMs, s.lastModifiedMs) && old.fileSize == s.fileSize
            // Another cover is no other song: only the cover and the color taken from it are new.
            val newCover = s.artworkPath != null && s.artworkPath != old.artworkPath
            // An image next to the file is looked up in every complete scan; one of the cover cache only after it.
            val cover = s.artworkPath ?: old.artworkPath?.takeUnless { complete && ArtworkPolicy.isFolderArtName(it.substringAfterLast('/')) }
            // The day a song came stays: Android starts over when it rebuilds its index or an app replaces the file.
            val added = old.dateAddedMs ?: s.dateAddedMs
            // Android could not read the file at first, and now somebody could.
            val named = old.artist.isEmpty() && s.artist.isNotEmpty()
            if (unchanged) old.copy(id = s.id, filePath = s.filePath, albumId = s.albumId ?: old.albumId, dateAddedMs = added,
                title = if (named) s.title else old.title, artist = if (named) s.artist else old.artist, album = if (named) s.album else old.album,
                year = old.year ?: s.year, durationMs = if (old.durationMs <= 0) s.durationMs else old.durationMs,
                artworkPath = cover, seedColor = if (newCover) s.seedColor else old.seedColor.takeIf { cover == old.artworkPath },
                trackNumber = s.trackNumber ?: old.trackNumber, discNumber = s.discNumber ?: old.discNumber,
                albumArtist = s.albumArtist ?: old.albumArtist, isFavorite = false, favoriteDateMs = null)
            // The MediaStore scan doesn't read genre; keep the one already on the row until the tag pass has read the file.
            else s.copy(seedColor = s.seedColor ?: old.seedColor.takeIf { s.artworkPath == old.artworkPath }, genre = if (s.tagsRead) s.genre else s.genre ?: old.genre, dateAddedMs = added)
        }
    }

    /** Background: covers, lyrics flags, artist images (scanner.enrich), then the seed pass. */
    private fun startEnrichment(path: String?, uri: String?, songs: List<Song>) {
        val prev = enrichJob?.also { it.cancel() }
        // ATOMIC: even if cancelled before dispatch, the run still waits for its predecessor's cleanup, so the next
        // replacement can't slip past a run that is still stopping.
        enrichJob = scope.launch(start = CoroutineStart.ATOMIC) {
            // Let a cancelled run finish its cleanup first, so it can't clear the stages this run reports.
            withContext(NonCancellable) { prev?.join() }
            ensureActive() // a run cancelled while waiting never starts the scanner
            try {
                settings.setEnrichmentDone(false) // the run before may have finished after this scan had said so
                var coversThrough = true
                // Each part is written (and so shown) the moment it is ready, not after the slowest one.
                scanner.enrichIncremental(path, uri, songs, { stage, done, total -> report(stage, done, total) }) { part ->
                    applyPart(songs, part)
                    when (part) {
                        is EnrichmentPart.Artwork -> Unit // more batches may follow
                        is EnrichmentPart.ArtworkFinished -> { coversThrough = part.complete; finish(Stage.Artwork) }
                        is EnrichmentPart.Lyrics -> finish(Stage.Lyrics)
                        is EnrichmentPart.ArtistImages -> finish(Stage.ArtistImages)
                    }
                }
                if (coversThrough) {
                    // Still gone after a full pass: the song has no cover any more. Forget the path, or every start would look again.
                    lostCovers().chunked(DB_CHUNK).forEach { songDao.clearArtwork(it) }
                    settings.setEnrichmentDone(true)
                }
            } catch (c: CancellationException) { throw c } catch (_: Throwable) {
            } finally {
                finish(Stage.Indexing, Stage.Artwork, Stage.Lyrics, Stage.ArtistImages)
            }
            startSeedPass()
        }
    }

    private suspend fun applyPart(songs: List<Song>, part: EnrichmentPart) {
        when (part) {
            is EnrichmentPart.Artwork -> if (part.byAlbum.isNotEmpty()) db.useWriterConnection { c ->
                // The DAO skips rows that already hold the path, so repeats are free.
                c.immediateTransaction { part.byAlbum.forEach { (album, art) -> songDao.updateArtworkForAlbum(album, art) } }
            }
            is EnrichmentPart.Lyrics -> {
                // Read, id/path check and write share one transaction, so an id handed to another file by a
                // newer sync can't pick up this scan's flag.
                val scanned = songs.associate { it.id to it.filePath }
                db.useWriterConnection { c ->
                    c.immediateTransaction {
                        val current = songDao.getAll().filter { scanned[it.id] == it.filePath }
                        val gained = current.filter { it.filePath in part.withLyrics && !it.hasLyrics }.map { it.id }
                        val lost = current.filter { it.filePath !in part.withLyrics && it.hasLyrics }.map { it.id }
                        gained.chunked(DB_CHUNK).forEach { songDao.updateHasLyrics(it, true) }
                        lost.chunked(DB_CHUNK).forEach { songDao.updateHasLyrics(it, false) }
                    }
                }
            }
            is EnrichmentPart.ArtistImages -> replaceArtistImages(part.images)
            is EnrichmentPart.ArtworkFinished -> Unit
        }
    }

    /** Replaces the artist images only when they differ, so an unchanged scan doesn't re-emit the table. */
    private suspend fun replaceArtistImages(images: Map<String, String>) {
        val dao = db.artistImageDao()
        if (dao.getAll().associate { it.artistKey to it.path } == images) return
        dao.replaceAll(images.map { ArtistImageEntity(it.key, it.value) })
    }

    /** LIB-08: fan-out 4; IO failure stays unscanned. Written in batches so progress survives cancellation. */
    suspend fun fillReplayGain() = withContext(Dispatchers.IO) {
        val pending = songDao.getUnscannedGain().map { it.toModel() }
        if (pending.isEmpty()) return@withContext
        report(Stage.ReplayGain, 0, pending.size)
        try {
            val gate = Semaphore(4)
            for (batch in pending.chunked(RG_BATCH)) {
                val done = batch.map { s ->
                    async {
                        gate.withPermit {
                            val r = ReplayGainReader.tryRead { platform.openByteSource(s.filePath) }
                            advance(Stage.ReplayGain, pending.size)
                            if (r.failed) null else s.copy(replayGain = r.info, replayGainScanned = true)
                        }
                    }
                }.awaitAll().filterNotNull()
                // A failed batch write leaves those files unscanned (retried next sync) and must not kill the pass.
                try { updateReplayGain(done) } catch (c: CancellationException) { throw c } catch (_: Throwable) {}
            }
        } finally { finish(Stage.ReplayGain) }
    }

    /**
     * Exact MP3 lengths (MediaStore/ExoPlayer misread header-less VBR files). Runs once per file: merge keeps
     * the verified flag while path, size and mtime are unchanged. Only differences over 1 s are written.
     */
    suspend fun fillDurations() = withContext(Dispatchers.IO) {
        val pending = songDao.getUnverifiedMp3s()
        if (pending.isEmpty()) return@withContext
        report(Stage.Durations, 0, pending.size)
        try { fillDurations(pending) } finally { finish(Stage.Durations) }
    }

    private suspend fun fillDurations(pending: List<SongEntity>) = coroutineScope {
        val gate = Semaphore(2)
        // Batched writes: corrected lengths show up while the rest is still being measured.
        for (batch in pending.chunked(DURATION_BATCH)) {
            // song id → measured length; a failed measurement is absent, so that file stays eligible for a retry.
            val measured = batch.map { s ->
                async {
                    gate.withPermit {
                        val ms = runCatching {
                            val src = platform.openByteSource(s.filePath)
                            try { Mp3Duration.measureMs(src) } finally { (src as? AutoCloseable)?.close() }
                        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                        advance(Stage.Durations, pending.size)
                        ms?.let { s.id to it }
                    }
                }
            }.awaitAll().filterNotNull().toMap()
            val durationById = batch.associate { it.id to it.durationMs }
            val corrected = measured.filter { (id, ms) -> abs(ms - durationById.getValue(id)) > 1_000 }
            db.useWriterConnection { c ->
                c.immediateTransaction {
                    corrected.forEach { (id, ms) -> songDao.updateVerifiedDuration(id, ms) }
                    measured.keys.filter { it !in corrected }.chunked(DB_CHUNK).forEach { songDao.markDurationVerified(it) }
                }
            }
        }
    }

    private fun startTagPass() {
        val prev = tagJob?.also { it.cancel() }
        val gain = rgJob
        tagJob = scope.launch(start = CoroutineStart.ATOMIC) {
            withContext(NonCancellable) { prev?.join() }
            gain?.join() // both open every file: one after the other leaves the storage to the covers and the screen
            fillTags()
        }
    }

    /**
     * LIB-31: genre, bitrate and sample rate from the files themselves, once per file (`tags_read`). Written in batches,
     * so songs show up while the rest is still being read and a pass that is cut short goes on where it stopped.
     */
    private suspend fun fillTags() = withContext(Dispatchers.IO) {
        val pending = songDao.getUnreadTags()
        if (pending.isEmpty()) return@withContext
        report(Stage.Tags, 0, pending.size)
        try {
            val gate = Semaphore(2)
            for (batch in pending.chunked(TAG_BATCH)) {
                val read = arrayOfNulls<FileDetails>(batch.size)
                try {
                    coroutineScope {
                        batch.forEachIndexed { i, s ->
                            launch {
                                gate.withPermit {
                                    read[i] = runCatching { platform.readDetails(s.filePath) }
                                        .onFailure { if (it is CancellationException) throw it }.getOrNull()
                                    advance(Stage.Tags, pending.size)
                                }
                            }
                        }
                    }
                } finally {
                    // Also when a new sync cuts this pass short: the next one need not read these files again.
                    withContext(NonCancellable) { storeDetails(batch, read) }
                }
            }
        } finally { finish(Stage.Tags) }
    }

    private suspend fun storeDetails(songs: List<SongEntity>, details: Array<FileDetails?>) {
        if (details.all { it == null }) return
        db.useWriterConnection { c ->
            c.immediateTransaction {
                songs.forEachIndexed { i, s ->
                    val d = details[i] ?: return@forEachIndexed
                    songDao.writeFileDetails(
                        s.id, s.filePath, s.fileSize, s.lastModifiedMs, genre = if (d.known) d.genre else s.genre,
                        bitrate = d.bitrate ?: s.bitrate, sampleRate = d.sampleRate ?: s.sampleRate,
                    )
                }
            }
        }
    }

    /** LIB-22: background seed pass, 3 s after load, 100 ms between images, one batch write. */
    fun startSeedPass() {
        seedJob?.cancel()
        seedJob = scope.launch {
            delay(seedStartDelayMs)
            val colorless = settings.colorlessPaths()
            val todo = songDao.getWithoutSeedColor().filter { it.artworkPath !in colorless }
            val byArt = todo.groupBy { it.artworkPath!! }
            // song id → (colour, artwork it was computed from)
            val found = mutableMapOf<Long, Pair<Int, String>>(); val failed = mutableSetOf<String>()
            // Colours are written every [SEED_BATCH] images (also when cancelled), so the UI tints as they are found.
            // Entries leave the buffer only once their transaction has committed, so a cancelled flush loses nothing,
            // and a colour is applied only while the row still has the artwork it was computed from.
            suspend fun flush() {
                if (found.isEmpty()) return
                val batch = found.toMap()
                db.useWriterConnection { t -> t.immediateTransaction { batch.forEach { (id, v) -> songDao.updateSeedColorFor(id, v.first, v.second) } } }
                batch.keys.forEach { found.remove(it) }
            }
            try {
                var i = 0
                if (byArt.isNotEmpty()) report(Stage.Colors, 0, byArt.size) // no images: no stage (0 would read as "unknown size")
                for ((art, rows) in byArt) {
                    val c = runCatching { platform.extractSeedColor(art) }
                        .onFailure { if (it is CancellationException) throw it } // a cancelled pass isn't a failed image
                        .getOrNull()
                    if (c == null) failed += art else rows.forEach { found[it.id] = c to art }
                    report(Stage.Colors, ++i, byArt.size)
                    if (i % SEED_BATCH == 0) flush()
                    delay(seedItemDelayMs)
                }
            } finally {
                finish(Stage.Colors)
                withContext(NonCancellable) { flush(); if (failed.isNotEmpty()) settings.addColorless(failed) }
            }
        }
    }

    /** LIB-21 sync reminder. */
    suspend fun shouldShowSyncReminder(): Boolean {
        val last = settings.lastSyncMs() ?: return false
        val now = clock.nowMs()
        return songDao.count() > 0 && last < now - REMINDER_MS && now >= settings.postponeUntilMs()
    }

    suspend fun postponeSyncReminder() = settings.setPostponeUntil(clock.nowMs() + REMINDER_MS)

    override suspend fun updateArtwork(artworkBySongId: Map<Long, String?>) {
        if (artworkBySongId.isEmpty()) return
        db.useWriterConnection { c ->
            c.immediateTransaction {
                val rows = artworkBySongId.keys.chunked(DB_CHUNK).flatMap { songDao.getByIds(it) }
                songDao.upsertAll(rows.map { it.copy(artworkPath = artworkBySongId[it.id]) })
            }
        }
        showChangesNow()
    }

    override suspend fun updateTags(songId: Long, edit: TagEdit) {
        val e = edit.normalized()
        // Missing tags are stored empty (D8); the UI shows the localized "unknown" label.
        // Under the sync mutex so an in-flight sync can't overwrite this row with metadata read before the edit.
        syncMutex.withLock { songDao.updateTags(
            id = songId, title = e.title, artist = e.artist,
            album = e.album, albumArtist = e.albumArtist.ifEmpty { null },
            genre = e.genre.ifEmpty { null }, year = e.yearOrNull(), track = e.trackOrNull(), disc = e.discOrNull(),
        ) }
        showChangesNow()
    }

    override suspend fun updateSeedColor(songId: Long, seedColor: Int?) {
        songDao.updateSeedColor(songId, seedColor)
        showChangesNow()
    }

    override suspend fun updateReplayGain(songs: List<Song>) {
        if (songs.isEmpty()) return
        // Column-only UPDATEs by id: a batch touches just its own rows (ids no longer in the library are no-ops).
        db.useWriterConnection { c ->
            c.immediateTransaction {
                songs.forEach { s ->
                    val r = s.toEntity()
                    songDao.updateReplayGain(r.id, r.filePath, r.rgTrackGain, r.rgAlbumGain, r.rgTrackPeak, r.rgAlbumPeak, r.rgScanned)
                }
            }
        }
    }

    override suspend fun clearAll() {
        songDao.clearAll(); db.artistImageDao().clearAll(); db.cueTrackDao().clearAll(); db.songShapeDao().clearAll()
        showChangesNow()
    }

    companion object {
        const val PROGRESS_THROTTLE_MS = 150L
        private const val DB_CHUNK = 500
        private const val RG_BATCH = 200
        private const val DURATION_BATCH = 50
        private const val TAG_BATCH = 500
        /** Half a second per 1,000 songs, at most 10 s: nothing to notice in a small library, a fraction of the work in a large one. */
        private const val MAX_RELOAD_PAUSE_MS = 10_000L
        private fun reloadPauseMs(songs: Int) = (songs / 2L).coerceAtMost(MAX_RELOAD_PAUSE_MS)
        private const val SEED_BATCH = 20
        const val REMINDER_MS = 30L * 24 * 60 * 60 * 1000
    }
}

/**
 * Every song that is the same as in the list before stays the same object. What it has worked out (its sort texts) is
 * kept, and lists are compared, and rows of a screen skipped, without looking into the songs.
 */
private fun Flow<List<Song>>.keepingSongs(): Flow<List<Song>> = flow {
    var before = emptyList<Song>()
    collect { songs ->
        val old = before
        var byId: Map<Long, Song>? = null
        before = songs.mapIndexed { i, song ->
            // Mostly the order is the old one; look by id only once it is not.
            val was = old.getOrNull(i)?.takeIf { it.id == song.id } ?: (byId ?: old.associateBy { it.id }.also { byId = it })[song.id]
            if (was == song) was else song
        }
        emit(before)
    }
}
