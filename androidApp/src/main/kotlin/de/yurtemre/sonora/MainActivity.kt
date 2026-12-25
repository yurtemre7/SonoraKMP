package de.yurtemre.sonora

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import de.yurtemre.sonora.alarm.AlarmRingActivity
import de.yurtemre.sonora.alarm.AlarmRingState
import de.yurtemre.sonora.devicesync.DEVICE_SYNC_WARMUP_DELAY_MS
import de.yurtemre.sonora.devicesync.DeviceSyncDiscoveryHub
import de.yurtemre.sonora.devicesync.runDiscoveryWarmup
import de.yurtemre.sonora.jam.JamDiscoveryHub
import de.yurtemre.sonora.jam.runJamWarmup
import de.yurtemre.sonora.permissions.MediaPermissions
import de.yurtemre.sonora.shortcuts.AppShortcuts
import de.yurtemre.sonora.shortcuts.LaunchAction
import de.yurtemre.sonora.widget.JumpBackWidget
import de.yurtemre.sonora.widget.QuickStartWidgetProvider
import de.yurtemre.sonora.files.QuietLibraryScan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.ThemeColorSource
import de.yurtemre.sonora.shared.model.ThemeModeSetting
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.components.DisplayPrefs
import de.yurtemre.sonora.ui.components.LocalAudioPlaying
import de.yurtemre.sonora.ui.components.LocalDisplayPrefs
import de.yurtemre.sonora.playback.RecordModeController
import de.yurtemre.sonora.ui.navigation.LibraryTab
import de.yurtemre.sonora.ui.navigation.SonoraAppShell
import de.yurtemre.sonora.ui.screens.gate.GateHost
import de.yurtemre.sonora.ui.screens.gate.SplashHold
import de.yurtemre.sonora.ui.theme.SonoraTheme
import de.yurtemre.sonora.ui.theme.ThemeColorSourceUi
import de.yurtemre.sonora.ui.theme.ThemeModeUi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject

/** AppCompatActivity for per-app language (L10N-03). Hosts the startup gate (UI-01) → onboarding → shell. */
class MainActivity : AppCompatActivity() {
    private val settingsRepository: SettingsRepository by inject()
    private val playback: PlaybackConnection by inject()
    private val jamDiscovery: JamDiscoveryHub by inject()
    private val deviceSyncDiscovery: DeviceSyncDiscoveryHub by inject()
    private val recordMode: RecordModeController by inject()
    private val quietScan: QuietLibraryScan by inject()

    /** The app shortcut that opened the app, until the shell has followed it. */
    private val launchAction = MutableStateFlow<LaunchAction?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchAction.value = LaunchAction.from(intent)
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = SplashHold(SystemClock::uptimeMillis)
        installSplashScreen().setKeepOnScreenCondition(splash::keep)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Not after a rotation or a restored process: the intent is still the shortcut's, but it was followed long ago.
        if (savedInstanceState == null) launchAction.value = LaunchAction.from(intent)
        lifecycleScope.launch(Dispatchers.Default) { // also runs again after a change of the app language
            AppShortcuts.publish(applicationContext)
            QuickStartWidgetProvider.updateAll(applicationContext)
            JumpBackWidget.refresh(applicationContext, get(), get())
        }
        recordMode.start() // follows the queue for "Play as record" (Side A/B label, flip card)
        // Optional (Settings › Connect and share › Find nearby devices in the background): look for Jams and device sync senders
        // while the app is open, so both screens are already full. One setting, one search per service type; device
        // sync starts a moment after the Jam so the Jam's NSD operations come first (D-99).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                quietScan.start()
                // Without the notification permission, a ringing alarm has no other Snooze and Dismiss.
                launch {
                    AlarmRingState.ringing.map { it?.alarmId }.distinctUntilChanged().filterNotNull().collect {
                        startActivity(Intent(this@MainActivity, AlarmRingActivity::class.java))
                    }
                }
                launch {
                    runJamWarmup(
                        enabled = settingsRepository.settings.map { it.jamWarmDiscovery },
                        localNetworkAllowed = { MediaPermissions.hasLocalNetwork(this@MainActivity) },
                        warm = jamDiscovery::warm,
                    )
                }
                launch {
                    runDiscoveryWarmup(
                        enabled = settingsRepository.settings.map { it.jamWarmDiscovery },
                        localNetworkAllowed = { MediaPermissions.hasLocalNetwork(this@MainActivity) },
                        warm = deviceSyncDiscovery::warm,
                        startDelayMs = DEVICE_SYNC_WARMUP_DELAY_MS,
                    )
                }
            }
        }
        setContent {
            // null until the first real emission: the shell captures defaultTab/startOnHome once, so it waits for it.
            val loadedSettings: AppSettings? by settingsRepository.settings.collectAsStateWithLifecycle<AppSettings?>(null)
            val settings = loadedSettings ?: AppSettings()
            val loaded = loadedSettings != null
            SideEffect { if (loaded) splash.onSettingsLoaded() }
            val windowSize = calculateWindowSizeClass(this)
            val audioPlaying by remember { playback.player.map { it.isPlaying }.distinctUntilChanged() }
                .collectAsStateWithLifecycle(false)
            val songSeed by remember { playback.player.map { it.currentSong?.seedColor }.distinctUntilChanged() }
                .collectAsStateWithLifecycle(remember { playback.player.value.currentSong?.seedColor })
            // Album art: the current song's seed, the chosen swatch as fallback; Custom: the chosen swatch.
            val seed = when (settings.themeColorSource) {
                ThemeColorSource.AlbumArt -> Color(songSeed ?: settings.defaultThemeColor.toInt())
                ThemeColorSource.Custom -> Color(settings.defaultThemeColor.toInt())
                else -> null
            }
            SonoraTheme(
                colorSource = settings.themeColorSource.toUi(),
                themeMode = settings.themeMode.toUi(),
                amoled = settings.amoledDark,
                seedColor = seed,
                loaded = loaded,
            ) {
                val prefs = DisplayPrefs(
                    settings.filterTitleFeatures,
                    settings.filterTitleArtist,
                    settings.filterTitleVideoTags,
                    settings.preferLocalArtistImages,
                    settings.nowPlayingActions,
                    settings.seekbarStyle,
                    settings.swipeRightAction,
                    settings.swipeLeftAction,
                )
                CompositionLocalProvider(LocalDisplayPrefs provides prefs, LocalAudioPlaying provides audioPlaying) {
                    GateHost(onDecided = splash::onGateDecided) {
                        if (loaded) SonoraAppShell(
                            windowSize = windowSize,
                            defaultTab = LibraryTab.fromStartPage(settings.defaultStartPage),
                            startOnHome = settings.startOnHome,
                            launchAction = launchAction.collectAsStateWithLifecycle().value,
                            onLaunchActionDone = { launchAction.value = null },
                        )
                    }
                }
            }
        }
    }
}

internal fun ThemeColorSource.toUi() = when (this) {
    ThemeColorSource.Afterglow -> ThemeColorSourceUi.Sleeve
    ThemeColorSource.Greenery -> ThemeColorSourceUi.Greenery
    ThemeColorSource.Sakura -> ThemeColorSourceUi.Sakura
    ThemeColorSource.Lagoon -> ThemeColorSourceUi.Lagoon
    ThemeColorSource.Ultraviolet -> ThemeColorSourceUi.Ultraviolet
    ThemeColorSource.Cassette -> ThemeColorSourceUi.Cassette
    ThemeColorSource.Glacier -> ThemeColorSourceUi.Glacier
    ThemeColorSource.Merlot -> ThemeColorSourceUi.Merlot
    ThemeColorSource.Mono -> ThemeColorSourceUi.Mono
    ThemeColorSource.System -> ThemeColorSourceUi.System
    ThemeColorSource.AlbumArt -> ThemeColorSourceUi.AlbumArt
    ThemeColorSource.Custom -> ThemeColorSourceUi.Custom
}

internal fun ThemeModeSetting.toUi() = when (this) {
    ThemeModeSetting.System -> ThemeModeUi.System
    ThemeModeSetting.Light -> ThemeModeUi.Light
    ThemeModeSetting.Dark -> ThemeModeUi.Dark
}
