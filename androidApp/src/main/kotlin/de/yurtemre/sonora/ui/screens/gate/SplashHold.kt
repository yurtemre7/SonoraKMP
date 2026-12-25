package de.yurtemre.sonora.ui.screens.gate

/**
 * Keeps the splash screen until the app can draw its real first frame: the settings (theme, start page) are read and
 * the gate knows where to go. Never longer than [MAX_MS], so a slow start or an error still shows.
 */
internal class SplashHold(private val now: () -> Long) {
    private val start = now()
    private var settingsLoaded = false
    private var gateDecided = false

    fun onSettingsLoaded() { settingsLoaded = true }

    fun onGateDecided() { gateDecided = true }

    /** Asked before every frame. */
    fun keep(): Boolean = !(settingsLoaded && gateDecided) && now() - start < MAX_MS

    companion object {
        const val MAX_MS = 1_000L
    }
}
