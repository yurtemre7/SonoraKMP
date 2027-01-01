package de.yurtemre.sonora.testing

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import de.yurtemre.sonora.di.appModule
import de.yurtemre.sonora.playback.SpectrumBus
import de.yurtemre.sonora.playback.api.MfxUiState
import de.yurtemre.sonora.playback.RAW_PLAYBACK
import de.yurtemre.sonora.playback.RecordModeController
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.playback.api.PlayerUiState
import de.yurtemre.sonora.playback.api.QueueSnapshot
import de.yurtemre.sonora.playback.api.QueueUiState
import de.yurtemre.sonora.playback.api.SleepTimerUiState
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.di.sharedModule
import de.yurtemre.sonora.shared.library.PodcastRule
import de.yurtemre.sonora.shared.model.EqPreset
import de.yurtemre.sonora.shared.model.MfxPreset
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.BackgroundWork
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.SyncOutcome
import de.yurtemre.sonora.shared.settings.SettingsRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.error.ClosedScopeException
import org.koin.dsl.module
import org.koin.dsl.onClose
import java.io.File

fun testSong(id: Long, title: String) =
    Song(id = id, title = title, artist = "Artist $id", album = "Album", durationMs = 180_000, filePath = "/music/$id.mp3")

/** Cancelling can't stop work that is just creating something when Koin closes; that is no fault of the app, which never closes it. */
private val ignoreClosedKoin = CoroutineExceptionHandler { _, error ->
    if (generateSequence(error) { it.cause }.none { it is ClosedScopeException }) {
        CoroutineScope(Dispatchers.Unconfined).launch { throw error } // anything else still fails the test
    }
}

/**
 * Real shared module with an in-memory DB, a temp DataStore, an offline HTTP client and fake library/playback.
 * With [podcasts] the library leaves them out like the real one; else every song is music.
 */
fun startTestKoin(context: Context, songs: List<Song> = emptyList(), playback: PlaybackConnection = FakePlayback(), podcasts: Boolean = false) {
    stopKoin()
    NativeImages.warmUp()
    val dir = File(context.cacheDir, "koin-${System.nanoTime()}").apply { mkdirs() }
    startKoin {
        allowOverride(true)
        androidContext(context)
        modules(
            sharedModule,
            appModule,
            module {
                single<SonoraDatabase> {
                    Room.inMemoryDatabaseBuilder<SonoraDatabase>(context).setDriver(AndroidSQLiteDriver()).build()
                }
                single {
                    PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
                        File(dir, "settings.preferences_pb")
                    }
                }
                // The app's own scope ends with Koin: work still waiting in it would fail in the middle of a later test.
                single<CoroutineScope> { CoroutineScope(SupervisorJob() + Dispatchers.Default + ignoreClosedKoin) } onClose { it?.cancel() }
                single { HttpClient(MockEngine { respondError(HttpStatusCode.NotFound) }) { expectSuccess = false } }
                single<LibraryRepository> {
                    if (!podcasts) FakeLibrary(songs)
                    else FakeLibrary(songs, podcastRuleOf(get<SonoraDatabase>(), get()))
                }
                single<PlaybackConnection> { playback }
                single<PlaybackConnection>(RAW_PLAYBACK) { playback }
                single { RecordModeController(get(), get()) }
                single { SpectrumBus() }
            },
        )
    }
}

private fun podcastRuleOf(db: SonoraDatabase, settings: SettingsRepository): Flow<PodcastRule> =
    combine(db.podcastChoiceDao().observeAll(), settings.podcastMinutes) { rows, minutes -> PodcastRule(rows.associate { it.filePath to it.isPodcast }, minutes) }

class FakeLibrary(songs: List<Song>, podcastRule: Flow<PodcastRule>? = null) : LibraryRepository {
    private val all = MutableStateFlow(songs)
    private val hidden = MutableStateFlow(emptySet<Long>())
    override val allSongs: Flow<List<Song>> = combine(all, hidden) { list, ids -> list.filterNot { it.id in ids } }
    override val songs: Flow<List<Song>> =
        if (podcastRule == null) allSongs else combine(allSongs, podcastRule) { list, rule -> list.filterNot(rule::isPodcast) }
    override val podcasts: Flow<List<Song>> =
        if (podcastRule == null) flowOf(emptyList()) else combine(allSongs, podcastRule) { list, rule -> list.filter(rule::isPodcast) }
    override val artistImages: Flow<Map<String, String>> = flowOf(emptyMap())
    override val isSyncing: Flow<Boolean> = flowOf(false)
    override val backgroundWork: StateFlow<BackgroundWork?> = MutableStateFlow(null)
    override suspend fun getSong(id: Long) = all.value.firstOrNull { it.id == id }
    override suspend fun getSongByPath(filePath: String) = all.value.firstOrNull { it.filePath == filePath }
    /** How often the library was scanned. */
    var syncs = 0
        private set
    /** Set: a scan takes until this is done. */
    var scanning: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    override suspend fun sync(): SyncOutcome {
        syncs++
        scanning?.await()
        return SyncOutcome.Success(all.value.size, 0, emptyMap())
    }
    override suspend fun updateArtwork(artworkBySongId: Map<Long, String?>) {}
    override suspend fun updateSeedColor(songId: Long, seedColor: Int?) {}
    override suspend fun updateReplayGain(songs: List<Song>) {}
    override suspend fun updateTags(songId: Long, edit: de.yurtemre.sonora.shared.library.TagEdit) {}
    override suspend fun clearAll() { all.value = emptyList() }

    /** Like the real library, [songs] leaves hidden songs out while [getSong] still finds them. */
    fun hide(vararg ids: Long) { hidden.value = ids.toSet() }

    /** A scan or an edit changed one song. */
    fun change(id: Long, edit: (Song) -> Song) { all.value = all.value.map { if (it.id == id) edit(it) else it } }
}

class FakePlayback(current: Song? = null) : PlaybackConnection {
    override val player = MutableStateFlow(PlayerUiState(isConnected = true, currentSong = current))
    override val queue = MutableStateFlow(QueueUiState())
    override val sleepTimer = MutableStateFlow<SleepTimerUiState>(SleepTimerUiState.Inactive)
    override val mfx = MutableStateFlow(MfxUiState())
    override val positionMs: Flow<Long> = flowOf(0L)
    override fun playSong(song: Song, list: List<Song>, playlistId: String?) {}
    override fun playShuffled(list: List<Song>, playlistId: String?) {}
    override fun setShuffle(enabled: Boolean) {}
    override fun toggleShuffle() {}
    override fun cycleRepeat() {}
    override fun playNext(songs: List<Song>) {}
    override fun addToQueue(songs: List<Song>) {}
    override fun removeFromQueue(entryUid: Long) {}
    override fun moveQueueItem(entryUid: Long, aboveUid: Long?) {}
    override fun insertQueueItem(songId: Long, logicalIndex: Int) {}
    override fun skipToQueueItem(entryUid: Long) {}
    override fun play() {}
    override fun pause() {}
    override fun togglePlayPause() {}
    override fun skipToNext() {}
    override fun skipToPrevious() {}
    override fun seekTo(positionMs: Long) {}
    override fun seekBy(deltaMs: Long) {}
    override fun setUserVolume(volume: Float) {}
    override fun setCustomSpeed(speed: Float) {}
    override fun setCustomPitch(pitch: Float) {}
    override fun setMfxPreset(preset: MfxPreset) {}
    override fun setBassBoost(enabled: Boolean) {}
    override fun setWarmth(enabled: Boolean) {}
    override fun setLoFi(enabled: Boolean) {}
    override fun setCustomEqEnabled(enabled: Boolean) {}
    override fun setCustomEqBandGain(band: Int, gain: Float) {}
    override fun applyEqPreset(preset: EqPreset) {}
    override fun resetAllEffects() {}
    override fun closePlayer() {}
    override fun undoClosePlayer() {}
    override fun startSleepTimer(durationMs: Long, finishSong: Boolean, fadeSeconds: Int) {}
    override fun startSleepTimerTracks(count: Int, fadeSeconds: Int) {}
    override fun extendSleepTimer(deltaMs: Long) {}
    override fun cancelSleepTimer() {}
    override fun currentPositionMs(): Long = 0L
    override fun queueSnapshot(): QueueSnapshot? = null
    override fun setMirrorQueue(songs: List<Song>, index: Int, positionMs: Long, playWhenReady: Boolean, repeatOne: Boolean) {}
    override fun setMirrorRate(speed: Float, pitch: Float) {}
    override fun endMirror(snapshot: QueueSnapshot?) {}
}
