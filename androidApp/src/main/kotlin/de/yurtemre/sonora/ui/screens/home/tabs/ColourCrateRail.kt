package de.yurtemre.sonora.ui.screens.home.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.ColourCrate

/** Localized colour names indexed by [ColourCrate] bucket (0..13). */
@Composable
internal fun colourBucketNames(): List<String> = listOf(
    stringResource(R.string.colour_crate_red),
    stringResource(R.string.colour_crate_orange),
    stringResource(R.string.colour_crate_yellow),
    stringResource(R.string.colour_crate_lime),
    stringResource(R.string.colour_crate_green),
    stringResource(R.string.colour_crate_mint),
    stringResource(R.string.colour_crate_cyan),
    stringResource(R.string.colour_crate_sky),
    stringResource(R.string.colour_crate_blue),
    stringResource(R.string.colour_crate_violet),
    stringResource(R.string.colour_crate_magenta),
    stringResource(R.string.colour_crate_pink),
    stringResource(R.string.colour_crate_neutral),
    stringResource(R.string.colour_crate_none),
)

/**
 * Colour crate chip rail (roadmap 44): "All colours" plus one chip per colour that has albums.
 * Selecting a chip filters the album grid; selecting it again clears the filter. It has no
 * animation of its own, so reduced-motion needs nothing special here.
 */
@Composable
internal fun ColourCrateRail(
    chips: List<ColourCrate.Chip>,
    selected: Int?,
    names: List<String>,
    onSelect: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val railLabel = stringResource(R.string.colour_crate_rail)
    val outline = MaterialTheme.colorScheme.outline
    LazyRow(
        modifier = modifier.fillMaxWidth().semantics { contentDescription = railLabel },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 4.dp),
    ) {
        item(key = "all") {
            FilterChip(
                selected = selected == null,
                onClick = { onSelect(null) },
                label = { Text(stringResource(R.string.colour_crate_all)) },
            )
        }
        items(chips, key = { it.bucket }) { chip ->
            val name = names[chip.bucket]
            val description = pluralStringResource(R.plurals.colour_crate_chip, chip.count, name, chip.count)
            FilterChip(
                selected = selected == chip.bucket,
                onClick = { onSelect(if (selected == chip.bucket) null else chip.bucket) },
                label = { Text(name) },
                leadingIcon = {
                    Box(
                        Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(chip.swatch?.let { Color(it).copy(alpha = 1f) } ?: Color.Transparent)
                            .border(1.dp, outline, CircleShape),
                    )
                },
                modifier = Modifier.semantics { contentDescription = description },
            )
        }
    }
}
