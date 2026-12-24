package de.yurtemre.sonora.shared.scan

import android.content.Context
import android.net.Uri
import android.os.Build
import de.yurtemre.sonora.shared.devicesync.SyncPaths
import de.yurtemre.sonora.shared.library.LibraryFilter
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.lyrics.LyricsQuality
import de.yurtemre.sonora.shared.lyrics.SidecarNames
import de.yurtemre.sonora.shared.model.Song
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * Result of a directory scan (LIB-06). [songs] keep cached entries for unchanged files.
 * [complete] is false when part of the tree could not be listed (a SAF provider error, an unreadable
 * subfolder): [songs] is then a lower bound, and songs the scan did not see must not be deleted as stale.
 */
data class DirectoryScanResult(val songs: List<Song>, val reparsedCount: Int, val complete: Boolean = true)

/**
 * LIB-06 directory scan fallback (audit/data §2.4). Walks the persisted SAF tree (DocumentsContract child
 * queries) when [treeUri] is given, else / additionally `java.io.File`. Blocking; call on IO. Never throws.
 */
class DirectoryScanner(
    private val context: Context,
    private val fetchedLyrics: FetchedLyricsStore = FetchedLyricsStore(File(context.filesDir, LyricsFiles.FETCHED_DIR)),
    private val hiddenLyrics: HiddenLyricsStore = HiddenLyricsStore(File(context.filesDir, LyricsFiles.HIDDEN)),
    /** Lyrics facts of the songs this scan parses are added here, so enrichment does not read them again. */
    val lyricsFlags: LyricsFlagCache = LyricsFlagCache(File(context.filesDir, LyricsFiles.FLAGS)),
) {
    /** Covers of the songs found here: `embedded_art/<stamp>.jpg`, shared by identical covers, a new name whenever the picture changes. */
    val artStore = EmbeddedArtStore(File(context.filesDir, "embedded_art"))

    private class Listing {
        val audio = LinkedHashMap<String, TreeFile?>() // path → SAF entry (null when found via File)
        val stats = HashMap<String, Pair<Long, Long>>() // path → (mtime, size)
        val art = HashMap<String, MutableList<String>>() // dir → folder-art file names (any accepted name and case)
        val sidecars = HashMap<String, HashMap<String, SidecarRef>>() // dir → `.lrc`/`.txt` file name → file
        val noMediaDirs = HashSet<String>() // dirs holding a .nomedia file
        private val sidecarNames = HashMap<String, SidecarNames>()
        private val bestArt = HashMap<String, String?>()

        /** The chosen folder image of [dir] ([ArtworkPolicy.pickFolderArt]), as a path. */
        fun artIn(dir: String): String? = bestArt.getOrPut(dir) { art[dir]?.let(ArtworkPolicy::pickFolderArt)?.let { "$dir/$it" } }

        /** True when [dir] holds audio files of its own (not counting subfolders). */
        fun hasAudio(dir: String): Boolean = dir in audioDirs
        val audioDirs: HashSet<String> by lazy { audio.keys.mapTo(HashSet()) { it.substringBeforeLast('/', "") } }

        fun sidecarFor(audioPath: String): SidecarRef? {
            val dir = audioPath.substringBeforeLast('/', "")
            val files = sidecars[dir] ?: return null
            val name = sidecarNames.getOrPut(dir) { SidecarNames(files.keys) }.pick(audioPath.substringAfterLast('/'))
            return name?.let { files[it] }
        }
    }

    /**
     * @param existing cached songs (ids/favorites carried by path; unchanged files kept as-is).
     * @param minNextId lower bound for new ids — pass `max(all known ids incl. MediaStore) + 1` so new ids
     *   never collide with MediaStore `_ID`s (audit §2.6).
     * @param skipPaths [pathKey]s of files to leave out of the result (already indexed by MediaStore): they are neither parsed
     *   nor returned, so a merge with a MediaStore result only pays for the unindexed files.
     * @param treeFiles an already walked listing of [treeUri]; null = walk it here.
     * @param treeFilesComplete whether [treeFiles] listed the whole tree (ignored when walking here).
     * @param filter exclusion rules: excluded folders and `.nomedia` trees are skipped before parsing, short tracks after.
     * @param isActive cancellation check, polled before each file parse; false aborts the scan (at most the
     *   parses already in flight finish) and returns null, so the cache stays untouched like an unreachable folder.
     * @return null when the folder is unreachable or the scan was cancelled (cache must stay untouched). A
     *   reachable but only partly listable folder returns a result with [DirectoryScanResult.complete] false
     *   instead of pretending the unseen part is empty; a genuinely empty folder returns an empty, complete result.
     */
    fun scan(
        rootPath: String,
        treeUri: Uri?,
        existing: List<Song>,
        minNextId: Long = 1,
        skipPaths: Set<String> = emptySet(),
        treeFiles: List<TreeFile>? = null,
        treeFilesComplete: Boolean = true,
        filter: LibraryFilter = LibraryFilter.None,
        isActive: () -> Boolean = { true },
    ): DirectoryScanResult? {
        val root = rootPath.trimEnd('/')
        val listing = Listing()
        var complete = true
        // A listing walked earlier in the same sync is reused instead of querying the whole tree again;
        // it stands on its own, [treeUri] is only needed to walk here. The walk is pruned like the
        // `File` walk: excluded/junk/`.nomedia` subtrees cost no IPC queries.
        if (treeFiles != null) {
            treeFiles.forEach { f -> classify(listing, f.path, f, f.lastModifiedMs, f.size) }
            complete = treeFilesComplete
        } else if (treeUri != null) {
            complete = TreeWalker.walk(context.contentResolver, treeUri, walkPrune(filter), filter.honourNomedia) { f ->
                classify(listing, f.path, f, f.lastModifiedMs, f.size)
            }
        }
        val rootDir = File(root)
        if (treeUri == null && treeFiles == null && !rootDir.isDirectory) return null
        if (listing.audio.isEmpty() || !complete) {
            // `java.io.File` as fallback (SAF saw nothing) and as backfill union when the SAF listing was
            // partial, so a provider error mid-tree does not hide the files the filesystem can still see.
            // Completeness still requires every route used to have seen the whole tree: File may not see
            // everything SAF sees under scoped storage, so a clean File walk alone does not prove the
            // SAF-only remainder is empty.
            if (rootDir.isDirectory) complete = walkFiles(rootDir, listing, filter) && complete
        }

        val byPath = existing.associateBy { it.filePath }
        var nextId = maxOf(minNextId, (existing.maxOfOrNull { it.id } ?: 0L) + 1)
        // One slot per kept file, in listing order: unchanged songs fill theirs here, parse jobs fill theirs
        // after the parallel pass, so ids and output order match a sequential scan exactly.
        val slots = ArrayList<Song?>(listing.audio.size)
        val jobs = ArrayList<ParseJob>()
        val now = System.currentTimeMillis()
        // Bound once: the normalized .nomedia set must not be rebuilt for every file of the scan.
        val check = filter.prepare(listing.noMediaDirs, root)
        for ((path, saf) in listing.audio) {
            if (skipPaths.isNotEmpty() && pathKey(path) in skipPaths) continue
            if (check.dropsPath(path)) continue
            val (mtime, size) = listing.stats[path] ?: (0L to 0L)
            val cached = byPath[path]
            // "Added" = first time this path was seen (persisted on the song row); first scan / legacy rows use mtime.
            val added = cached?.dateAddedMs ?: if (cached != null || existing.isEmpty()) mtime else now
            if (cached != null && cached.lastModifiedMs == mtime && cached.fileSize == size &&
                cached.artist != "Local Audio" && cached.album != "Synced Folder" && cached.format != null
            ) {
                // An unchanged file keeps its row, but a folder cover follows the current folder-art rules and folder
                // contents (a new folder.jpg, or the album's own image over the artist folder's) from this listing.
                val art = cached.artworkPath
                // Only a missing cover or a folder image is re-decided: extracted or cached covers stay.
                val folderArt = if (art == null || ArtworkPolicy.isFolderArtName(art.substringAfterLast('/'))) {
                    ArtworkPolicy.folderArtFor(path.substringBeforeLast('/', ""), root, listing::artIn, listing::hasAudio)
                } else art
                slots += if (cached.dateAddedMs == added && folderArt == art) cached
                else cached.copy(dateAddedMs = added, artworkPath = folderArt, seedColor = cached.seedColor.takeIf { folderArt == art })
                continue
            }
            // Listing lookups (sidecar, folder art) happen here, on this thread: Listing memoizes into plain
            // HashMaps, so parse workers must never touch it.
            jobs += ParseJob(
                slot = slots.size, path = path, uri = saf?.uri, id = cached?.id ?: nextId++,
                mtime = mtime, size = size, cachedArt = cached?.artworkPath,
                sidecar = listing.sidecarFor(path),
                folderArt = ArtworkPolicy.folderArtFor(path.substringBeforeLast('/', ""), root, listing::artIn, listing::hasAudio),
                cached = cached, added = added,
            )
            slots += null
        }
        if (jobs.isNotEmpty()) {
            if (!isActive()) return null
            // has_lyrics of the songs parsed now follows the content (placeholder sidecars, embedded lyrics, hidden
            // songs) like LyricsResolver; unchanged songs keep the flag enrichment committed. Each parse job gets its
            // own LyricsFlagPass over these shared, read-only inputs (its facts map and counters are not thread-safe);
            // the per-job facts merge back in listing order below.
            val hidden = hiddenLyrics.all()
            val cachedFacts = lyricsFlags.read()
            val readSidecar = LyricsFlagPass.reader { context.contentResolver }
            val parsed = parseAll(jobs, isActive) { job ->
                val pass = LyricsFlagPass(fetchedLyrics::has, hidden, cachedFacts, readSidecar)
                val song = parse(job.path, job.uri, job.id, root, job.sidecar, job.folderArt, job.mtime, job.size, job.cachedArt, pass)
                    .copy(isFavorite = job.cached?.isFavorite ?: false, favoriteDateMs = job.cached?.favoriteDateMs,
                        seedColor = null, dateAddedMs = job.added)
                song to pass.facts
            } ?: return null // cancelled mid-parse: nothing committed, cache stays untouched
            val facts = HashMap<String, LyricsFacts>()
            jobs.forEachIndexed { i, job ->
                slots[job.slot] = parsed[i].first
                facts.putAll(parsed[i].second)
            }
            lyricsFlags.putAll(facts)
        }
        val out = slots.filterNotNull()
        val kept = if (filter.minDurationMs > 0) out.filter { !filter.tooShort(it.durationMs) } else out
        return DirectoryScanResult(kept, jobs.size, complete)
    }

    /** A file that needs its tags (re)read; [slot] is its position in the result, [id] already assigned. */
    private class ParseJob(
        val slot: Int, val path: String, val uri: Uri?, val id: Long, val mtime: Long, val size: Long,
        val cachedArt: String?, val sidecar: SidecarRef?, val folderArt: String?, val cached: Song?, val added: Long,
    )

    /**
     * Runs [parseOne] for every job on a pool of clamp(cores, 1, 4) threads (the [ArtworkCache.extractAll] idiom),
     * returning results in job order, or null when [isActive] turns false before some job starts. Tag reading is
     * the cold-scan bottleneck and overlaps well; everything shared is either read-only by then or per-job.
     */
    private fun <T> parseAll(jobs: List<ParseJob>, isActive: () -> Boolean, parseOne: (ParseJob) -> T): List<T>? {
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        if (threads == 1 || jobs.size == 1) {
            val out = ArrayList<T>(jobs.size)
            for (job in jobs) {
                if (!isActive()) return null
                out += parseOne(job)
            }
            return out
        }
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val futures = jobs.map { job ->
                pool.submit(Callable { if (isActive()) parseOne(job) else null })
            }
            val out = ArrayList<T>(jobs.size)
            for (future in futures) {
                val result = try {
                    future.get()
                } catch (e: ExecutionException) {
                    throw e.cause ?: e
                }
                if (result == null) return null // cancelled: queued jobs skip, in-flight ones finish uncommitted
                out += result
            }
            return out
        } finally {
            pool.shutdownNow()
        }
    }

    private fun classify(l: Listing, path: String, saf: TreeFile?, mtime: Long, size: Long) {
        val name = path.substringAfterLast('/').lowercase()
        val parent = path.substringBeforeLast('/', "")
        if (name == NOMEDIA) { l.noMediaDirs += parent; return }
        val realName = path.substringAfterLast('/')
        if (ArtworkPolicy.isFolderArtName(realName)) { l.art.getOrPut(parent) { ArrayList(2) } += realName; return }
        if (SidecarNames.isSidecarName(realName)) {
            // A File backfill must not overwrite a SAF entry: its Uri is how the file is read at all
            // when java.io.File cannot (scoped storage).
            val byName = l.sidecars.getOrPut(parent) { HashMap() }
            if (realName !in byName || saf != null) byName[realName] = SidecarRef(path, mtime, size, saf?.uri)
            return
        }
        val ext = name.substringAfterLast('.', "")
        if (ext in AUDIO_EXTS) {
            if (path !in l.audio || saf != null) l.audio[path] = saf
            l.stats[path] = mtime to size
        }
    }

    /**
     * The `File` walk, pruned as it goes instead of listing everything and filtering afterwards: excluded
     * folders and junk directories ([JUNK_DIRS]) are never descended into, and a directory holding a
     * `.nomedia` file (when [LibraryFilter.honourNomedia]) contributes nothing below itself. The chosen
     * root is always listed, whatever it is called or holds — it is the user's to scan, matching
     * [LibraryFilter.hiddenByNomedia]'s root exemption. Everything the walk does reach is classified
     * exactly as before, so the listing for included content is unchanged.
     *
     * Returns false when any directory or entry could not be listed/read (the rest was still classified),
     * so a partial walk is never mistaken for an empty folder.
     */
    private fun walkFiles(dir: File, l: Listing, filter: LibraryFilter): Boolean {
        var complete = true
        val prune = walkPrune(filter)
        val stack = ArrayDeque<File>().apply { add(dir) }
        while (stack.isNotEmpty()) {
            val d = stack.removeLast()
            val kids = try { d.listFiles() } catch (e: Exception) { null }
            if (kids == null) { complete = false; continue }
            val entries = ArrayList<Entry>(kids.size)
            for (f in kids) {
                try { entryOf(f)?.let { entries += it } } catch (e: Exception) { complete = false }
            }
            if (d != dir && filter.honourNomedia && entries.any { !it.isDirectory && it.file.name.equals(NOMEDIA, ignoreCase = true) }) {
                l.noMediaDirs += d.absolutePath
                continue
            }
            for (e in entries) {
                if (e.isDirectory) {
                    if (!prune(e.file.absolutePath)) stack.add(e.file)
                } else if (isCandidateName(e.file.name)) {
                    classify(l, e.file.absolutePath, null, e.lastModifiedMs, e.size)
                }
            }
        }
        return complete
    }

    /** One directory entry with the facts the walk needs; null from [entryOf] means skip (symlink, unreadable). */
    private class Entry(val file: File, val isDirectory: Boolean, val lastModifiedMs: Long, val size: Long)

    /**
     * One stat per entry on API 26+ ([java.nio.file.Files.readAttributes] without following links gives
     * type, mtime and size together, like `SidecarLookup.stat`), instead of a symlink check plus
     * `isDirectory` plus eager `lastModified()`/`length()` for every file, audio or not. Below that,
     * mtime/size are only statted for names [classify] would keep. Symlinks are skipped, as before.
     */
    private fun entryOf(f: File): Entry? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val a = java.nio.file.Files.readAttributes(
                f.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java, java.nio.file.LinkOption.NOFOLLOW_LINKS,
            )
            if (a.isSymbolicLink) return null
            return Entry(f, a.isDirectory, a.lastModifiedTime().toMillis(), a.size())
        }
        if (f.isDirectory) return Entry(f, true, 0L, 0L)
        return if (isCandidateName(f.name)) Entry(f, false, f.lastModified(), f.length()) else Entry(f, false, 0L, 0L)
    }

    /** Reads one file's tags; runs on parse-pool threads, so it touches no shared mutable state ([sidecar] and
     *  [folderArt] were resolved from the listing beforehand, [lyricsPass] is this job's own). */
    private fun parse(
        path: String, uri: Uri?, id: Long, root: String, sidecar: SidecarRef?, folderArt: String?,
        mtime: Long, size: Long, cachedArt: String?, lyricsPass: LyricsFlagPass,
    ): Song {
        val file = File(path)
        var temp: File? = null
        var embeddedLyrics: Boolean? = null
        val tags = try {
            val src = if (file.canRead() || uri == null) file else copyToTemp(uri, file.extension).also { temp = it } ?: file
            TagReader.read(src, withPicture = true).also { t ->
                // From the tags just read (a SYLT frame is the only extra read, and only when the tag has one).
                if (t.lyricsChecked) embeddedLyrics = !LyricsQuality.isPlaceholder(LyricsLocator.embeddedFromTags(src, t))
            }
        } catch (e: Exception) { AudioTags() } finally { temp?.delete() }

        val name = file.name
        val parentDir = path.substringBeforeLast('/', "")
        val parentName = parentDir.substringAfterLast('/')
        val grandDir = parentDir.substringBeforeLast('/', "")
        val grandName = grandDir.substringAfterLast('/')

        val title = tags.title ?: name.substringBeforeLast('.')
        var artist = (tags.artist ?: tags.albumArtist)?.trim()
        if (Placeholders.isUnknownArtist(artist)) {
            artist = if (grandDir.startsWith(root) && grandName.isNotEmpty() && grandName != "music" && grandName != "Download")
                grandName else ""
        }
        val album = tags.album?.takeIf { !Placeholders.isUnknownAlbum(it) } ?: parentName
        val track = tags.trackNumber ?: TRACK_RE.find(name)?.groupValues?.get(1)?.toIntOrNull()

        // A failed write (disk full) keeps the cover the row already has; nothing is deleted before the sync commits.
        val art = tags.picture?.let { artStore.write(id, it) ?: cachedArt?.takeIf { c -> File(c).parentFile == artStore.dir } }
            ?: folderArt

        return Song(
            id = id, title = title, artist = artist.orEmpty(), album = album, durationMs = tags.durationMs ?: 0L,
            filePath = path, artworkPath = art, format = tags.format, bitrate = tags.bitrate,
            sampleRate = tags.sampleRate, lastModifiedMs = mtime, fileSize = size,
            hasLyrics = lyricsPass.flag(path, mtime, size, sidecar, embeddedLyrics), trackNumber = track, discNumber = tags.discNumber,
            albumArtist = tags.albumArtist?.trim()?.ifEmpty { null },
            genre = tags.genre, year = tags.year, tagsRead = true,
        )
    }

    private fun copyToTemp(uri: Uri, ext: String): File? = try {
        val t = File.createTempFile("dirscan_", if (ext.isEmpty()) null else ".$ext", context.cacheDir)
        context.contentResolver.openInputStream(uri)?.use { i -> t.outputStream().use { i.copyTo(it) } } ?: run { t.delete(); return null }
        t
    } catch (e: Exception) { null }

    companion object {
        /** One identity for the storage aliases of a file (`/sdcard`, `/storage/self/primary`, `/storage/emulated/0`). */
        fun pathKey(path: String): String = when {
            path.startsWith("/sdcard/") -> "/storage/emulated/0" + path.removePrefix("/sdcard")
            path.startsWith("/storage/self/primary/") -> "/storage/emulated/0" + path.removePrefix("/storage/self/primary")
            else -> path
        }

        /** Canonical set lives in commonMain ([SyncPaths.AUDIO_EXTENSIONS]); discovery derives from it. */
        val AUDIO_EXTS: Set<String> = SyncPaths.AUDIO_EXTENSIONS
        const val NOMEDIA = ".nomedia"

        /**
         * Directory names the walk never descends into: thumbnail/trash/VCS/system junk that cannot hold
         * library music. Deliberately not "every dot-directory" — a dot-prefixed album folder is included
         * today and stays included; only these well-known names (and `.trash-*`) are pruned. The chosen
         * root itself is exempt even when it has one of these names.
         */
        private val JUNK_DIRS = setOf(".thumbnails", ".trash", ".git", ".svn", ".hg", ".android_secure")

        fun isJunkDirName(name: String): Boolean {
            val n = name.lowercase()
            return n in JUNK_DIRS || n.startsWith(".trash-")
        }

        /** Walk pruning for [filter]: user-excluded folders and [JUNK_DIRS], by full path. Never applied to the root. */
        fun walkPrune(filter: LibraryFilter): (String) -> Boolean =
            { path -> isJunkDirName(path.substringAfterLast('/')) || filter.inExcludedFolder(path) }

        /** True when [classify] would keep a file of this name (audio, sidecar, folder art, `.nomedia`). */
        fun isCandidateName(name: String): Boolean =
            name.equals(NOMEDIA, ignoreCase = true) || ArtworkPolicy.isFolderArtName(name) ||
                SidecarNames.isSidecarName(name) || name.substringAfterLast('.', "").lowercase() in AUDIO_EXTS
        private val TRACK_RE = Regex("""^(\d+)\s*[-_.]?\s*""")
    }
}
