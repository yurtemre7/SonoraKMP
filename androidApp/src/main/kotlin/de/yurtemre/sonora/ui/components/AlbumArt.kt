package de.yurtemre.sonora.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.maxBitmapSize
import coil3.size.Size
import de.yurtemre.sonora.shared.scan.ArtworkPolicy
import de.yurtemre.sonora.R
import java.io.File
import de.yurtemre.sonora.ui.theme.SleeveShape
import de.yurtemre.sonora.ui.theme.SonoraTheme

/**
 * A cover. Without [fullRes] it shows the stored thumbnail (lists, grids, the mini player), decoded at the
 * size the layout gives it. With [fullRes] the thumbnail is shown first and the original cover from the
 * song's file fades in over it once decoded, so full-screen views are sharp without a flicker.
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
) {
    val context = LocalContext.current
    val desc = if (decorative) null else stringResource(R.string.cd_album_art, title)
    if (model == null && fullRes == null) {
        PlaceholderArt(title, modifier.clip(shape), artist)
        return
    }
    Box(modifier.clip(shape)) {
        if (model == null) {
            PlaceholderArt(title, Modifier.matchParentSize(), artist)
        } else {
            val request = remember(model) {
                // A thumbnail file is regenerated in place: key the caches by mtime and size so the new one shows.
                val key = (model as? String)?.takeIf { it.startsWith("/") }?.let { p ->
                    File(p).let { f -> ArtworkPolicy.thumbKey(p, f.lastModified(), f.length()) }
                }
                ImageRequest.Builder(context).data(model).crossfade(true)
                    .apply { if (key != null) { memoryCacheKey(key); diskCacheKey(key) } }
                    .build()
            }
            SubcomposeAsyncImage(
                model = request,
                contentDescription = desc,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
                loading = { PlaceholderArt(title, artist = artist) },
                error = { PlaceholderArt(title, artist = artist) },
            )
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
