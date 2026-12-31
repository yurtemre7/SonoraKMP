package de.yurtemre.sonora.platform

import android.app.Activity
import android.content.Context
import android.content.Intent
import coil3.SingletonImageLoader
import de.yurtemre.sonora.alarm.AlarmScheduler
import de.yurtemre.sonora.devicesync.FingerprintCache
import de.yurtemre.sonora.diagnostics.DiagnosticsLog
import de.yurtemre.sonora.locale.AppLocales
import de.yurtemre.sonora.lookup.AlbumLookupNotifier
import de.yurtemre.sonora.lookup.AlbumLookupScheduling
import de.yurtemre.sonora.lyrics.BatchLyricsController
import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.db.ArtistImageDao
import de.yurtemre.sonora.shared.metadata.FileAlbumReviewStore
import de.yurtemre.sonora.shared.model.AppLocale
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.shared.repo.api.CueRepository
import de.yurtemre.sonora.shared.repo.api.LinerNoteRepository
import de.yurtemre.sonora.shared.repo.api.PodcastRepository
import de.yurtemre.sonora.shared.repo.api.SongShapeRepository
import de.yurtemre.sonora.shared.repo.api.RatingsRepository
import de.yurtemre.sonora.shared.repo.api.SmartPlaylistRepository
import de.yurtemre.sonora.shared.repo.api.SongEffectsRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.scan.LyricsFiles
import de.yurtemre.sonora.shared.settings.PlaybackStateStore
import de.yurtemre.sonora.shared.settings.RememberedPositionStore
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.widget.JumpBackWidget
import de.yurtemre.sonora.widget.WidgetRenderer
import de.yurtemre.sonora.widget.WidgetState
import de.yurtemre.sonora.widget.WidgetStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * SET-08 full wipe (FIX D-01): stops playback, clears the saved session, DataStore, every Room table, covers,
 * embedded art, caches (incl. Coil), widget state, persisted folder grants, the album lookup's review list and the
 * per-app locale.
 * Call [restart] afterwards; with `onboarding_completed` gone the gate routes to onboarding.
 */
class AppWiper(
    private val context: Context,
    private val playback: PlaybackConnection,
    private val settings: SettingsRepository,
    private val playbackState: PlaybackStateStore,
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val favorites: FavoritesRepository,
    private val stats: StatsRepository,
    private val artistImages: ArtistImageDao,
    private val ratings: RatingsRepository,
    private val songEffects: SongEffectsRepository,
    private val smartPlaylists: SmartPlaylistRepository,
    private val cues: CueRepository,
    private val linerNotes: LinerNoteRepository,
    private val podcasts: PodcastRepository,
    private val songShapes: SongShapeRepository,
    private val lyricsDownload: BatchLyricsController,
    private val positions: RememberedPositionStore,
    private val fingerprints: FingerprintCache,
) {
    suspend fun wipe() {
        withContext(Dispatchers.Main) { playback.closePlayer() }
        withContext(Dispatchers.IO) {
            playbackState.clear()
            settings.edit { it.clear() }
            playlists.clearAll()
            favorites.clearAll()
            stats.reset()
            artistImages.clearAll()
            ratings.clearAll()
            songEffects.clearAll()
            cues.clearAll()
            linerNotes.clearAll()
            podcasts.clearAll()
            songShapes.clearMarks()
            smartPlaylists.clearAll()
            library.clearAll()

            val app = context.applicationContext
            AlarmScheduler.wipe(app) // alarms file + the armed system alarm
            File(app.filesDir, "playlist_covers").deleteRecursively()
            File(app.filesDir, "embedded_art").deleteRecursively()
            lyricsDownload.clear() // before the lyrics below, so the job cannot add new ones
            // What Device sync remembers of each sender holds notes and diary rows, and would keep wiped data from coming back.
            File(app.filesDir, "device_sync/peers").deleteRecursively()
            fingerprints.clear() // file paths
            // Names and addresses of phones this one was connected to, for Device sync and Jam.
            File(app.filesDir, REMEMBERED_SYNC).delete()
            File(app.filesDir, REMEMBERED_JAM).delete()
            File(app.filesDir, "artist_images").deleteRecursively()
            // A new identity too: other phones have counted this one's plays so far and would take new ones for old.
            File(app.filesDir, "device_sync/device_id").delete()
            // Lyrics kept in the app: fetched LRCLIB copies, hidden-lyrics marks and the has_lyrics facts cache.
            File(app.filesDir, LyricsFiles.FETCHED_DIR).deleteRecursively()
            File(app.filesDir, LyricsFiles.HIDDEN).delete()
            File(app.filesDir, LyricsFiles.FLAGS).delete()
            // Batch album lookup (D-118): stop a running job, then drop the review list, run cursor and previews.
            AlbumLookupScheduling.cancel(app)
            AlbumLookupNotifier.cancel(app)
            File(app.filesDir, FileAlbumReviewStore.DIR).deleteRecursively()
            // Kept on purpose: `trash` (Recently deleted, music of the owner; the confirmation says so), and `tag_journal` (D-118) holds backups of the owner's music files from tag writes that were
            // cut off. Recovery settles them at the next start (restore, drop, or ask in Settings › Cleanup and files); wiping
            // them here could leave a half-written file with no way back. Settled backups go aside and expire in 30 days.
            // `move_journal` likewise: it brings songs of an interrupted move back together.
            app.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            SingletonImageLoader.get(app).let { loader ->
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
            }
            app.contentResolver.persistedUriPermissions.forEach { perm ->
                runCatching {
                    app.contentResolver.releasePersistableUriPermission(
                        perm.uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            (if (perm.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0),
                    )
                }
            }
            WidgetStateStore.save(app, WidgetState.EMPTY)
            WidgetRenderer.renderAsync(app)
            JumpBackWidget.refresh(app, library, stats)
        }
        // Last: closing the player may still have noted a position or a log line.
        withContext(Dispatchers.Main) { positions.clear() }
        DiagnosticsLog.clearAll()
        withContext(Dispatchers.Main) { AppLocales.apply(AppLocale.System) }
    }

    companion object {
        /** Under `filesDir`: the devices of `RememberedPeers`. */
        const val REMEMBERED_SYNC = "remembered_sync.txt"
        const val REMEMBERED_JAM = "remembered_jam.txt"

        /** Relaunches the task from the launcher activity so the gate re-reads the (now empty) settings. */
        fun restart(activity: Activity) {
            val intent = activity.packageManager.getLaunchIntentForPackage(activity.packageName) ?: return
            activity.startActivity(Intent.makeRestartActivityTask(intent.component))
            activity.finish()
        }
    }
}
