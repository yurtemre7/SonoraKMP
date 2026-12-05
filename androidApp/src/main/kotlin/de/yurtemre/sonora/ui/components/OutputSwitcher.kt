package de.yurtemre.sonora.ui.components

import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import android.util.Log

/**
 * Opens the system media output picker (ROADMAP 27). Android 14+ has a real one
 * ([MediaRouter2.showSystemOutputSwitcher]); Android 10 to 13 get the system volume panel, which lists the outputs;
 * older versions have nothing comparable, so [isAvailable] is false and the Now Playing button stays hidden.
 */
object OutputSwitcher {
    enum class Plan { SystemSwitcher, VolumePanel, None }

    /** Pure decision, so it can be unit tested: which mechanism applies for [sdk] and whether the panel resolves. */
    fun plan(sdk: Int, volumePanelResolves: Boolean): Plan = when {
        sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> Plan.SystemSwitcher
        sdk >= Build.VERSION_CODES.Q && volumePanelResolves -> Plan.VolumePanel
        else -> Plan.None
    }

    private fun panelIntent() = Intent(Settings.Panel.ACTION_VOLUME)

    private fun panelResolves(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            panelIntent().resolveActivity(context.packageManager) != null

    private fun planFor(context: Context) = plan(Build.VERSION.SDK_INT, panelResolves(context))

    fun isAvailable(context: Context): Boolean = planFor(context) != Plan.None

    /** Shows the picker; false when nothing could be opened. */
    fun show(context: Context): Boolean {
        val plan = planFor(context)
        if (plan == Plan.SystemSwitcher && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val shown = runCatching { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }.getOrDefault(false)
            if (shown) return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && panelResolves(context)) {
            return try {
                context.startActivity(panelIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (e: Exception) {
                Log.w("OutputSwitcher", "Volume panel did not open", e)
                false
            }
        }
        return false
    }
}
