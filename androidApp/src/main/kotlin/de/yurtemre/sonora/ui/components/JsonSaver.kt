package de.yurtemre.sonora.ui.components

import androidx.compose.runtime.saveable.Saver
import kotlinx.serialization.json.Json

/** Keeps a serializable value in `rememberSaveable`, so it survives turning the phone. */
internal inline fun <reified T> jsonSaver(): Saver<T, String> = Saver(
    save = { Json.encodeToString(it) },
    restore = { runCatching { Json.decodeFromString<T>(it) }.getOrNull() },
)
