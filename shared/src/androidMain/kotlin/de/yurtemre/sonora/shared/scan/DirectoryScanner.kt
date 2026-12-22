package de.yurtemre.sonora.shared.scan

import android.content.Context
import android.net.Uri
import de.yurtemre.sonora.shared.devicesync.SyncPaths
import de.yurtemre.sonora.shared.library.LibraryFilter
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.lyrics.LyricsQuality
import de.yurtemre.sonora.shared.lyrics.SidecarNames
import de.yurtemre.sonora.shared.model.Song
import java.io.File

/** Result of a directory scan (LIB-06). [songs] keep cached entries for unchanged files. */
data class DirectoryScanResult(val songs: List<Song>, val reparsedCount: Int)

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
     * @param filter exclusion rules: excluded folders and `.nomedia` trees are skipped before parsing, short tracks after.
     * @return null when the folder is unreachable (cache must stay untouched).
     */
    fun scan(
        rootPath: String,
        treeUri: Uri?,
        existing: List<Song>,
        minNextId: Long = 1,
        skipPaths: Set<String> = emptySet(),
        treeFiles: List<TreeFile>? = null,
        filter: LibraryFilter = LibraryFilter.None,
    ): DirectoryScanResult? {
        val root = rootPath.trimEnd('/')
        val listing = Listing()
        if (treeUri != null) {
            val add = { f: TreeFile -> classify(listing, f.path, f, f.lastModifiedMs, f.size) }
            // A listing walked earlier in the same sync is reused instead of querying the whole tree again.
            if (treeFiles != null) treeFiles.forEach(add) else TreeWalker.walk(context.contentResolver, treeUri, add)
        }
        if (listing.audio.isEmpty()) {
            val dir = File(root)
            if (!dir.isDirectory && treeUri == null) return null
            walkFiles(dir, listing)
        }
        if (listing.audio.isEmpty() && !File(root).isDirectory && treeUri == null) return null

        val byPath = existing.associateBy { it.filePath }
        var nextId = maxOf(minNextId, (existing.maxOfOrNull { it.id } ?: 0L) + 1)
        val out = ArrayList<Song>(listing.audio.size)
        var reparsed = 0
        val now = System.currentTimeMillis()
        // has_lyrics of the songs parsed now follows the content (placeholder sidecars, embedded lyrics, hidden songs)
        // like LyricsResolver; unchanged songs keep the flag enrichment committed. Built on the first parse only.
        val lyricsPass by lazy {
            val hidden = hiddenLyrics.all()
            LyricsFlagPass(fetchedLyrics::has, hidden, lyricsFlags.read(), LyricsFlagPass.reader { context.contentResolver })
        }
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
                out += if (cached.dateAddedMs == added && folderArt == art) cached
                else cached.copy(dateAddedMs = added, artworkPath = folderArt, seedColor = cached.seedColor.takeIf { folderArt == art })
                continue
            }
            val id = cached?.id ?: nextId++
            out += parse(path, saf?.uri, id, root, listing, mtime, size, cached?.artworkPath, lyricsPass).copy(isFavorite = cached?.isFavorite ?: false,
                favoriteDateMs = cached?.favoriteDateMs, seedColor = null, dateAddedMs = added)
            reparsed++
        }
        if (reparsed > 0) lyricsFlags.putAll(lyricsPass.facts)
        val kept = if (filter.minDurationMs > 0) out.filter { !filter.tooShort(it.durationMs) } else out
        return DirectoryScanResult(kept, reparsed)
    }

    private fun classify(l: Listing, path: String, saf: TreeFile?, mtime: Long, size: Long) {
        val name = path.substringAfterLast('/').lowercase()
        val parent = path.substringBeforeLast('/', "")
        if (name == NOMEDIA) { l.noMediaDirs += parent; return }
        val realName = path.substringAfterLast('/')
        if (ArtworkPolicy.isFolderArtName(realName)) { l.art.getOrPut(parent) { ArrayList(2) } += realName; return }
        if (SidecarNames.isSidecarName(realName)) {
            l.sidecars.getOrPut(parent) { HashMap() }[realName] = SidecarRef(path, mtime, size, saf?.uri)
            return
        }
        val ext = name.substringAfterLast('.', "")
        if (ext in AUDIO_EXTS) { l.audio[path] = saf; l.stats[path] = mtime to size }
    }

    private fun walkFiles(dir: File, l: Listing) {
        val stack = ArrayDeque<File>().apply { add(dir) }
        while (stack.isNotEmpty()) {
            val d = stack.removeLast()
            val kids = try { d.listFiles() } catch (e: Exception) { null } ?: continue
            for (f in kids) {
                try {
                    if (java.nio.file.Files.isSymbolicLink(f.toPath())) continue
                    if (f.isDirectory) stack.add(f) else classify(l, f.absolutePath, null, f.lastModified(), f.length())
                } catch (e: Exception) {}
            }
        }
    }

    private fun parse(
        path: String, uri: Uri?, id: Long, root: String, listing: Listing, mtime: Long, size: Long, cachedArt: String?,
        lyricsPass: LyricsFlagPass,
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
            ?: ArtworkPolicy.folderArtFor(parentDir, root, listing::artIn, listing::hasAudio)

        return Song(
            id = id, title = title, artist = artist.orEmpty(), album = album, durationMs = tags.durationMs ?: 0L,
            filePath = path, artworkPath = art, format = tags.format, bitrate = tags.bitrate,
            sampleRate = tags.sampleRate, lastModifiedMs = mtime, fileSize = size,
            hasLyrics = lyricsPass.flag(path, mtime, size, listing.sidecarFor(path), embeddedLyrics), trackNumber = track, discNumber = tags.discNumber,
            albumArtist = tags.albumArtist?.trim()?.ifEmpty { null },
            genre = tags.genre, year = tags.year,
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
        private val TRACK_RE = Regex("""^(\d+)\s*[-_.]?\s*""")
    }
}
