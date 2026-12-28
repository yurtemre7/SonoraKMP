package de.yurtemre.sonora.shared.repo.impl

import de.yurtemre.sonora.shared.audio.replaygain.ByteSource
import de.yurtemre.sonora.shared.library.LibraryFilter
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.settings.SettingsKeys as K
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Platform pieces injected into [LibraryRepositoryImpl] so it stays in commonMain. */
class LibraryPlatform(
    /** Opens a random-access source for ReplayGain reading (androidMain: FileByteSource). */
    val openByteSource: (filePath: String) -> ByteSource,
    /** LIB-22 seed colour from an artwork path; null = colorless. */
    val extractSeedColor: suspend (artworkPath: String) -> Int?,
    /** D-20 albumId → art path from background extraction (AndroidLibraryScanner.backgroundArt). */
    val backgroundArt: Flow<Map<Long, String>> = emptyFlow(),
    /** Reads what the media index does not tell about a file; null = not readable right now (tried again later). */
    val readDetails: suspend (filePath: String) -> FileDetails? = { null },
    /** True for a stored cover path that points into the cover cache but is no longer there (Android may empty caches). */
    val isLostCover: (artworkPath: String) -> Boolean = { false },
)

/** From the file's own tags and header. [known] is false when it has none that can be read. [bitrate] in kbps. */
data class FileDetails(val genre: String?, val bitrate: Int?, val sampleRate: Int?, val known: Boolean = true)

/** What the system's media index tells about the music files, without scanning them (LIB-30). */
interface MediaIndex {
    /** Changes whenever audio files under [folderPath] (null = anywhere) are added, changed or removed; null = unknown. */
    suspend fun token(folderPath: String?): String?
    /** True when the file is deleted; false when it exists or its storage (SD card) is not there. */
    fun isGone(filePath: String): Boolean
}

/** The settings slice the library needs (LIB-04, LIB-21, LIB-22). */
interface LibrarySettings {
    suspend fun scanFolder(): Pair<String?, String?>
    suspend fun lastSyncMs(): Long?
    suspend fun postponeUntilMs(): Long
    suspend fun colorlessPaths(): Set<String>
    suspend fun recordSync(timestampMs: Long, durationMs: Long)
    suspend fun setPostponeUntil(ms: Long)
    suspend fun addColorless(paths: Set<String>)

    /** [MediaIndex.token] read before the last successful sync. */
    suspend fun syncedIndexToken(): String? = null
    suspend fun recordIndexToken(token: String) {}

    /** False from a scan until its covers, lyrics marks and artist images are through (LIB-32). */
    suspend fun enrichmentDone(): Boolean = true
    suspend fun setEnrichmentDone(done: Boolean) {}

    /** Exclusion rules applied by the scanners (default: none). */
    suspend fun libraryFilter(): LibraryFilter = LibraryFilter.None

    /** CUE sheets (roadmap rank 46): read `.cue` files of the picked SAF folder during a sync (default off). */
    suspend fun cueScanEnabled(): Boolean = false

    /** True while virtual CUE tracks replace their audio file in the library (scan on, "single file" off). */
    fun cueTracksVisible(): Flow<Boolean> = flowOf(false)

    /** File paths hidden by the user from library views (per-device DataStore setting). */
    fun hiddenSongPaths(): Flow<Set<String>> = flowOf(emptySet())

    /** From how many minutes on a file counts as a podcast by itself; 0 = none does. */
    fun podcastMinutes(): Flow<Int> = flowOf(0)
}

fun SettingsRepository.asLibrarySettings(): LibrarySettings = object : LibrarySettings {
    private suspend fun s(): AppSettings = settings.first()
    override suspend fun scanFolder() = s().let { it.scanFolderPath to it.scanFolderUri }
    override suspend fun lastSyncMs() = s().lastSyncTimestampMs
    override suspend fun postponeUntilMs() = s().postponeSyncUntilMs
    override suspend fun colorlessPaths() = s().colorlessArtworkPaths
    override suspend fun recordSync(timestampMs: Long, durationMs: Long) = this@asLibrarySettings.recordSync(timestampMs, durationMs)
    override suspend fun syncedIndexToken() = this@asLibrarySettings.syncedIndexToken()
    override suspend fun recordIndexToken(token: String) = setSyncedIndexToken(token)
    override suspend fun enrichmentDone() = libraryEnriched()
    override suspend fun setEnrichmentDone(done: Boolean) = setLibraryEnriched(done)
    override suspend fun libraryFilter() = s().let {
        LibraryFilter(it.excludedFolders.toList(), it.minTrackLengthSeconds * 1000L, it.honourNomedia)
    }
    override suspend fun cueScanEnabled() = s().cueScan
    override fun cueTracksVisible() = settings.map { it.cueScan && !it.cueSingleFile }.distinctUntilChanged()
    override fun hiddenSongPaths() = this@asLibrarySettings.hiddenSongPaths
    override fun podcastMinutes() = this@asLibrarySettings.podcastMinutes
    override suspend fun setPostponeUntil(ms: Long) = setPostponeSyncUntil(ms)
    override suspend fun addColorless(paths: Set<String>) {
        if (paths.isNotEmpty()) edit { it[K.COLORLESS_ARTWORK_PATHS] = (it[K.COLORLESS_ARTWORK_PATHS] ?: emptySet()) + paths }
    }
}
