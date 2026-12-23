package de.yurtemre.sonora.ui.screens.settings.appearance

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.PlayerBackdrop
import de.yurtemre.sonora.ui.components.backdrop.BlurSupported
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow

/**
 * Now Playing background setting: one card per [PlayerBackdrop], each drawn by the real backdrop (still frame) over
 * the current song's cover, plus a line about the selected one and a hint that it also applies to lyrics.
 */
@Composable
internal fun BackdropPicker(selected: PlayerBackdrop, art: PreviewArt, onSelect: (PlayerBackdrop) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        SettingsRow(stringResource(R.string.settings_backdrop_title), icon = Icons.Rounded.Wallpaper)
        val simplified = stringResource(R.string.settings_backdrop_simplified)
        val new = stringResource(R.string.badge_new)
        LazyRow(
            modifier = Modifier.selectableGroup(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(PlayerBackdrop.entries, key = { it.storageName }) { backdrop ->
                PreviewCard(
                    label = stringResource(backdrop.labelRes),
                    selected = backdrop == selected,
                    onClick = { onSelect(backdrop) },
                    badge = if (backdrop == PlayerBackdrop.Poster) new else null,
                    caption = if (!BlurSupported && backdrop.needsBlur) simplified else null,
                ) {
                    PreviewBackdrop(backdrop, art) {
                        Box(Modifier.fillMaxSize().clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                            PreviewCover(Modifier.size(PREVIEW_COVER), art.artworkPath)
                        }
                    }
                }
            }
        }
        AnimatedContent(selected, label = "backdropDesc") { backdrop ->
            SettingsNote(stringResource(backdrop.descRes))
        }
        SettingsNote(stringResource(R.string.settings_backdrop_hint))
    }
}

/** Backdrops that rely on RenderEffect blur and fall back to a simpler look below Android 12. */
private val PlayerBackdrop.needsBlur: Boolean get() = when (this) {
    PlayerBackdrop.Blur, PlayerBackdrop.Poster, PlayerBackdrop.Aurora, PlayerBackdrop.Duotone -> true
    PlayerBackdrop.Tint, PlayerBackdrop.Mesh -> false
}

internal val PlayerBackdrop.labelRes: Int get() = when (this) {
    PlayerBackdrop.Tint -> R.string.backdrop_tint
    PlayerBackdrop.Blur -> R.string.backdrop_blur
    PlayerBackdrop.Poster -> R.string.backdrop_poster
    PlayerBackdrop.Mesh -> R.string.backdrop_mesh
    PlayerBackdrop.Aurora -> R.string.backdrop_aurora
    PlayerBackdrop.Duotone -> R.string.backdrop_duotone
}

internal val PlayerBackdrop.descRes: Int get() = when (this) {
    PlayerBackdrop.Tint -> R.string.backdrop_tint_desc
    PlayerBackdrop.Blur -> R.string.backdrop_blur_desc
    PlayerBackdrop.Poster -> R.string.backdrop_poster_desc
    PlayerBackdrop.Mesh -> R.string.backdrop_mesh_desc
    PlayerBackdrop.Aurora -> R.string.backdrop_aurora_desc
    PlayerBackdrop.Duotone -> R.string.backdrop_duotone_desc
}
