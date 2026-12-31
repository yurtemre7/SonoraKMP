package de.yurtemre.sonora.shared.di

import de.yurtemre.sonora.shared.audio.loudness.AndroidPcmDecoder
import de.yurtemre.sonora.shared.audio.loudness.LoudnessScanRunner
import de.yurtemre.sonora.shared.audio.loudness.PcmDecoder
import de.yurtemre.sonora.shared.db.DaoLoudnessStore
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.library.DataStoreWeeklyMixStore
import de.yurtemre.sonora.shared.library.WeeklyMixRepository
import de.yurtemre.sonora.shared.library.WeeklyMixRepositoryImpl
import de.yurtemre.sonora.shared.library.WeeklyMixStore
import de.yurtemre.sonora.shared.platform.AndroidFileStore
import de.yurtemre.sonora.shared.platform.FileQueueBlobStore
import de.yurtemre.sonora.shared.platform.SystemClock
import de.yurtemre.sonora.shared.platform.createSettingsDataStore
import de.yurtemre.sonora.shared.platform.createSonoraDatabase
import de.yurtemre.sonora.shared.repo.api.Clock
import de.yurtemre.sonora.shared.repo.api.FileStore
import de.yurtemre.sonora.shared.settings.PlaybackStateStore
import de.yurtemre.sonora.shared.settings.RememberedPositionStore
import de.yurtemre.sonora.shared.settings.SettingsRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import android.content.Context
import org.koin.dsl.module
import de.yurtemre.sonora.shared.repo.api.*
import de.yurtemre.sonora.shared.fileops.PathRemapper
import de.yurtemre.sonora.shared.repo.impl.*
import de.yurtemre.sonora.shared.scan.AndroidLibraryScanner
import de.yurtemre.sonora.shared.scan.FileByteSource
import de.yurtemre.sonora.shared.scan.SeedColorExtractor
import de.yurtemre.sonora.shared.scan.TagReader
import de.yurtemre.sonora.shared.scan.TreeCueSheetSource
import de.yurtemre.sonora.shared.lyrics.LrclibClient
import de.yurtemre.sonora.shared.metadata.AlbumReviewStore
import de.yurtemre.sonora.shared.metadata.BatchAlbumLookup
import de.yurtemre.sonora.shared.metadata.FileAlbumReviewStore
import de.yurtemre.sonora.shared.metadata.MusicBrainzClient
import de.yurtemre.sonora.shared.net.OnlineClient
import de.yurtemre.sonora.shared.scan.FetchedLyricsStore
import de.yurtemre.sonora.shared.scan.HiddenLyricsStore
import de.yurtemre.sonora.shared.scan.LyricsFiles
import de.yurtemre.sonora.shared.scan.LyricsFlagCache
import de.yurtemre.sonora.shared.scan.LyricsResolver
import de.yurtemre.sonora.shared.scan.MediaStoreIndex
import de.yurtemre.sonora.shared.net.SettingsOnlineGate
import de.yurtemre.sonora.shared.platform.FileResponseCache
import de.yurtemre.sonora.shared.update.GitHubReleasesClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/** App-supplied build info (androidApp binds it from BuildConfig). */
data class AppInfo(val versionName: String) // `<VERSION_NAME>+<VERSION_CODE>`

/**
 * Shared-layer bindings. Requires `androidContext(...)` and an [AppInfo] binding on the Koin application.
 */
val sharedModule = module {
    single<CoroutineScope> { CoroutineScope(SupervisorJob() + Dispatchers.Default) }

    single { createSonoraDatabase(get<Context>()) }
    single { get<SonoraDatabase>().songDao() }
    single { get<SonoraDatabase>().playlistDao() }
    single { get<SonoraDatabase>().favoritesDao() }
    single { get<SonoraDatabase>().artistImageDao() }
    single { get<SonoraDatabase>().statsDao() }
    single { get<SonoraDatabase>().relinkDao() }
    single<PcmDecoder> { AndroidPcmDecoder() }
    factory { LoudnessScanRunner(DaoLoudnessStore(get(), get<SonoraDatabase>().songShapeDao()), get(), nowMs = { System.currentTimeMillis() }) }

    single { createSettingsDataStore(get<Context>()) }
    single { SettingsRepository(get()) }
    single { de.yurtemre.sonora.shared.audio.output.OutputProfileRepository(get()) }
    single { PlaybackStateStore(get(), FileQueueBlobStore(File(get<Context>().filesDir, "playback/queue.json"))) }

    single {
        RememberedPositionStore(
            FileQueueBlobStore(File(get<Context>().filesDir, "playback/positions.json")),
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
    }

    single<FileStore> { AndroidFileStore(get<Context>()) }
    single<Clock> { SystemClock }

    single { HttpClient(OkHttp) { expectSuccess = false } }
    single {
        GitHubReleasesClient(get(), get(), userAgent = OnlineClient.userAgent(get<AppInfo>().versionName))
    }
    // The one door for online features (lyrics, metadata, cover art). Gated by the Settings switches.
    single {
        OnlineClient(
            http = get(),
            gate = SettingsOnlineGate(get()),
            clock = get(),
            versionName = get<AppInfo>().versionName,
            cache = FileResponseCache(File(get<Context>().cacheDir, "online_http")),
        )
    }

    single { LrclibClient(get()) }
    single { MusicBrainzClient(get()) }
    // Batch album lookup (D-118): review list and run cursor in app-private storage, not in backups.
    single<AlbumReviewStore> { FileAlbumReviewStore(File(get<Context>().filesDir, FileAlbumReviewStore.DIR)) }
    single { BatchAlbumLookup(get(), get(), get()) }
    // LRCLIB lyrics live in app-private storage, never next to the music.
    single { FetchedLyricsStore(File(get<Context>().filesDir, LyricsFiles.FETCHED_DIR)) }

    single { HiddenLyricsStore(File(get<Context>().filesDir, LyricsFiles.HIDDEN)) }
    single { LyricsFlagCache(File(get<Context>().filesDir, LyricsFiles.FLAGS)) }
    single { LyricsResolver(get(), get(), get()) }
    single { AndroidLibraryScanner(get<Context>(), fetchedLyricsStore = get(), hiddenLyricsStore = get(), lyricsFlags = get()) }
    single<LibraryScanner> { get<AndroidLibraryScanner>() }
    single<LibraryRepository> {
        val scanner = get<AndroidLibraryScanner>()
        LibraryRepositoryImpl(
            db = get(),
            scanner = scanner,
            settings = get<SettingsRepository>().asLibrarySettings(),
            platform = LibraryPlatform(
                openByteSource = { path -> FileByteSource.open(File(path)) },
                extractSeedColor = SeedColorExtractor()::extract,
                backgroundArt = scanner.backgroundArt,
                readDetails = { path -> TagReader.details(File(path)) },
                isLostCover = scanner::isLostCover,
            ),
            clock = get(),
            scope = get(),
            cueSource = TreeCueSheetSource(get<Context>()),
            mediaIndex = MediaStoreIndex(get<Context>().contentResolver),
            onRenumbered = { changes -> runCatching { get<PlaybackStateStore>().remapSongIds(changes) } },
        )
    }
    single<PlaylistRepository> { PlaylistRepositoryImpl(get(), get(), get()) }
    single<FavoritesRepository> { FavoritesRepositoryImpl(get(), get()) }
    single { PlayLedgerStore(get()) }
    single { KeptCopyData(get(), get()) }
    single<StatsRepository> {
        val ledger = get<PlayLedgerStore>()
        StatsRepositoryImpl(get(), get()) { ledger.statsReset() }
    }
    single<PathRemapper> {
        val lyrics = get<FetchedLyricsStore>()
        val hiddenLyrics = get<HiddenLyricsStore>()
        val lyricsFlags = get<LyricsFlagCache>()
        PathRemapRepository(get()) { map ->
            lyricsFlags.remapAll(map)
            map.forEach { (old, new) ->
                lyrics.remap(old, new)
                hiddenLyrics.remap(old, new)
            }
            get<LibraryRepository>().showChangesNow() // a tap on a moved song must find it at its new path
        }
    }
    single<RatingsRepository> { RatingsRepositoryImpl(get()) }
    single<SongEffectsRepository> { SongEffectsRepositoryImpl(get()) }
    single<SongShapeRepository> { SongShapeRepositoryImpl(get(), get<PodcastRepository>().rule) }
    single<PodcastRepository> { PodcastRepositoryImpl(get(), get(), get()) }
    single<CueRepository> { CueRepositoryImpl(get()) }
    single<LinerNoteRepository> { LinerNoteRepositoryImpl(get()) }
    single<SmartPlaylistRepository> { SmartPlaylistRepositoryImpl(get(), get()) }
    single<WeeklyMixStore> { DataStoreWeeklyMixStore(get()) }
    single<WeeklyMixRepository> {
        WeeklyMixRepositoryImpl(get(), get(), get(), get(), get())
    }
    single<BackupRepository> {
        BackupRepositoryImpl(get(), get(), get(), get(), get(), appVersion = get<AppInfo>().versionName)
    }
    single<DeviceSyncDataRepository> {
        DeviceSyncDataRepositoryImpl(get(), get(), get(), get(), get(), get(), appVersion = get<AppInfo>().versionName)
    }
}
