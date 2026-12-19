package de.yurtemre.sonora.lookup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

/** The notification's Stop: same as Stop on the screen (the run is marked stopped, then the job is cancelled). */
class AlbumLookupStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val controller = GlobalContext.getOrNull()?.getOrNull<AlbumLookupController>()
        if (controller == null) {
            AlbumLookupScheduling.cancel(context)
            AlbumLookupNotifier.cancel(context)
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                controller.stop()
            } finally {
                pending.finish()
            }
        }
    }
}
