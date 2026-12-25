package de.yurtemre.sonora.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.JumpBackIn
import de.yurtemre.sonora.shared.library.JumpBackItem
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.ui.format.withAppLocale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

/** "Jump back in" widget (WID-08): the albums played last, as on Home; a tap plays the album. */
class JumpBackWidgetProvider : AppWidgetProvider(), KoinComponent {
    override fun onEnabled(context: Context) = JumpBackWidget.onPlacedChanged()
    override fun onDisabled(context: Context) = JumpBackWidget.onPlacedChanged()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) = draw(context, appWidgetIds)

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        draw(context, intArrayOf(appWidgetId))

    private fun draw(context: Context, ids: IntArray) {
        val pending: PendingResult? = goAsync()
        scope.launch {
            try {
                JumpBackWidget.refresh(context, get(), get(), ids)
            } catch (e: Exception) {
                Log.w("JumpBackWidget", "Widget render failed", e)
            } finally {
                pending?.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** How much of the widget fits a size in dp. */
internal data class JumpBackLayout(val columns: Int, val coverDp: Int, val header: Boolean, val artist: Boolean) {
    companion object {
        const val MAX_COLUMNS = 4
        private const val PADDING = 24
        private const val GAP = 8
        private const val MIN_COVER = 64
        private const val MAX_COVER = 112
        private const val ALBUM_GAP = 4
        // Line heights at normal text size (12, 11 and 14 sp).
        private const val ALBUM = 18
        private const val ARTIST = 17
        private const val HEADER = 22

        fun of(widthDp: Int, heightDp: Int, fontScale: Float = 1f): JumpBackLayout {
            val width = widthDp.coerceAtMost(1_000) - PADDING
            val height = heightDp.coerceAtMost(1_000) - PADDING
            val columns = ((width + GAP) / (MIN_COVER + GAP)).coerceIn(2, MAX_COLUMNS)
            val cover = ((width - GAP * (columns - 1)) / columns).coerceAtMost(MAX_COVER)
            // The covers come first, then the artist, then the header.
            fun texts(lines: Int) = ALBUM_GAP + (lines * fontScale).toInt()
            val artist = height >= cover + texts(ALBUM + ARTIST)
            val header = height >= cover + texts(ALBUM + ARTIST + HEADER)
            return JumpBackLayout(columns, cover.coerceAtMost(height - texts(ALBUM)).coerceAtLeast(24), header, artist)
        }
    }
}

object JumpBackWidget {
    /** Longest side of a cover bitmap; four of them stay small enough for one update. */
    private const val COVER_MAX_PX = 240

    /** Counts up when the first widget was placed or the last one removed. */
    private val placedChanges = MutableStateFlow(0)
    internal fun onPlacedChanged() = placedChanges.update { it + 1 }

    /**
     * Redraws the widgets whenever the albums change. Runs in the playback service: nothing changes without it.
     * Without a widget it follows only [placedChanges].
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun follow(context: Context, library: LibraryRepository, stats: StatsRepository) {
        val app = context.applicationContext
        placedChanges.map { ids(app).isNotEmpty() }.distinctUntilChanged().flatMapLatest { placed ->
            if (!placed) emptyFlow()
            else combine(library.songs, stats.snapshot) { songs, snapshot -> JumpBackIn.recentAlbums(songs, snapshot, JumpBackLayout.MAX_COLUMNS) }
        }.distinctUntilChanged().flowOn(Dispatchers.Default).collect { albums ->
            runCatching { render(app, ids(app), albums) }.onFailure { Log.w("JumpBackWidget", "Widget render failed", it) }
        }
    }

    /** Draws [only] these widgets, or all, with what is in the library now. */
    suspend fun refresh(context: Context, library: LibraryRepository, stats: StatsRepository, only: IntArray? = null) {
        val app = context.applicationContext
        val ids = only ?: ids(app)
        if (ids.isEmpty()) return
        render(app, ids, JumpBackIn.recentAlbums(library.songs.first(), stats.currentSnapshot(), JumpBackLayout.MAX_COLUMNS))
    }

    private fun ids(context: Context): IntArray =
        AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, JumpBackWidgetProvider::class.java)) ?: IntArray(0)

    internal fun render(context: Context, ids: IntArray, albums: List<JumpBackItem>) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val localized = context.withAppLocale()
        for (id in ids) {
            val options = manager.getAppWidgetOptions(id)
            val layout = JumpBackLayout.of(
                options.dp(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), options.dp(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT),
                context.resources.configuration.fontScale,
            )
            val views = RemoteViews(context.packageName, R.layout.widget_jump_back)
            views.setTextViewText(R.id.jump_header, localized.getString(R.string.home_jump_back_in))
            views.setTextViewText(R.id.jump_empty, localized.getString(R.string.jumpback_empty_subtitle))
            views.setOnClickPendingIntent(android.R.id.background, WidgetActions.openApp(context))
            views.show(R.id.jump_header, layout.header)
            views.show(R.id.jump_empty, albums.isEmpty())
            views.show(R.id.jump_row, albums.isNotEmpty())
            views.removeAllViews(R.id.jump_row)
            albums.take(layout.columns).forEachIndexed { slot, album ->
                val cell = RemoteViews(context.packageName, R.layout.widget_jump_back_cell)
                cell.setImageViewBitmap(R.id.jump_cover, cover(context, album, layout.coverDp))
                cell.setTextViewText(R.id.jump_album, album.albumName)
                cell.setTextViewText(R.id.jump_artist, album.albumArtist)
                cell.show(R.id.jump_artist, layout.artist)
                cell.setContentDescription(R.id.jump_cell, localized.getString(R.string.home_jump_play_cd, album.albumName))
                cell.setOnClickPendingIntent(R.id.jump_cell, QuickStart.Album.pendingIntent(context, album, slot))
                views.addView(R.id.jump_row, cell)
            }
            manager.updateAppWidget(id, views)
        }
    }

    private fun RemoteViews.show(id: Int, visible: Boolean) = setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)

    /** The album cover, or its initial on the placeholder colour; its density makes it [sizeDp] on screen. */
    private fun cover(context: Context, album: JumpBackItem, sizeDp: Int): Bitmap {
        val metrics = context.resources.displayMetrics
        val full = (sizeDp * metrics.density).toInt()
        val px = full.coerceAtMost(COVER_MAX_PX)
        val scale = px.toFloat() / full
        val radius = context.resources.getDimension(R.dimen.widget_art_radius) * scale
        val bitmap = album.coverSong.artworkPath?.let { WidgetRenderer.loadRoundedArt(it, px, px, radius) }
            ?: initial(context, album.albumName, px, radius)
        return bitmap.apply { density = (metrics.densityDpi * scale).toInt() }
    }

    private fun initial(context: Context, name: String, px: Int, radius: Float): Bitmap {
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColorCompat(R.color.widget_placeholder) }
        canvas.drawRoundRect(0f, 0f, px.toFloat(), px.toFloat(), radius, radius, paint)
        paint.color = context.getColorCompat(R.color.widget_on_placeholder)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = px * 0.45f
        paint.isFakeBoldText = true
        val letter = name.trim().let { if (it.isEmpty()) "" else it.substring(0, it.offsetByCodePoints(0, 1)) }.uppercase()
        canvas.drawText(letter, px / 2f, px / 2f - (paint.ascent() + paint.descent()) / 2, paint)
        return bitmap
    }

    private fun Context.getColorCompat(id: Int) = androidx.core.content.ContextCompat.getColor(this, id)
}
