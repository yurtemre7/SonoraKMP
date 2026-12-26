package de.yurtemre.sonora.shared.scan

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import de.yurtemre.sonora.shared.library.LibraryFilter
import de.yurtemre.sonora.shared.library.TrackNumbers
import de.yurtemre.sonora.shared.library.sameFileTime
import de.yurtemre.sonora.shared.repo.api.NoMusicAccessException
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import de.yurtemre.sonora.shared.repo.api.BackgroundWork
import de.yurtemre.sonora.shared.repo.api.EnrichmentPart
import de.yurtemre.sonora.shared.repo.api.LibraryScanner
import de.yurtemre.sonora.shared.repo.api.ScanEnrichment
import de.yurtemre.sonora.shared.repo.api.ScanResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * P3-12 Android [LibraryScanner] (LIB-03..07, LIB-24; audit/data §2.2–2.7).
 *
 * MediaStore first; directory scan when MediaStore is empty or fails for the folder, and merged in for files
 * MediaStore does not list. One
 * [TreeSidecarIndex] per scan (when a tree URI is persisted) feeds `hasLyrics` for every song and
 * SAF-only artist images. Returns null (= repository keeps the cache) on missing folder or any failure;
 * a partly listable folder returns a result with `complete = false` (repository keeps unseen songs).
 * The unchanged rule (LIB-04) is applied by the repository; this class only produces its inputs
 * (`filePath`, `lastModifiedMs`, `fileSize`, `artworkPath`).
 */
class AndroidLibraryScanner(
    private val context: Context,
    private val resolver: ContentResolver = context.contentResolver,
    private val filesDir: File = context.filesDir,
    private val fetchedLyricsStore: FetchedLyricsStore = FetchedLyricsStore(File(filesDir, LyricsFiles.FETCHED_DIR)),
    private val hiddenLyricsStore: HiddenLyricsStore = HiddenLyricsStore(File(filesDir, LyricsFiles.HIDDEN)),
    private val lyricsFlags: LyricsFlagCache = LyricsFlagCache(File(filesDir, LyricsFiles.FLAGS)),
) : LibraryScanner {

    private val mediaStore = MediaStoreScanner(resolver)
    private val artworkCache = ArtworkCache(context)
    private val directoryScanner = DirectoryScanner(context, fetchedLyricsStore, hiddenLyricsStore, lyricsFlags)
    private val artistImageDir: File get() = File(filesDir, "artist_images").apply { mkdirs() }

    private val _backgroundArt = MutableSharedFlow<Map<Long, String>>(extraBufferCapacity = 8)

    /** LIB-05 warm mode (FIX D-20): albumId → art path found after [scan] returned; repository patches rows. */
    val backgroundArt: SharedFlow<Map<Long, String>> = _backgroundArt.asSharedFlow()

    /** See [ArtworkCache.isLost]. */
    fun isLostCover(path: String): Boolean = artworkCache.isLost(path)

    override suspend fun scan(folderPath: String?, folderUri: String?, cached: List<Song>): ScanResult? =
        scan(folderPath, folderUri, cached, LibraryFilter.None)

    override suspend fun scan(folderPath: String?, folderUri: String?, cached: List<Song>, filter: LibraryFilter): ScanResult? =
        withContext(Dispatchers.IO) {
            try {
                scanInternal(folderPath?.takeIf { it.isNotBlank() }, folderUri?.takeIf { it.isNotBlank() }, cached, filter)
            } finally {
                currentCoroutineContext().ensureActive() // a cancelled scan is no missing folder
            }
        }

    /**
     * The SAF tree is walked at most once per sync (one IPC query per directory): [scan] lists it for the unindexed-file
     * merge and parks the listing here, [enrich] takes it for the sidecar index. Cleared at the start of every scan.
     */
    @Volatile private var treeCache: Pair<String, List<TreeFile>>? = null

    /** The pruned tree listing plus whether it is complete; null only when there is no tree. */
    private fun sharedTreeFiles(treeUri: Uri?, filter: LibraryFilter): Pair<List<TreeFile>, Boolean>? {
        if (treeUri == null) return null
        val key = treeUri.toString()
        treeCache?.takeIf { it.first == key }?.let { return it.second to true }
        val files = ArrayList<TreeFile>()
        // Pruned like the directory walk: excluded/junk/`.nomedia` subtrees cost no IPC queries. The cached
        // listing also feeds enrichment's sidecar index, which only serves songs that survived the filter,
        // so nothing it needs is pruned away.
        val complete = TreeWalker.walk(resolver, treeUri, DirectoryScanner.walkPrune(filter), filter.honourNomedia) { files += it }
        // A partial listing is good enough for this scan's merge but must not stand in for the sidecar index:
        // enrichment walks again instead, so a transient provider error can't drop SAF-only lyrics. The
        // incompleteness itself travels with the scan result, so unseen songs are kept, not deleted.
        if (complete) treeCache = key to files
        return files to complete
    }

    private fun takeTreeFiles(treeUri: Uri?): List<TreeFile>? {
        val c = treeCache ?: return null
        if (treeUri == null || c.first != treeUri.toString()) return null
        treeCache = null
        return c.second
    }

    private suspend fun scanInternal(folderPath: String?, folderUri: String?, cached: List<Song>, filter: LibraryFilter): ScanResult? {
        treeCache = null
        // The blocking directory scan polls this between file parses, so cancelling the sync stops it promptly.
        val job = currentCoroutineContext()[Job]
        val scanActive = { job?.isActive != false }
        val treeUri: Uri? = folderUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val root = folderPath ?: treeUri?.let { TreeUriPaths.treeUriToPath(it) }
        // Missing/unmounted folder → keep cache (LIB-04). A readable SAF tree counts as present.
        if (root != null && !File(root).isDirectory && treeUri == null) return null
        // Without access everything looks empty. That is no reason to empty the library.
        if (treeUri == null && !canReadMusic()) throw NoMusicAccessException()

        // Blocking path = MediaStore query + row mapping only; the SAF index, lyrics, covers and artist
        // images are resolved in [enrich] after the songs are persisted.
        // MediaStore is an index, not the truth: a file manager (or any app that deletes files directly) leaves rows
        // behind until MediaStore prunes them lazily, a few at a time. Trusting those rows kept deleted songs in the
        // library across rescans, shrinking slowly and never reaching zero. Only files that still exist count.
        // Neither is what it says about them: after a change by another app it can lag behind, so size and time are
        // compared with the file, and a file that differs is read here (see [refresh]).
        val outdated = HashSet<String>()
        val existing = mediaStore.query(root)?.filter { row ->
            val file = File(row.filePath)
            val modified = file.lastModified()
            when {
                modified == 0L -> file.exists() // no time known, or no file
                else -> true.also { if (modified / 1000 != row.lastModifiedMs / 1000 || file.length() != row.fileSize) outdated += row.filePath }
            }
        }?.let(::oneRowPerFile)
        // Exclusions (folders, short tracks, `.nomedia`) drop rows here; the repository then deletes them from the
        // library while their stats rows stay (relinked by path if the folder is included again).
        val rows = existing?.let { all ->
            val noMedia = if (filter.honourNomedia) noMediaDirsOf(all.map { it.filePath }, root) else emptySet()
            val check = filter.prepare(noMedia, root)
            // What the index says about the length of a changed file is old: [refresh] looks at it again.
            all.filter { check.accepts(it.filePath, if (it.filePath in outdated) 0 else it.durationMs) }
        }

        if (!rows.isNullOrEmpty()) {
            val indexed = refresh(readBlank(fromMediaStore(rows, cached), outdated, cached, filter), root, outdated, cached, filter, scanActive) ?: return null
            // The walk must not read again what the index has and a rule leaves out.
            val known = existing.mapTo(HashSet()) { DirectoryScanner.pathKey(it.filePath) }
            return if (root == null) indexed else mergeUnindexed(indexed, known, root, treeUri, cached, filter, scanActive)
        }

        if (root == null) {
            // No folder and MediaStore empty: keep cached songs whose file still exists (audit §2.2 step 4).
            val alive = cached.filter { File(it.filePath).exists() }
            val noMedia = if (filter.honourNomedia) noMediaDirsOf(alive.map { it.filePath }, null) else emptySet()
            return ScanResult(filter.apply(alive, noMedia), null)
        }

        val minNextId = maxOf(
            rows.orEmpty().maxOfOrNull { it.id } ?: 0L,
            cached.maxOfOrNull { it.id } ?: 0L,
        ) + 1
        // A failed shared walk leaves treeFiles null: the directory scanner then walks the tree itself.
        val shared = runCatching { sharedTreeFiles(treeUri, filter) }.getOrNull()
        val dir = directoryScanner.scan(root, treeUri, cached, minNextId,
            treeFiles = shared?.first, treeFilesComplete = shared?.second ?: true, filter = filter, isActive = scanActive) ?: return null
        // The folder picker's permission does not help when it was withdrawn or its storage is not there.
        if (dir.songs.isEmpty() && !dir.complete) {
            if (!File(root).isDirectory) return null
            if (!canReadMusic()) throw NoMusicAccessException()
        }
        return ScanResult(dir.songs, null, complete = dir.complete)
    }

    private fun canReadMusic(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)) return true
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    /** After a file was renamed in letter case only, the index can have it under both spellings: the newer row counts. */
    private fun oneRowPerFile(rows: List<MediaStoreRow>): List<MediaStoreRow> {
        val newest = HashMap<String, Long>(rows.size * 2)
        rows.forEach { r -> newest.merge(DirectoryScanner.pathKey(r.filePath), r.id, ::maxOf) }
        return if (newest.size == rows.size) rows else rows.filter { newest[DirectoryScanner.pathKey(it.filePath)] == it.id }
    }

    /** Files of [readBlank], as they were when read since the app started: one without tags would come up in every scan. */
    private val blankRead = HashSet<String>()

    /** Songs Android's index has no artist or no length for, though its size and time are right: it could not read them. */
    private suspend fun readBlank(indexed: ScanResult, outdated: Set<String>, cached: List<Song>, filter: LibraryFilter): ScanResult {
        val known = cached.filter { it.artist.isNotEmpty() && it.durationMs > 0 }.associateBy { it.filePath }
        return indexed.copy(songs = indexed.songs.map { s ->
            if (s.artist.isNotEmpty() && s.durationMs > 0 || s.filePath in outdated) return@map s
            // Read before, and still the same file: the library has what it says.
            if (known[s.filePath]?.let { it.fileSize == s.fileSize && sameFileTime(it.lastModifiedMs, s.lastModifiedMs) } == true) return@map s
            if (!blankRead.add("${s.filePath}:${s.lastModifiedMs}:${s.fileSize}")) return@map s
            currentCoroutineContext().ensureActive()
            val tags = runCatching { TagReader.read(File(s.filePath), withPicture = false) }.getOrNull() ?: return@map s
            val duration = if (s.durationMs > 0) s.durationMs else tags.durationMs ?: 0L
            val artist = (tags.artist ?: tags.albumArtist)?.trim().orEmpty()
            if (s.artist.isNotEmpty()) s.copy(durationMs = duration)
            else s.copy(
                title = tags.title ?: s.title, artist = artist, album = tags.album ?: s.album, albumArtist = tags.albumArtist?.trim()?.ifEmpty { null },
                trackNumber = tags.trackNumber ?: s.trackNumber, discNumber = tags.discNumber ?: s.discNumber, year = tags.year ?: s.year, durationMs = duration,
            )
        }.filterNot { filter.tooShort(it.durationMs) })
    }

    /**
     * Songs whose file changed after Android looked at it ([outdated]) get what the file says; the id stays Android's.
     * Android is asked to look again, so its index catches up. Null = cancelled.
     */
    private fun refresh(indexed: ScanResult, root: String?, outdated: Set<String>, cached: List<Song>, filter: LibraryFilter, isActive: () -> Boolean): ScanResult? {
        val songs = indexed.songs.filter { it.filePath in outdated }
        if (songs.isEmpty()) return indexed
        val files = songs.map { s -> File(s.filePath).let { TreeFile(s.filePath, null, it.lastModified(), it.length()) } }
        val read = directoryScanner.scan(root ?: "/", null, cached, minNextId = (songs + cached).maxOf { it.id } + 1, treeFiles = files, isActive = isActive)
            ?.songs?.associateBy { it.filePath } ?: return null
        runCatching { MediaScannerConnection.scanFile(context, songs.map { it.filePath }.toTypedArray(), null, null) }
        return indexed.copy(songs = indexed.songs.mapNotNull { s ->
            val now = read[s.filePath] ?: return@mapNotNull s
            // Another album: Android's album id, and the cover that goes with it, belong to the old one.
            val sameAlbum = now.album == s.album
            val song = now.copy(
                id = s.id, durationMs = now.durationMs.takeIf { it > 0 } ?: s.durationMs, dateAddedMs = s.dateAddedMs,
                albumId = s.albumId.takeIf { sameAlbum }, artworkPath = if (sameAlbum) s.artworkPath else now.artworkPath,
                hasLyrics = s.hasLyrics, // the lyrics pass looks at the files next to it, this read did not
            )
            song.takeUnless { filter.tooShort(it.durationMs) }
        })
    }

    /**
     * MediaStore can list only part of a folder (files copied in without a media scan, `.nomedia` trees, SD cards).
     * Walk the chosen folder too and add the audio files MediaStore does not list, so a partly indexed folder still
     * shows every song. Files MediaStore knows are skipped (not parsed). If the walk fails, the MediaStore result
     * stands unchanged.
     */
    private fun mergeUnindexed(indexed: ScanResult, known: Set<String>, root: String, treeUri: Uri?, cached: List<Song>, filter: LibraryFilter, isActive: () -> Boolean): ScanResult {
        val minNextId = maxOf(indexed.songs.maxOfOrNull { it.id } ?: 0L, cached.maxOfOrNull { it.id } ?: 0L) + 1
        val dir = runCatching {
            val shared = sharedTreeFiles(treeUri, filter)
            directoryScanner.scan(root, treeUri, cached, minNextId, skipPaths = known,
                treeFiles = shared?.first, treeFilesComplete = shared?.second ?: true, filter = filter, isActive = isActive)
        }.getOrNull()
            // The walk failed outright: the MediaStore result stands, but cached unindexed songs it does
            // not list are unseen, not deleted — mark the result partial so the repository keeps them.
            ?: return indexed.copy(complete = false)
        val extra = dir.songs.filter { DirectoryScanner.pathKey(it.filePath) !in known }
        if (extra.isEmpty()) return indexed.copy(complete = dir.complete)
        // A cached directory-scan id can equal a MediaStore _ID handed out later: never share an id. Replacements
        // start above every id in play and are reserved as they are assigned.
        val used = indexed.songs.mapTo(HashSet()) { it.id }
        var nextId = maxOf(used.maxOrNull() ?: 0L, extra.maxOf { it.id }) + 1
        val merged = extra.map { s ->
            if (used.add(s.id)) s else s.copy(id = nextId++).let { moveEmbeddedArt(s, it) }.also { used += it.id }
        }
        return ScanResult(indexed.songs + merged, indexed.artistImages, complete = dir.complete)
    }

    /**
     * Directories holding a `.nomedia` file among the folders of [paths] and their parents (below [root] when given:
     * the library folder itself counts as chosen). One `exists()` per distinct directory.
     */
    private fun noMediaDirsOf(paths: Collection<String>, root: String?): Set<String> {
        val rootKey = root?.let(LibraryFilter::normalize)
        val seen = HashMap<String, Boolean>()
        for (p in paths) {
            var dir = p.substringBeforeLast('/', "")
            while (dir.isNotEmpty() && dir != "/") {
                if (rootKey != null) {
                    val k = LibraryFilter.normalize(dir)
                    if (k == rootKey || !k.startsWith("$rootKey/")) break
                }
                if (seen.containsKey(dir)) break // this directory and its parents were checked already
                seen[dir] = File(dir, DirectoryScanner.NOMEDIA).exists()
                dir = dir.substringBeforeLast('/', "")
            }
        }
        return seen.filterValues { it }.keys
    }

    /** Carry embedded art over when the id changes (a shared stamp-keyed cover keeps its path) so prune keeps it. */
    private fun moveEmbeddedArt(old: Song, new: Song): Song {
        val from = old.artworkPath ?: return new
        if (File(from).parentFile != directoryScanner.artStore.dir) return new
        return new.copy(artworkPath = directoryScanner.artStore.reassign(from, old.id, new.id))
    }

    /** Background half of a scan (see [LibraryScanner.enrich]): no per-song work blocks the UI result. */
    override suspend fun enrich(folderPath: String?, folderUri: String?, songs: List<Song>): ScanEnrichment? =
        enrich(folderPath, folderUri, songs) { _, _, _ -> }

    override suspend fun enrich(
        folderPath: String?,
        folderUri: String?,
        songs: List<Song>,
        onProgress: (BackgroundWork.Stage, Int, Int) -> Unit,
    ): ScanEnrichment? {
        val art = HashMap<Long, String>()
        var lyrics: Set<String> = emptySet()
        var images: Map<String, String> = emptyMap()
        enrichIncremental(folderPath, folderUri, songs, onProgress) { part ->
            when (part) {
                is EnrichmentPart.Artwork -> art += part.byAlbum
                is EnrichmentPart.Lyrics -> lyrics = part.withLyrics
                is EnrichmentPart.ArtistImages -> images = part.images
                is EnrichmentPart.ArtworkFinished -> Unit
            }
        }
        return ScanEnrichment(art, lyrics, images)
    }

    /**
     * Each part is delivered as soon as it exists: MediaStore covers in small batches (they need no index),
     * then lyrics, folder covers and artist images once the sidecar index is ready. The index is built
     * concurrently with the cover extraction.
     */
    override suspend fun enrichIncremental(
        folderPath: String?,
        folderUri: String?,
        songs: List<Song>,
        onProgress: (BackgroundWork.Stage, Int, Int) -> Unit,
        onPart: suspend (EnrichmentPart) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val treeUri: Uri? = folderUri?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val root = folderPath?.takeIf { it.isNotBlank() } ?: treeUri?.let { TreeUriPaths.treeUriToPath(it) }
        coroutineScope {
            val indexJob = async {
                // Reuses the listing the scan already walked; walks only if the scan didn't need the tree.
                onProgress(BackgroundWork.Stage.Indexing, 0, 0)
                val files = takeTreeFiles(treeUri)
                val built = if (files != null) TreeSidecarIndex.build(files) else TreeSidecarIndex.build(resolver, treeUri)
                onProgress(BackgroundWork.Stage.Indexing, 1, 1) // closes the indeterminate stage
                built
            }
            // After the commit (enrichment only starts then): the referenced paths come from the committed rows.
            runCatching { directoryScanner.artStore.prune(songs.mapNotNullTo(HashSet()) { it.artworkPath }) }
            var inTime = true
            val albumSongs = songs.filter { (it.albumId ?: 0) > 0 }.groupBy { it.albumId!! }
            if (albumSongs.isNotEmpty()) {
                val folderImages = HashMap<String, String>() // one look per folder, however many albums it holds
                val sources = albumSongs.mapValues { (_, s) ->
                    ensureActive()
                    val (here, away) = s.partition { File(it.filePath).exists() }
                    ArtworkCache.source((here + away).map { it.filePath to it.id }, folderImages)
                }
                // Albums with a cached cover already carry it from the scan; only the rest need an extraction.
                // An album whose storage is not there (SD card out) waits: looked at now, it would be marked as having no cover.
                val todo = albumSongs.keys.filter { artworkCache.needsExtraction(it, sources.getValue(it)) && File(sources.getValue(it).filePath).exists() }
                var done = 0
                // One budget for the whole pass (as before), checked between batches: a running batch is never
                // cancelled, so every cover it finished is still persisted before the pass moves on.
                val deadline = System.nanoTime() + ArtworkCache.COLD_TIMEOUT_MS * 1_000_000L
                for (chunk in todo.chunked(ART_BATCH)) {
                    if (System.nanoTime() > deadline) { inTime = false; break }
                    val base = done
                    val found = artworkCache.extractAll(chunk, sources) { d, _ -> onProgress(BackgroundWork.Stage.Artwork, base + d, todo.size) }
                    done += chunk.size
                    if (found.isNotEmpty()) onPart(EnrichmentPart.Artwork(found))
                }
                runCatching { artworkCache.prune(albumSongs.keys) }
            }
            onPart(EnrichmentPart.ArtworkFinished(complete = inTime)) // ends the Artwork stage whether the loop completed or ran out of time
            val index = indexJob.await()
            onPart(EnrichmentPart.Lyrics(lyricsFlags(songs, index) { d, t -> onProgress(BackgroundWork.Stage.Lyrics, d, t) }))
            val covers = folderCovers(albumSongs, songs, root, index)
            if (covers.isNotEmpty()) onPart(EnrichmentPart.Artwork(covers))
            onPart(EnrichmentPart.ArtistImages(artistImages(songs, root, index) { d, t -> onProgress(BackgroundWork.Stage.ArtistImages, d, t) }))
        }
    }

    /**
     * The paths of [songs] whose `has_lyrics` should be true, decided like [LyricsResolver.load] (see [LyricsFlagPass]):
     * placeholder sidecars and hidden songs do not count, embedded lyrics do. Incremental: a sidecar is parsed only when
     * it is new or changed since the last pass, embedded lyrics come from the cache (filled by the directory scan, or
     * when a MediaStore song's lyrics were first shown); unchanged songs cost one folder listing per folder. The first
     * pass after an update reads every sidecar once. Cancellable (a newer sync replaces this one): checked every
     * [CANCEL_CHECK_EVERY] songs, and the facts gathered so far are stored either way, so a cut-short pass is not lost.
     */
    private suspend fun lyricsFlags(songs: List<Song>, index: TreeSidecarIndex, onProgress: (Int, Int) -> Unit): Set<String> {
        val pass = LyricsFlagPass(fetchedLyricsStore::has, hiddenLyricsStore.all(), lyricsFlags.read(), LyricsFlagPass.reader { resolver })
        val lookup = SidecarLookup(index)
        val out = HashSet<String>()
        try {
            songs.forEachIndexed { i, s ->
                if (i % CANCEL_CHECK_EVERY == 0) currentCoroutineContext().ensureActive()
                val has = runCatching {
                    pass.flag(s.filePath, s.lastModifiedMs ?: 0L, s.fileSize ?: 0L, lookup.find(s.filePath))
                }.getOrDefault(s.hasLyrics)
                if (has) out += s.filePath
                onProgress(i + 1, songs.size)
            }
        } finally {
            runCatching { lyricsFlags.commit(pass.facts, songs.mapTo(HashSet()) { it.filePath }, pass.cached) }
        }
        return out
    }

    /**
     * Albums MediaStore has no art for (e.g. Opus without an embedded picture) take a folder image (any
     * [ArtworkPolicy.isFolderArtName], best by [ArtworkPolicy.pickFolderArt]) by the same rule as the directory scan
     * ([ArtworkPolicy.folderArtFor]): the album folder's own image, else the artist folder's when the album folder has
     * none and the artist folder holds no songs itself. The image is copied into the album-art cache, so later syncs
     * pick it up as cached art. Albums that already have art are skipped. One folder listing per folder looked at.
     */
    private fun folderCovers(albumSongs: Map<Long, List<Song>>, songs: List<Song>, root: String?, index: TreeSidecarIndex): Map<Long, String> {
        // Tree (SAF) images by folder, for files java.io.File cannot see.
        val treeImages = HashMap<String, MutableMap<String, Uri>>()
        for ((path, uri) in index.artistImageCandidates()) {
            val name = path.substringAfterLast('/')
            if (ArtworkPolicy.isFolderArtName(name)) treeImages.getOrPut(path.substringBeforeLast('/', "")) { HashMap() }[name] = uri
        }
        val songDirs by lazy { songs.mapTo(HashSet()) { it.filePath.substringBeforeLast('/', "") } }
        val artIn = HashMap<String, String?>()
        fun bestIn(dir: String): String? = artIn.getOrPut(dir) {
            val listed = runCatching { File(dir).list()?.asList() }.getOrNull().orEmpty()
            ArtworkPolicy.pickFolderArt(listed + treeImages[dir]?.keys.orEmpty())?.let { "$dir/$it" }
        }
        val out = HashMap<Long, String>()
        for ((albumId, list) in albumSongs) {
            if (artworkCache.cachedPath(albumId) != null) continue
            val candidate = list.asSequence().map { it.filePath.substringBeforeLast('/', "") }.distinct()
                .firstNotNullOfOrNull { dir -> ArtworkPolicy.folderArtFor(dir, root, ::bestIn) { it in songDirs } } ?: continue
            runCatching {
                val file = File(candidate)
                val treeUri = treeImages[candidate.substringBeforeLast('/', "")]?.get(candidate.substringAfterLast('/'))
                val path = artworkCache.write(albumId) { tmp ->
                    val input = if (file.canRead() || treeUri == null) file.inputStream() else resolver.openInputStream(treeUri)
                    input?.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                    tmp.length() > 0
                }
                if (path != null) out[albumId] = path
            }
        }
        return out
    }

    private fun fromMediaStore(rows: List<MediaStoreRow>, cached: List<Song>): ScanResult {
        // Only already-cached covers (cheap File checks); missing ones are extracted in [enrich].
        val art = rows.map { it.albumId }.filter { it > 0 }.distinct()
            .mapNotNull { id -> artworkCache.cachedPath(id)?.let { id to it } }.toMap()

        val cachedByPath = cached.associateBy { it.filePath }
        val songs = rows.map { r ->
            val (disc, track) = TrackNumbers.split(r.trackNumber)
            Song(
                id = r.id,
                title = r.title.trim().ifEmpty { File(r.filePath).nameWithoutExtension },
                artist = r.artist.trim(),
                album = r.album.trim(),
                durationMs = r.durationMs,
                filePath = r.filePath,
                artworkPath = art[r.albumId],
                format = r.filePath.substringAfterLast('/').substringAfterLast('.', "").lowercase().ifEmpty { null },
                lastModifiedMs = r.lastModifiedMs,
                fileSize = r.fileSize,
                hasLyrics = cachedByPath[r.filePath]?.hasLyrics ?: false,
                dateAddedMs = r.dateAddedMs.takeIf { it > 0 } ?: r.lastModifiedMs,
                // TRACK is disc×1000+track; genre/bitrate/sampleRate stay null: the repository reads them from the files afterwards (LIB-31).
                trackNumber = track,
                discNumber = disc,
                albumArtist = r.albumArtist ?: albumArtistFromTag(r, cachedByPath),
                year = r.year.takeIf { it > 0 },
                albumId = r.albumId.takeIf { it > 0 },
                replayGainScanned = false,
            )
        }
        return ScanResult(songs, null)
    }

    /**
     * API < 30 has no public ALBUM_ARTIST column: read the tag (no picture) only for new/changed files;
     * unchanged files keep the cached value.
     */
    private fun albumArtistFromTag(r: MediaStoreRow, cachedByPath: Map<String, Song>): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return null
        val old = cachedByPath[r.filePath]
        if (old != null && old.lastModifiedMs == r.lastModifiedMs && old.fileSize == r.fileSize) return old.albumArtist
        return runCatching { TagReader.read(File(r.filePath), withPicture = false).albumArtist }.getOrNull()
    }

    /** LIB-07; index-only (SAF) matches are copied into `filesDir/artist_images` so they are File-readable. */
    private fun artistImages(
        songs: List<Song>,
        root: String?,
        index: TreeSidecarIndex,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Map<String, String> {
        val scanner = ArtistImageScanner(root, index)
        songs.forEachIndexed { i, s ->
            runCatching { scanner.addSong(s.filePath, s.artist) }
            onProgress(i + 1, songs.size)
        }
        val out = LinkedHashMap<String, String>()
        for ((artist, path) in scanner.images) {
            val f = File(path)
            if (f.canRead()) { out[artist] = path; continue }
            val uri = index.imageUriFor(path) ?: continue
            copyImage(path, uri)?.let { out[artist] = it }
        }
        return out
    }

    private fun copyImage(path: String, uri: Uri): String? = try {
        val ext = path.substringAfterLast('.', "jpg").lowercase()
        val target = File(artistImageDir, "${sha1(path)}.$ext")
        if (!(target.isFile && target.length() > 0)) {
            val tmp = File(target.path + ".tmp")
            resolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                ?: throw IllegalStateException("no stream")
            if (tmp.length() == 0L || !tmp.renameTo(target)) { tmp.delete(); null } else target.absolutePath
        } else target.absolutePath
    } catch (e: Exception) { null }

    private companion object {
        /** Albums extracted per DB write, so covers appear in the UI while the rest is still being extracted. */
        const val ART_BATCH = 32

        /** Songs between two cancellation checks of the lyrics pass. */
        const val CANCEL_CHECK_EVERY = 50
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
