package de.yurtemre.sonora.ui.navigation

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Opens Settings > Online features from places that have no navigation of their own (bottom sheets). Provided by
 * the app shell; the default does nothing.
 */
val LocalOpenOnlineSettings = staticCompositionLocalOf<() -> Unit> { {} }
