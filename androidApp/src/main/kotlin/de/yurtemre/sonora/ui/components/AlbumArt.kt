package de.yurtemre.sonora.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.maxBitmapSize
import coil3.size.Size
import de.yurtemre.sonora.shared.scan.ArtworkPolicy
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.theme.SleeveShape
import de.yurtemre.sonora.ui.theme.SonoraTheme

/**
 * A cover. Without [fullRes] it shows the stored thumbnail (lists, grids, the mini player), decoded at the
 * size the layout gives it; its sleeve colour shows meanwhile, and the lettered sleeve only when there is no
 * cover. A plain image, not a subcomposed one: lists put one in every row. With [fullRes] the thumbnail is shown first and the original cover from the
 * song's file fades in over it once decoded, so full-screen views are sharp without a flicker.
 * [placeholderText] off keeps a missing cover a plain colour, for layers with the player's own text on top.
 */
@Composable
fun AlbumArt(
    model: Any?,
    title: String,
    modifier: Modifier = Modifier,
    shape: Shape = SleeveShape,
    decorative: Boolean = false,
    artist: String? = null,
    fullRes: FullArt? = null,
    placeholderText: Boolean = true,
) {
    val context = LocalContext.current
    val desc = if (decorative) null else stringResource(R.string.cd_album_art, title)
    if (model == null && fullRes == null) {
        PlaceholderArt(title, modifier.clip(shape), artist, placeholderText)
        return
    }
    Box(modifier.clip(shape)) {
        if (model == null) {
            PlaceholderArt(title, Modifier.matchParentSize(), artist, placeholderText)
        } else {
            val request = remember(model) { ImageRequest.Builder(context).data(model).crossfade(true).build() }
            val sleeve = remember(title) { ColorPainter(sleeveColorFor(title)) }
            var failed by remember(model) { mutableStateOf(false) }
            AsyncImage(
                model = request,
                // The sleeve's own text names a cover that did not load.
                contentDescription = desc.takeUnless { failed },
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
                placeholder = sleeve,
                onSuccess = { failed = false },
                onError = { failed = true },
            )
            if (failed) PlaceholderArt(title, Modifier.matchParentSize(), artist, placeholderText)
        }
        if (fullRes != null) {
            val fullRequest = remember(fullRes) {
                ImageRequest.Builder(context)
                    .data(fullRes)
                    .maxBitmapSize(Size(ArtworkPolicy.FULL_MAX_SIDE, ArtworkPolicy.FULL_MAX_SIDE))
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = fullRequest,
                contentDescription = if (model == null) desc else null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Preview
@Composable
private fun AlbumArtPreview() = SonoraTheme { Box { AlbumArt(null, "Midnight", Modifier.size(72.dp)) } }
