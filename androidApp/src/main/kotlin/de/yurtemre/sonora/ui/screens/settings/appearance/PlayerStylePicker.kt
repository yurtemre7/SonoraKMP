package de.yurtemre.sonora.ui.screens.settings.appearance

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import de.yurtemre.sonora.ui.theme.SleeveShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArtTrack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.NowPlayingStyle
import de.yurtemre.sonora.shared.model.PlayerBackdrop
import de.yurtemre.sonora.shared.model.TitleStyle
import de.yurtemre.sonora.ui.screens.nowplaying.Record
import de.yurtemre.sonora.ui.screens.nowplaying.Spine
import de.yurtemre.sonora.ui.screens.nowplaying.spineWidth
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow

/**
 * Player style setting: a preview card per style (a miniature of the real layout, the Vinyl record really turns),
 * and a line saying what the selected one is.
 */
@Composable
internal fun PlayerStylePicker(
    selected: NowPlayingStyle,
    backdrop: PlayerBackdrop,
    art: PreviewArt,
    onPreview: (NowPlayingStyle, Offset) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        SettingsRow(stringResource(R.string.settings_np_style_title), icon = Icons.Rounded.ArtTrack)
        val sample = art.title ?: stringResource(R.string.settings_player_style_sample)
        val artist = art.artist ?: stringResource(R.string.settings_player_style_artist)
        LazyRow(
            modifier = Modifier.selectableGroup(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(NowPlayingStyle.entries, key = { it.storageName }) { style ->
                // The card opens the full-screen preview from where it sits; the centre is where the zoom starts.
                var center by remember { mutableStateOf(Offset.Unspecified) }
                Box(Modifier.onGloballyPositioned { center = it.boundsInWindow().center }) {
                    PreviewCard(stringResource(style.labelRes), selected = style == selected, onClick = { onPreview(style, center) }) {
                        PlayerStyleMock(style, sample, artist, backdrop, art)
                    }
                }
            }
        }
        AnimatedContent(selected, label = "playerStyleDesc") { style ->
            SettingsNote(stringResource(style.descRes))
        }
    }
}

@Composable
private fun PlayerStyleMock(style: NowPlayingStyle, title: String, artist: String, backdrop: PlayerBackdrop, art: PreviewArt) {
    if (style.hasScreenMock) {
        CoverStyleMock(style, art.artworkPath, art.seed, title, artist, Modifier.size(PREVIEW_WIDTH, PREVIEW_HEIGHT).clearAndSetSemantics { })
        return
    }
    PreviewBackdrop(backdrop, art) {
        Column(
            Modifier.fillMaxSize().padding(PREVIEW_PAD).clearAndSetSemantics { },
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.height(PREVIEW_COVER)) {
                Spine(title, Modifier.height(PREVIEW_COVER).widthIn(max = TitleStyle.Hybrid.spineWidth), style = TitleStyle.Hybrid)
                Spacer(Modifier.width(8.dp))
                StyleArtwork(style, PREVIEW_COVER, art.artworkPath, "2:41", artist, MaterialTheme.typography.displayMedium)
            }
            PreviewControls(Modifier.padding(top = 8.dp))
        }
    }
}

/**
 * The artwork slot of a Now Playing style at [size]: the sleeve (Modern), a sleeve sliding out of a turning record
 * (Vinyl), or no artwork but the time and artist (Minimalist). Shared by the picker cards and the live preview.
 */
@Composable
internal fun StyleArtwork(
    style: NowPlayingStyle,
    size: Dp,
    artworkPath: String?,
    time: String,
    artist: String,
    timeStyle: TextStyle,
) {
    val cs = MaterialTheme.colorScheme
    when (style) {
        NowPlayingStyle.Modern -> PreviewCover(Modifier.size(size), artworkPath)
        NowPlayingStyle.Vinyl -> {
            // The sleeve slides half out to the left of a turning record, as in the real Vinyl layout.
            val side = size * 0.7f
            Box(Modifier.size(size)) {
                Record(cs.primary, isPlaying = true, modifier = Modifier.align(Alignment.CenterStart).offset(x = size - side).size(side))
                PreviewCover(Modifier.align(Alignment.CenterStart).size(side), artworkPath)
            }
        }
        NowPlayingStyle.Poster, NowPlayingStyle.Cinema, NowPlayingStyle.Gallery -> {
            // A miniature of the cover-led layouts: full-bleed (Poster), top-fading (Cinema) or a shadowed card (Gallery).
            val shape = if (style == NowPlayingStyle.Gallery) SleeveShape else androidx.compose.ui.graphics.RectangleShape
            Box(Modifier.size(size).shadow(if (style == NowPlayingStyle.Gallery) 8.dp else 0.dp, shape)) {
                PreviewCover(Modifier.fillMaxSize(), artworkPath)
                if (style != NowPlayingStyle.Gallery) {
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(Color.Transparent, cs.surface.copy(alpha = if (style == NowPlayingStyle.Poster) 0.8f else 0.95f))),
                        ),
                    )
                }
            }
        }
        NowPlayingStyle.Magazine, NowPlayingStyle.Spotlight, NowPlayingStyle.SplitTone, NowPlayingStyle.Polaroid ->
            CoverStyleMock(style, artworkPath, null, null, null, Modifier.size(size))
        NowPlayingStyle.Minimalist -> Column(Modifier.height(size), verticalArrangement = Arrangement.Bottom) {
            Text(time, style = timeStyle, color = cs.onSurface)
            Text(artist, style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

internal val NowPlayingStyle.labelRes: Int get() = when (this) {
    NowPlayingStyle.Modern -> R.string.settings_np_style_modern
    NowPlayingStyle.Vinyl -> R.string.settings_np_style_vinyl
    NowPlayingStyle.Minimalist -> R.string.settings_np_style_minimalist
    NowPlayingStyle.Poster -> R.string.settings_np_style_poster
    NowPlayingStyle.Cinema -> R.string.settings_np_style_cinema
    NowPlayingStyle.Gallery -> R.string.settings_np_style_gallery
    NowPlayingStyle.Magazine -> R.string.settings_np_style_magazine
    NowPlayingStyle.Spotlight -> R.string.settings_np_style_spotlight
    NowPlayingStyle.SplitTone -> R.string.settings_np_style_split_tone
    NowPlayingStyle.Polaroid -> R.string.settings_np_style_polaroid
}

internal val NowPlayingStyle.descRes: Int get() = when (this) {
    NowPlayingStyle.Modern -> R.string.settings_np_style_modern_desc
    NowPlayingStyle.Vinyl -> R.string.settings_np_style_vinyl_desc
    NowPlayingStyle.Minimalist -> R.string.settings_np_style_minimalist_desc
    NowPlayingStyle.Poster -> R.string.settings_np_style_poster_desc
    NowPlayingStyle.Cinema -> R.string.settings_np_style_cinema_desc
    NowPlayingStyle.Gallery -> R.string.settings_np_style_gallery_desc
    NowPlayingStyle.Magazine -> R.string.settings_np_style_magazine_desc
    NowPlayingStyle.Spotlight -> R.string.settings_np_style_spotlight_desc
    NowPlayingStyle.SplitTone -> R.string.settings_np_style_split_tone_desc
    NowPlayingStyle.Polaroid -> R.string.settings_np_style_polaroid_desc
}
