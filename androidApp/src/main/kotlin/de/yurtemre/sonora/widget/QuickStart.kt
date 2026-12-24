package de.yurtemre.sonora.widget

import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import android.os.Build
import androidx.annotation.StringRes
import de.yurtemre.sonora.R
import de.yurtemre.sonora.playback.SonoraPlaybackService
import de.yurtemre.sonora.shared.library.JumpBackIn
import de.yurtemre.sonora.shared.library.JumpBackItem
import de.yurtemre.sonora.shared.library.WeeklyMixRepository
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.FavoritesRepository
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import kotlinx.coroutines.flow.first
import kotlinx.datetime.TimeZone

/** What a tap on the Quick start and Jump back in widgets plays, handled by [SonoraPlaybackService]. */
enum class QuickStart(val action: String, val shuffled: Boolean, @param:StringRes val nothing: Int) {
    ShuffleAll("de.yurtemre.sonora.widget.SHUFFLE_ALL", shuffled = true, R.string.widget_start_no_songs),
    Favorites("de.yurtemre.sonora.widget.PLAY_FAVORITES", shuffled = true, R.string.widget_start_no_favorites),
    WeeklyMix("de.yurtemre.sonora.widget.PLAY_WEEKLY_MIX", shuffled = false, R.string.widget_start_no_songs),
    Album("de.yurtemre.sonora.widget.PLAY_ALBUM", shuffled = false, R.string.widget_start_album_gone),
    ;

    /** [slot] tells the intents of several albums apart. */
    fun pendingIntent(context: Context, album: JumpBackItem? = null, slot: Int = 0): PendingIntent {
        val intent = Intent(context, SonoraPlaybackService::class.java).setAction(action)
        if (album != null) intent.putExtra(EXTRA_ALBUM, album.albumName).putExtra(EXTRA_ALBUM_ARTIST, album.albumArtist)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) PendingIntent.getForegroundService(context, slot, intent, flags)
        else PendingIntent.getService(context, slot, intent, flags)
    }

    companion object {
        const val EXTRA_ALBUM = "album"
        const val EXTRA_ALBUM_ARTIST = "album_artist"
        fun from(action: String?): QuickStart? = entries.firstOrNull { it.action == action }
    }
}

/** The songs behind a [QuickStart] at the time of the tap; empty when there is nothing to play. */
class QuickStartSongs(
    private val library: LibraryRepository,
    private val favorites: FavoritesRepository,
    private val weeklyMix: WeeklyMixRepository,
) {
    suspend fun of(start: QuickStart, album: String?, albumArtist: String?): List<Song> = when (start) {
        QuickStart.ShuffleAll -> library.songs.first()
        QuickStart.Favorites -> favorites.favoriteSongs.first().let { favs -> library.songs.first().filter { it.id in favs } }
        QuickStart.WeeklyMix -> {
            val zone = TimeZone.currentSystemDefault()
            weeklyMix.refreshIfNeeded(zone) // a new week starts with whichever comes first: the app or this tap
            weeklyMix.state(zone).first().songs
        }
        QuickStart.Album -> JumpBackIn.albumSongs(library.songs.first(), album.orEmpty(), albumArtist.orEmpty())
    }
}
