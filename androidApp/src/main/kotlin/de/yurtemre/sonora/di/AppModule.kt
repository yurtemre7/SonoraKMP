package de.yurtemre.sonora.di

import de.yurtemre.sonora.BuildConfig
import de.yurtemre.sonora.alarm.AlarmScheduler
import de.yurtemre.sonora.alarm.AlarmStore
import de.yurtemre.sonora.devicesync.AndroidDeviceName
import de.yurtemre.sonora.files.AndroidFileOps
import de.yurtemre.sonora.files.FileService
import de.yurtemre.sonora.files.QuietLibraryScan
import de.yurtemre.sonora.shared.fileops.TrashStore
import de.yurtemre.sonora.lookup.AlbumBatchApplier
import de.yurtemre.sonora.lookup.AlbumLookupController
import de.yurtemre.sonora.lyrics.BatchLyricsController
import de.yurtemre.sonora.lyrics.BatchLyricsFetcher
import de.yurtemre.sonora.lyrics.LyricsRunStore
import de.yurtemre.sonora.lyrics.WorkManagerLyricsJob
import de.yurtemre.sonora.devicesync.AndroidReceiverLibrary
import de.yurtemre.sonora.devicesync.AndroidReceiverStorage
import de.yurtemre.sonora.devicesync.AndroidReplacedFileDeleter
import de.yurtemre.sonora.devicesync.AndroidSenderDiscovery
import de.yurtemre.sonora.devicesync.AndroidMixtapePlaylists
import de.yurtemre.sonora.devicesync.AndroidMixtapeSenderFactory
import de.yurtemre.sonora.devicesync.AndroidSenderSessionFactory
import de.yurtemre.sonora.devicesync.DestinationFolder
import de.yurtemre.sonora.devicesync.DeviceSyncClientAdapter
import de.yurtemre.sonora.devicesync.DeviceSyncController
import de.yurtemre.sonora.devicesync.LanSockets
import de.yurtemre.sonora.devicesync.DeviceSyncDiscovery
import de.yurtemre.sonora.devicesync.DeviceSyncService
import de.yurtemre.sonora.devicesync.FilePeerStore
import de.yurtemre.sonora.devicesync.FingerprintCache
import de.yurtemre.sonora.devicesync.RememberedPeer
import de.yurtemre.sonora.devicesync.RememberedPeers
import de.yurtemre.sonora.devicesync.ReceiverIndexBuilder
import de.yurtemre.sonora.devicesync.SenderManifestBuilder
import de.yurtemre.sonora.devicesync.DeviceSyncDiscoveryHub
import de.yurtemre.sonora.devicesync.HubSenderDiscovery
import de.yurtemre.sonora.devicesync.mergeRemembered
import de.yurtemre.sonora.devicesync.tcpProbe
import de.yurtemre.sonora.devicesync.isWorking
import de.yurtemre.sonora.jam.ClientGuestConnector
import de.yurtemre.sonora.jam.DiscoveredJam
import de.yurtemre.sonora.jam.JamController
import de.yurtemre.sonora.jam.JamDiscovery
import de.yurtemre.sonora.jam.JamDiscoveryHub
import de.yurtemre.sonora.jam.JamEnvironment
import de.yurtemre.sonora.jam.JamFiles
import de.yurtemre.sonora.jam.JamService
import de.yurtemre.sonora.jam.JamPlaybackGuard
import de.yurtemre.sonora.platform.AppWiper
import de.yurtemre.sonora.platform.DataJobs
import de.yurtemre.sonora.platform.TagFileAccess
import de.yurtemre.sonora.playback.RAW_PLAYBACK
import de.yurtemre.sonora.jam.jamSpeakerDelay
import de.yurtemre.sonora.jam.ServerHostTransport
import de.yurtemre.sonora.shared.db.SongDao
import de.yurtemre.sonora.shared.devicesync.DeviceSyncClient
import de.yurtemre.sonora.shared.devicesync.PairingCode
import de.yurtemre.sonora.shared.di.AppInfo
import de.yurtemre.sonora.shared.jam.JAM_PROTOCOL_VERSION
import de.yurtemre.sonora.shared.jam.JamClient
import de.yurtemre.sonora.shared.jam.JamServer
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.fileops.MoveJournalStore
import de.yurtemre.sonora.shared.settings.SettingsRepository
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.module

/**
 * App-layer bindings (ViewModels, PlaybackConnection, platform helpers).
 *
 * TODO: feature `<Feature>Module`s (P5-*), PlaybackConnection impl (P4-12) and app platform helpers (P3-10)
 * are added here or included via `includes(...)` as they land.
 */
val appModule = module {
    single { AppInfo("${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}") }

    // Wake-up alarm (roadmap 50): its own small file, not in backups; one exact system alarm armed by the scheduler.
    single { AlarmStore(AlarmStore.fileIn(androidContext())) }
    single { AlarmScheduler(androidContext(), get()) }

    single { FingerprintCache(File(androidContext().filesDir, "device_sync/fingerprints.json")) }

    // Folder file actions (rename, delete to the app trash); rules in commonMain `FileActions`.
    single { TrashStore(File(androidContext().filesDir, "trash").path, AndroidFileOps(), System::currentTimeMillis) }
    single { MoveJournalStore(File(androidContext().filesDir, "move_journal"), TagFileAccess.OsDirSync) }
    single { FileService(androidContext(), get(), get(), get(), get(), get(), get<MoveJournalStore>(), get(), get()) }
    single {
        QuietLibraryScan(
            androidContext(), get(), get(), { get<DeviceSyncController>().state.value.isWorking }, get(),
            settleMoves = { if (get<MoveJournalStore>().hasPending()) get<FileService>().settleMoves() },
        )
    }

    single {
        val power = androidContext().getSystemService(android.os.PowerManager::class.java)
        de.yurtemre.sonora.loudness.PlayingSongAnalysis(get(), get<de.yurtemre.sonora.shared.repo.api.PodcastRepository>().rule, get(), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) { power.isPowerSaveMode }
    }

    single { de.yurtemre.sonora.loudness.LibraryAnalysis(androidContext(), get(), get()) }

    // Backup, restore and Delete all data outlive the screen that starts them (D-140).
    single {
        DataJobs(
            backup = get(), settings = get(), scope = get(),
            wipeAll = {
                AppWiper(
                    androidContext(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(),
                ).wipe()
            },
        )
    }

    // Lyrics download for the whole library (LRCLIB, D-128): the stored run goes on in BatchLyricsWorker.
    single { LyricsRunStore(File(androidContext().filesDir, LyricsRunStore.DIR)) }
    single {
        val songDao = get<SongDao>()
        val hiddenLyrics = get<de.yurtemre.sonora.shared.scan.HiddenLyricsStore>()
        BatchLyricsFetcher(
            client = get(),
            store = get(),
            runs = get(),
            clock = get(),
            hiddenPaths = hiddenLyrics::all,
            onLyricsSaved = { songs -> songDao.updateHasLyrics(songs.map { it.id }, true) },
        )
    }
    single { BatchLyricsController(get(), get(), get(), WorkManagerLyricsJob(androidContext()), get()) }

    // Batch album lookup (D-118): live run and review list for the screens, fed by AlbumLookupWorker.
    single { AlbumLookupController(androidContext(), get(), get(), get()) }
    single { AlbumBatchApplier(androidContext(), get(), get(), get(), get(), getOrNull()) }

    // Device sync (DSYNC-01..13)
    single { DeviceSyncDiscovery(androidContext()) }
    single(named("sync_peers")) { RememberedPeers(FilePeerStore(File(androidContext().filesDir, AppWiper.REMEMBERED_SYNC))) }
    single(named("jam_peers")) { RememberedPeers(FilePeerStore(File(androidContext().filesDir, AppWiper.REMEMBERED_JAM))) }
    // One shared search for senders (D-99): the receiver screen and the optional background warm-up. Remembered
    // senders that still answer a TCP connect are listed at once; nothing is sent to them.
    single {
        val peers = get<RememberedPeers>(named("sync_peers"))
        DeviceSyncDiscoveryHub(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), { AndroidSenderDiscovery(get<DeviceSyncDiscovery>(), peers).discover() })
    }
    single { DestinationFolder(androidContext()) }
    single {
        val ctx = androidContext()
        val manifestBuilder = SenderManifestBuilder(ctx.contentResolver, get(), get(), get(), get<de.yurtemre.sonora.shared.repo.api.PlaylistRepository>())
        val senderSessions = AndroidSenderSessionFactory(
            manifestBuilder, get(), get(),
            get<RememberedPeers>(named("sync_peers")),
        )
        DeviceSyncController(
            scope = get(),
            senders = senderSessions,
            mixtapeSenders = AndroidMixtapeSenderFactory(manifestBuilder, senderSessions),
            mixtapePlaylists = AndroidMixtapePlaylists(get<de.yurtemre.sonora.shared.repo.api.PlaylistRepository>()),
            clients = { DeviceSyncClientAdapter(DeviceSyncClient(newSocket = LanSockets(androidContext())::newSocket)) },
            // Through the shared search (DeviceSyncDiscoveryHub): already running and listed when the optional warm-up is on.
            discovery = HubSenderDiscovery(get<DeviceSyncDiscoveryHub>(), { get<DeviceSyncDiscovery>().advertisedServiceName }),
            storage = AndroidReceiverStorage(
                ctx, get(), get(), ReceiverIndexBuilder(ctx.contentResolver, get()),
                get(), get(),
            ),
            library = AndroidReceiverLibrary(ctx, get()),
            data = get(),
            deleter = AndroidReplacedFileDeleter(ctx, get(), get()),
            deviceName = AndroidDeviceName(ctx),
            clock = get(),
            service = { DeviceSyncService.start(ctx) },
            onConnected = { t -> get<RememberedPeers>(named("sync_peers")).remember(RememberedPeer(t.name ?: t.host, t.host, t.port)) },
        )
    }

    // One shared LAN search for the Jam join screen and the optional background warm-up (JamDiscoveryHub).
    single { JamDiscovery(androidContext()) }
    single {
        val peers = get<RememberedPeers>(named("jam_peers"))
        JamDiscoveryHub(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), {
            get<JamDiscovery>().discover().mergeRemembered(
                peers = peers::peers,
                probe = { tcpProbe(it) },
                toItem = { DiscoveredJam("remembered:${it.host}:${it.port}", it.name, it.host, it.port, JAM_PROTOCOL_VERSION) },
                endpoint = { it.host to it.port },
                onLan = LanSockets::isOnLan,
            )
        })
    }

    single { de.yurtemre.sonora.jam.JamFetchedSongs() }
    single { de.yurtemre.sonora.playback.SongEffectsBus() }
    // Jam: synchronized playback over the LAN. A guest's own playback waits for a choice (JamPlaybackGuard).
    single { JamPlaybackGuard(get<JamController>(), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
    single {
        val ctx = androidContext()
        // Main thread like the player; the Jam client and server stamp with the same monotonic clock.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val clock = { android.os.SystemClock.elapsedRealtime() }
        val library = get<LibraryRepository>().allSongs.stateIn(scope, SharingStarted.Eagerly, emptyList<Song>())
        val speakerDelay = jamSpeakerDelay(get<SettingsRepository>().settings, scope)
        val stats = get<StatsRepository>()
        val playlists = get<PlaylistRepository>()
        val discovery = get<JamDiscovery>()
        val jamPeers = get<RememberedPeers>(named("jam_peers"))
        val jamFiles = JamFiles(File(ctx.cacheDir, "jam-cache"))
        JamController(
            scope, get(RAW_PLAYBACK),
            JamEnvironment(
                hostTransport = { ServerHostTransport(JamServer(clock, hostName = AndroidDeviceName(ctx).deviceName()), jamPeers::listenPort, jamPeers::rememberListenPort) },
                connector = ClientGuestConnector(JamClient(clock, newSocket = LanSockets(ctx)::newSocket)),
                library = { library.value },
                nowMs = clock,
                speakerDelayMs = speakerDelay,
                recordSkip = { stats.recordSkip(it) },
                deviceName = { AndroidDeviceName(ctx).deviceName() },
                advertise = { port, name -> discovery.advertise(port, UUID.randomUUID().toString(), name) },
                startService = { JamService.start(ctx) },
                newCode = { PairingCode.generate() },
                skipSilence = get<SettingsRepository>().settings.map { it.skipSilence },
                onJoined = { h, p, n -> jamPeers.remember(RememberedPeer(n, h, p)) },
                createPlaylist = { name, ids -> playlists.create(name, ids) },
                debugLog = if (BuildConfig.DEBUG) { msg -> android.util.Log.d("SonoraJam", msg) } else null,
                openSong = { jamFiles.open(it.filePath) },
                appendFetched = jamFiles::append,
                fetchedSongs = get(),
                clearFetchedCache = { scope.launch(Dispatchers.IO) { jamFiles.clear() } },
            ),
        )
    }
}
