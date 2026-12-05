package de.yurtemre.sonora.ui.screens.weekly

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.PickReason
import de.yurtemre.sonora.shared.library.PickReason.Kind
import de.yurtemre.sonora.shared.library.TimeOfDayMix

/** The localized, short sentence for a [PickReason]. */
@Composable
fun PickReason.text(): String = when (kind) {
    Kind.FavouriteNotPlayedSince -> pluralStringResource(R.plurals.why_this_fav_not_played, count, count)
    Kind.FavouriteNeverPlayed -> stringResource(R.string.why_this_fav_never)
    Kind.FrequentlyPlayedAtThisTime -> stringResource(
        when (slot) {
            TimeOfDayMix.Slot.Morning -> R.string.why_this_slot_morning
            TimeOfDayMix.Slot.Afternoon -> R.string.why_this_slot_afternoon
            TimeOfDayMix.Slot.Evening -> R.string.why_this_slot_evening
            else -> R.string.why_this_slot_night
        },
    )
    Kind.SameArtistAsRecent -> stringResource(R.string.why_this_same_artist, name.orEmpty())
    Kind.SameAlbumAsRecent -> stringResource(R.string.why_this_same_album, name.orEmpty())
    Kind.NewlyAdded -> pluralStringResource(R.plurals.why_this_new, count, count)
    Kind.PlayedOften -> pluralStringResource(R.plurals.why_this_often, count, count)
    Kind.NeverPlayed -> stringResource(R.string.why_this_never)
}
