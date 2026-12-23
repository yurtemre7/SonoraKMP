package de.yurtemre.sonora.lyrics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

/** *Stop* and *Try now* in the lyrics download's notifications: the same as in Settings. */
class BatchLyricsActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val controller = GlobalContext.getOrNull()?.getOrNull<BatchLyricsController>() ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    STOP -> controller.stop()
                    TRY_NOW -> controller.tryNow()
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val STOP = "de.yurtemre.sonora.lyrics.STOP"
        const val TRY_NOW = "de.yurtemre.sonora.lyrics.TRY_NOW"
    }
}
