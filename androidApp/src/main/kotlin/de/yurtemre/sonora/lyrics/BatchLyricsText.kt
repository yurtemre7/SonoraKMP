package de.yurtemre.sonora.lyrics

import android.content.Context
import android.content.res.Resources
import android.text.format.DateFormat
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.format.DateFormats
import de.yurtemre.sonora.ui.format.appLocale
import java.time.Instant

/** What a lyrics download says about itself, the same in Settings and in its notifications. */
object BatchLyricsText {
    fun progress(res: Resources, run: LyricsRun): String =
        res.getString(R.string.batch_lyrics_progress, run.position, run.total, run.found)

    fun waiting(res: Resources, run: LyricsRun): String =
        res.getString(if (run.mobileData) R.string.batch_lyrics_waiting_network else R.string.batch_lyrics_waiting_wifi)

    fun paused(context: Context, run: LyricsRun): String =
        context.getString(R.string.batch_lyrics_paused, time(context, run.pausedUntilMs ?: 0))

    fun time(context: Context, atMs: Long): String =
        DateFormats.time(Instant.ofEpochMilli(atMs), context.appLocale(), DateFormat.is24HourFormat(context))

    fun summary(res: Resources, run: LyricsRun): String {
        val counts = if (run.failed > 0) {
            res.getString(R.string.batch_lyrics_summary_with_failed, run.found, run.notFound, run.failed)
        } else {
            res.getString(R.string.batch_lyrics_summary, run.found, run.notFound)
        }
        return when (run.end) {
            LyricsRunEnd.Stopped -> res.getString(R.string.batch_lyrics_summary_stopped, counts)
            LyricsRunEnd.Disabled -> res.getString(R.string.batch_lyrics_summary_disabled, counts)
            LyricsRunEnd.Failed -> res.getString(R.string.batch_lyrics_summary_errors, counts)
            LyricsRunEnd.Finished, null -> counts
        }
    }
}
