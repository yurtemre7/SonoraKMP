package de.yurtemre.sonora.alarm

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.ThemeColorSource
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.toUi
import de.yurtemre.sonora.ui.theme.SonoraTheme
import de.yurtemre.sonora.playback.api.PlaybackConnection
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.koin.android.ext.android.inject

/**
 * The alarm over the lock screen: the time, Snooze and Dismiss. Shown by the alarm notification's full-screen intent
 * (when the system allows it) or by tapping the notification; it closes itself as soon as nothing rings any more.
 */
class AlarmRingActivity : AppCompatActivity() {
    private val settingsRepository: SettingsRepository by inject()
    private val playback: PlaybackConnection by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            // The user's Appearance setting (mode, colour source, AMOLED), never the defaults: nothing is drawn until
            // it has loaded, so the first frame is not default-themed and then tweened.
            val settings by settingsRepository.settings.collectAsStateWithLifecycle<AppSettings?>(null)
            val songSeed by remember { playback.player.map { it.currentSong?.seedColor }.distinctUntilChanged() }
                .collectAsStateWithLifecycle(null)
            val s = settings ?: return@setContent
            // Album art: the playing song's seed, the chosen swatch as fallback (as in MainActivity); Custom: the swatch.
            val seed = when (s.themeColorSource) {
                ThemeColorSource.AlbumArt -> Color(songSeed ?: s.defaultThemeColor.toInt())
                ThemeColorSource.Custom -> Color(s.defaultThemeColor.toInt())
                else -> null
            }
            SonoraTheme(
                colorSource = s.themeColorSource.toUi(),
                themeMode = s.themeMode.toUi(),
                amoled = s.amoledDark,
                seedColor = seed,
            ) {
                RingScreen(
                    onSnooze = { send(AlarmService.ACTION_SNOOZE) },
                    onDismiss = { send(AlarmService.ACTION_DISMISS) },
                    onGone = { finish() },
                )
            }
        }
    }

    private fun send(action: String) {
        startService(Intent(this, AlarmService::class.java).setAction(action))
    }
}

@Composable
private fun RingScreen(onSnooze: () -> Unit, onDismiss: () -> Unit, onGone: () -> Unit) {
    val ringing by AlarmRingState.ringing.collectAsStateWithLifecycle()
    val alarm = ringing
    // Nothing rings (dismissed from the notification, timed out, or opened by mistake): close.
    LaunchedEffect(alarm == null) { if (alarm == null) onGone() }
    if (alarm == null) return
    RingContent(alarm, onSnooze, onDismiss)
}

@Composable
internal fun RingContent(alarm: RingingAlarm, onSnooze: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            // Held sideways there is no room for two rows of buttons. They always keep theirs; the text above scrolls.
            val low = maxHeight < 420.dp
            Column(
                Modifier.fillMaxSize().padding(if (low) 12.dp else 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(R.string.alarm_ringing_screen_label),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(if (low) 4.dp else 16.dp))
                    Text(
                        AlarmFormat.time(context, alarm.hour, alarm.minute),
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (alarm.label.isNotBlank()) {
                        Spacer(Modifier.height(if (low) 4.dp else 8.dp))
                        Text(alarm.label, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    }
                }
                Spacer(Modifier.height(if (low) 12.dp else 48.dp))
                val snooze = @Composable { modifier: Modifier ->
                    FilledTonalButton(onSnooze, modifier.heightIn(min = 64.dp)) {
                        Text(stringResource(R.string.alarm_ring_snooze_for, alarm.snoozeMinutes), style = MaterialTheme.typography.titleMedium)
                    }
                }
                val dismiss = @Composable { modifier: Modifier ->
                    Button(onDismiss, modifier.heightIn(min = 64.dp)) {
                        Text(stringResource(R.string.alarm_action_dismiss), style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (low) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        snooze(Modifier.weight(1f))
                        dismiss(Modifier.weight(1f))
                    }
                } else {
                    snooze(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(12.dp))
                    dismiss(Modifier.fillMaxWidth())
                }
            }
        }
    }
}
