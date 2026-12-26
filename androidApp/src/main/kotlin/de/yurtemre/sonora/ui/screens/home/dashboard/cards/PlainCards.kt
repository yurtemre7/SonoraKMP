package de.yurtemre.sonora.ui.screens.home.dashboard.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.model.CardsLook
import de.yurtemre.sonora.shared.model.HomeCard
import de.yurtemre.sonora.ui.theme.SleeveShape

/** [CardsLook.Classic]: rows of covers under a name, and quiet cards all built the same way. */
@Composable
internal fun ClassicCard(card: HomeCard, info: CardInfo, modifier: Modifier) {
    if (card.isRowOfCovers(CardsLook.Classic)) return Column(modifier) {
        CardHeader(info)
        TileRow(info, 128.dp)
    }
    val cs = MaterialTheme.colorScheme
    Surface(info.tap, modifier, shape = SleeveShape, color = cs.surfaceContainerHigh) {
        Row(Modifier.padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Picture(info, 72)
            Column(Modifier.weight(1f)) {
                info.label?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = cs.primary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text(info.title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                info.lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            PlayDot(info, cs.primary, cs.onPrimary)
        }
    }
}

/** [CardsLook.Compact]: a picture, two lines and play, for every card alike. */
@Composable
internal fun CompactCard(info: CardInfo, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(info.tap, modifier, shape = SleeveShape, color = cs.surfaceContainerLow) {
        Row(Modifier.heightIn(min = 64.dp).padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Picture(info, 48)
            Column(Modifier.weight(1f)) {
                Text(info.title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // What it is, then the last line, which is the one with the place in the album or the number of plays.
                val second = info.lines.lastOrNull()
                val label = info.label
                val text = if (label != null && second != null) stringResource(R.string.home_facts, label, second) else label ?: second
                text?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            PlayDot(info, cs.surfaceContainerHighest, cs.primary)
        }
    }
}

@Composable
private fun Picture(info: CardInfo, size: Int) {
    if (info.covers.isNotEmpty()) return Collage(info.covers, size.dp)
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) { info.icon?.let { Icon(it, null, Modifier.size((size / 2).dp), tint = MaterialTheme.colorScheme.primary) } }
}
