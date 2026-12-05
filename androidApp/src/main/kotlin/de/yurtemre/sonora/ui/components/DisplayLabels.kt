package de.yurtemre.sonora.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.Placeholders as SharedPlaceholders

/**
 * Display-time localization of the "unknown" placeholders (D8). Stored data keeps empty strings (or the legacy
 * English literal); screens show these instead of the raw value.
 */
@Composable
fun displayArtist(artist: String?): String =
    if (SharedPlaceholders.isUnknownArtist(artist)) stringResource(R.string.unknown_artist) else artist!!.trim()

@Composable
fun displayAlbum(album: String?): String =
    if (SharedPlaceholders.isUnknownAlbum(album)) stringResource(R.string.unknown_album) else album!!.trim()
