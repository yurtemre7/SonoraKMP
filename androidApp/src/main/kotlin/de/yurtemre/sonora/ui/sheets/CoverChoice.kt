package de.yurtemre.sonora.ui.sheets

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.metadata.CoverImage
import de.yurtemre.sonora.shared.metadata.ImageResult
import de.yurtemre.sonora.shared.metadata.MusicBrainzClient
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.net.allowsOnline
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.navigation.LocalOpenOnlineSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** The 250 px preview of one front cover; [Failed] when it could not be downloaded or is not an image. */
internal sealed interface CoverPreview {
    class Ready(val bytes: ByteArray, val bitmap: ImageBitmap) : CoverPreview
    data object Failed : CoverPreview
}

/** The previews loaded so far, by [CoverImage.imageUrl]; a cover without an entry is still waiting for its download. */
internal class CoverPreviews {
    private val loaded = mutableStateMapOf<String, CoverPreview>()

    operator fun get(imageUrl: String): CoverPreview? = loaded[imageUrl]

    /** Keeps a preview that is already on the device, so it is not downloaded again. */
    fun put(imageUrl: String, bytes: ByteArray) {
        decode(bytes)?.let { loaded[imageUrl] = it }
    }

    /** Loads the previews still missing (failed ones again) one after another; the shared limiter spaces them out. */
    suspend fun load(covers: List<CoverImage>, fetch: suspend (String) -> ByteArray?) {
        val missing = covers.filter { loaded[it.imageUrl] !is CoverPreview.Ready }
        missing.forEach { loaded.remove(it.imageUrl) }
        missing.forEach { c ->
            val bytes = fetch(c.thumbUrl)
            loaded[c.imageUrl] = withContext(Dispatchers.Default) { bytes?.let(::decode) } ?: CoverPreview.Failed
        }
    }

    private fun decode(bytes: ByteArray): CoverPreview.Ready? =
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { CoverPreview.Ready(bytes, it.asImageBitmap()) }
}

/** A preview's bytes through the gated client, or null when it could not be loaded. */
internal suspend fun MusicBrainzClient.previewBytes(url: String): ByteArray? = (fetchImage(url) as? ImageResult.Ok)?.bytes

/**
 * The front covers of a release side by side, one of them selected (D-124). Only a cover whose preview is showing can
 * be picked, so nobody chooses an image unseen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CoverChoices(
    covers: List<CoverImage>,
    selectedUrl: String?,
    previews: CoverPreviews,
    enabled: Boolean,
    onSelect: (CoverImage, ByteArray) -> Unit,
    onRetry: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        pluralStringResource(R.plurals.album_lookup_covers_found, covers.size, covers.size),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup().testTag("cover_choices"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        covers.forEachIndexed { i, c ->
            val preview = previews[c.imageUrl]
            val ready = preview as? CoverPreview.Ready
            val selected = c.imageUrl == selectedUrl
            val label = stringResource(R.string.album_lookup_cover_option, i + 1, covers.size)
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = shape,
                modifier = Modifier.size(96.dp).clip(shape)
                    .then(if (selected) Modifier.border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), shape) else Modifier)
                    .selectable(selected = selected, enabled = enabled && ready != null, role = Role.RadioButton) {
                        if (ready != null) onSelect(c, ready.bytes)
                    }
                    .semantics { contentDescription = label }
                    .testTag("cover_choice_$i"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    when (preview) {
                        is CoverPreview.Ready -> Image(
                            bitmap = preview.bitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            // Inset inside the border, so the selection also shows on a cover in the accent colour.
                            modifier = Modifier.fillMaxSize().padding(if (selected) 5.dp else 0.dp).clip(RoundedCornerShape(4.dp)),
                        )
                        CoverPreview.Failed -> Icon(Icons.Rounded.BrokenImage, contentDescription = null)
                        null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                    if (selected) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    if (covers.any { previews[it.imageUrl] is CoverPreview.Failed } && covers.none { previews[it.imageUrl] == null }) {
        Text(
            stringResource(R.string.album_lookup_cover_previews_failed),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onRetry, enabled = enabled, modifier = Modifier.testTag("cover_choice_retry")) {
            Text(stringResource(R.string.try_again))
        }
    }
}

/**
 * *Choose cover* on a *Review matches* row (D-124): opening it is the explicit tap that downloads the previews the
 * batch run left out. A tap on a cover hands it and its preview to [onPick]; nothing is written to the music files.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CoverChoiceSheet(
    albumName: String,
    covers: List<CoverImage>,
    selectedUrl: String?,
    selectedPreview: ByteArray?,
    enabled: Boolean,
    onPick: (CoverImage, ByteArray) -> Unit,
    onDismiss: () -> Unit,
) {
    val settings = koinInject<SettingsRepository>()
    val client = koinInject<MusicBrainzClient>()
    val openSettings = LocalOpenOnlineSettings.current
    val current by settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val allowed = current?.allowsOnline(OnlineFeature.CoverArt)
    val previews = remember(covers) {
        CoverPreviews().also { p -> if (selectedUrl != null && selectedPreview != null) p.put(selectedUrl, selectedPreview) }
    }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(previews, allowed, attempt) {
        if (allowed != true) return@LaunchedEffect
        client.resume() // opening the choice and *Try again* are both taps
        previews.load(covers, client::previewBytes)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
                .padding(bottom = 16.dp).navigationBarsPadding().testTag("cover_choice_sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.album_batch_choose_cover), style = MaterialTheme.typography.titleLarge)
            Text(albumName, style = MaterialTheme.typography.bodyMedium)
            when (allowed) {
                true -> CoverChoices(covers, selectedUrl, previews, enabled, onPick, onRetry = { attempt++ })
                false -> {
                    Text(
                        stringResource(R.string.mb_cover_online_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { onDismiss(); openSettings() }) { Text(stringResource(R.string.mb_lookup_open_settings)) }
                }
                null -> Unit // settings still loading
            }
        }
    }
}
