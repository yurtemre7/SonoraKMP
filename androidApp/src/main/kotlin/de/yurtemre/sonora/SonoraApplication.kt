package de.yurtemre.sonora

import android.app.Application
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import de.yurtemre.sonora.shared.scan.ArtworkPolicy
import de.yurtemre.sonora.ui.components.FullArtFetcher
import de.yurtemre.sonora.ui.components.FullArtKeyer
import java.io.File
import de.yurtemre.sonora.alarm.AlarmScheduler
import de.yurtemre.sonora.di.appModule
import de.yurtemre.sonora.playback.AudioChain
import de.yurtemre.sonora.playback.HiResOutput
import de.yurtemre.sonora.playback.CrossfeedProcessor
import de.yurtemre.sonora.playback.ParametricEqProcessor
import de.yurtemre.sonora.playback.SpectrumBus
import de.yurtemre.sonora.playback.SpectrumTapProcessor
import de.yurtemre.sonora.playback.TailLimiterProcessor
import de.yurtemre.sonora.loudness.R128Scheduling
import de.yurtemre.sonora.platform.LegacyListenBrainzCleanup
import de.yurtemre.sonora.shared.db.SongDao
import de.yurtemre.sonora.playback.playbackModule
import de.yurtemre.sonora.shared.di.sharedModule
import de.yurtemre.sonora.shared.library.SplitRules
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.theme.NightModeSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class SonoraApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider {
    /** WorkManager starts when it is first needed, off the main thread: its own start-up entry is removed in the manifest. */
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    /**
     * The app-wide Coil loader: besides the defaults it serves [FullArt] (the original cover of a song, loaded on
     * demand for full-screen views) with its own disk cache bounded to [ArtworkPolicy.FULL_DISK_CACHE_BYTES].
     * No network fetcher is registered, so nothing can load from the internet through it.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(FullArtKeyer())
                add(FullArtFetcher.Factory(context))
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "full_art"))
                    .maxSizeBytes(ArtworkPolicy.FULL_DISK_CACHE_BYTES)
                    .build()
            }
            .build()

    override fun onCreate() {
        super.onCreate()
        // Before any activity creates its window: window, splash and dialogs follow the Appearance setting, not the
        // phone (D-115). DataStore stays the source of truth; the collector below keeps the mirror current.
        NightModeSync.applyFromMirror(this)
        de.yurtemre.sonora.diagnostics.DiagnosticsLog.install(this)
        de.yurtemre.sonora.widget.WidgetStateStore.onProcessStart(this)
        // The audio chain is read once when the sink is built: register processors before any player exists.
        AudioChain.shared.register(ParametricEqProcessor.shared)
        AudioChain.shared.register(CrossfeedProcessor.shared) // after the EQ: gain, parametric EQ, crossfeed
        AudioChain.shared.register(
            TailLimiterProcessor.after(AudioChain.shared.gains, ParametricEqProcessor.shared, CrossfeedProcessor.shared),
        ) // tail soft-limiter: catches peaks from gain, EQ and crossfeed
        AudioChain.shared.register(SpectrumTapProcessor.shared) // last: the visualizer sees what is heard (D-100)
        startKoin {
            androidContext(this@SonoraApplication)
            modules(sharedModule, appModule, playbackModule)
        }
        // Artist and genre splitting is applied while grouping: feed the saved rules to the groupers, which regroup
        // (no rescan) whenever they change.
        val settings: SettingsRepository by inject()
        // The audio visualizer tap is part of the chain only while the setting is on (read when the sink is configured).
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            settings.settings.map { it.showVisualizer }.distinctUntilChanged().collect { SpectrumBus.shared.enabled = it }
        }
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            settings.settings.map { it.hiResOutput }.distinctUntilChanged().collect { HiResOutput.enabled = it }
        }
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            settings.settings.map { it.themeMode }.distinctUntilChanged().collect { mode ->
                NightModeSync.write(this@SonoraApplication, mode)
                NightModeSync.apply(this@SonoraApplication, mode)
            }
        }
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            settings.settings.map { it.artistSplitRules to it.genreSplitRules }.distinctUntilChanged()
                .collect { (artist, genre) -> SplitRules.update(artist, genre) }
        }
        // ListenBrainz was removed (D-107): erase a token, queue and switch left by an older version (idempotent, off the main thread).
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            LegacyListenBrainzCleanup(filesDir, settings).run()
        }
        // jaudiotagger in Android mode before any tag is read or written (D-121).
        de.yurtemre.sonora.shared.scan.Jaudiotagger.configure()
        // A tag write cut off by a crash or process death: put the original file back from its journaled backup (D-118).
        // Tag writes wait for it; files it can't settle by itself show up in Settings › Cleanup and files.
        de.yurtemre.sonora.platform.TagFileAccess.startRecovery(this, CoroutineScope(SupervisorJob() + Dispatchers.IO))
        // App shortcuts are there after an update without opening the app: the alarm receiver starts the process then.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { de.yurtemre.sonora.shortcuts.AppShortcuts.publish(this@SonoraApplication) }
        // Wake-up alarm: arm the next one again at every start (cheap and idempotent), e.g. after "force stop".
        val alarmScheduler: AlarmScheduler by inject()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { runCatching { alarmScheduler.reschedule() } }
        // Songs still to analyse, or without a ReplayGain tag and not measured yet (after any library sync, or at start):
        // queue the background scan, which waits for charging + idle. Switching both settings off cancels it. KEEP makes repeats harmless.
        val songDao: SongDao by inject()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            combine(settings.settings, songDao.observePendingAnalysis(), songDao.observePendingLoudness()) { on, songs, unmeasured ->
                (on.scanLoudness && songs > 0) to (on.measureLoudness && unmeasured > 0)
            }
                .distinctUntilChanged()
                .collect { (analyse, measure) ->
                    runCatching { if (analyse || measure) R128Scheduling.schedule(this@SonoraApplication) else R128Scheduling.cancelAutomatic(this@SonoraApplication) }
                        .onFailure { android.util.Log.w("SonoraAnalysis", "Song analysis not scheduled", it) }
                }
        }
    }
}
