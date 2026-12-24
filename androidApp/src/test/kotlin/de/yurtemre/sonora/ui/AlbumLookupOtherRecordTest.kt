package de.yurtemre.sonora.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.metadata.AlbumReview
import de.yurtemre.sonora.shared.metadata.AlbumReviewStore
import de.yurtemre.sonora.shared.metadata.MatchQuality
import de.yurtemre.sonora.shared.metadata.ReviewStatus
import de.yurtemre.sonora.shared.metadata.StoredRelease
import de.yurtemre.sonora.shared.metadata.StoredTrack
import de.yurtemre.sonora.shared.net.OnlineFeature
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import de.yurtemre.sonora.ui.screens.settings.library.AlbumLookupReviewRoute
import de.yurtemre.sonora.ui.sheets.AlbumLookupApply
import de.yurtemre.sonora.ui.sheets.AlbumLookupSheet
import de.yurtemre.sonora.ui.sheets.StoredLookup
import de.yurtemre.sonora.ui.theme.SonoraTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A release with other songs is never offered as a match (D-135), also when it was stored as a strong one before. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AlbumLookupOtherRecordTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val songs = listOf("My Name Is Jonas", "No One Else").mapIndexed { i, t ->
        testSong(i + 1L, t).copy(artist = "Weezer", albumArtist = "Weezer", album = "Weezer", trackNumber = i + 1)
    }
    private val album = AlbumGrouper.build(songs).single()

    private fun row(vararg titles: String) = AlbumReview(
        key = album.key(), albumName = album.name, albumArtist = album.artist, songIds = AlbumReview.sortedIds(album),
        status = ReviewStatus.Pending,
        choices = listOf(StoredRelease("mbid", "Weezer", "Weezer", 2001, titles.size, score = 100, fit = 1.0, quality = MatchQuality.Strong)),
        tracks = titles.mapIndexed { i, t -> StoredTrack(1, i + 1, t) },
        coverImageUrl = "https://coverartarchive.org/x.jpg",
    )

    @After fun tearDown() = stopKoin()

    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)

    /** The row shows before its songs are compared (in the background); [quality] is what the comparison says. */
    private fun showReview(row: AlbumReview, quality: Int) {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        startTestKoin(app, songs = songs)
        GlobalContext.get().get<AlbumReviewStore>().apply { clear(); put(row) }
        compose.setContent { SonoraTheme { AlbumLookupReviewRoute(onBack = {}) } }
        compose.waitUntilAtLeastOneExists(hasText(text(quality)), 5_000)
    }

    @Test fun aSavedWrongMatchCanOnlyBeSkippedOrLookedUpAgain() {
        showReview(row("Don't Let Go", "Photograph"), R.string.album_lookup_quality_other)
        compose.onNodeWithText(text(R.string.album_lookup_titles_differ)).assertExists()
        compose.onNodeWithText(text(R.string.album_lookup_quality_strong)).assertDoesNotExist()
        compose.onNodeWithTag("album_batch_apply").assertDoesNotExist()
        compose.onNodeWithTag("album_batch_look_up_again").assertIsEnabled()
        compose.onNodeWithTag("album_batch_select").performClick()
        compose.onNodeWithTag("album_batch_select_strong").assertIsNotEnabled()
        compose.onNodeWithTag("album_batch_check").assertHasNoClickAction()
    }

    @Test fun aSavedRightMatchStaysOneTapAway() {
        showReview(row("My name is Jonas", "No One Else"), R.string.album_lookup_quality_strong)
        compose.onNodeWithTag("album_batch_apply").assertIsEnabled()
        compose.onNodeWithTag("album_batch_select").performClick()
        compose.onNodeWithTag("album_batch_select_strong").assertIsEnabled()
    }

    private fun showSheet(row: AlbumReview, open: Boolean): List<AlbumLookupApply> {
        startTestKoin(app, songs = songs)
        runBlocking {
            GlobalContext.get().get<SettingsRepository>().apply {
                setOnlineFeaturesEnabled(true)
                setOnlineFeatureEnabled(OnlineFeature.MetadataLookup, true)
            }
        }
        val applied = mutableListOf<AlbumLookupApply>()
        val choices = row.choices.map(StoredRelease::toScored)
        compose.setContent {
            SonoraTheme {
                AlbumLookupSheet(
                    songs, "Weezer", "Weezer", onApply = { applied += it }, onDismiss = {},
                    stored = StoredLookup(choices, open = choices.first().takeIf { open }, tracklist = if (open) row.tracklist() else null),
                )
            }
        }
        return applied
    }

    @Test fun theSingleLookupWritesAnotherRecordsTitlesOnlyAfterAnExplicitTick() {
        val applied = showSheet(row("Don't Let Go", "Photograph"), open = true)
        compose.waitUntilAtLeastOneExists(hasTestTag("album_lookup_titles_differ"), 5_000)
        compose.onNodeWithTag("album_lookup_apply_tags").assertDoesNotExist()
        compose.onNodeWithTag("album_lookup_review").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("album_lookup_apply_anyway").performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.onNodeWithTag("album_lookup_review").performScrollTo().assertIsEnabled().performClick()
        compose.waitUntil(5_000) { applied.isNotEmpty() }
        assertEquals("Don't Let Go", applied.single().titles[1L])
        // Back in the list the release is marked.
        compose.onNodeWithText(text(R.string.album_lookup_back)).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText(text(R.string.album_lookup_quality_other)), 5_000)
    }

    @Test fun aReleaseWhoseSongsWereNotComparedYetIsNotCalledAStrongMatch() {
        showSheet(row("Don't Let Go", "Photograph"), open = false)
        compose.waitUntilAtLeastOneExists(hasText(text(R.string.album_lookup_quality_unchecked)), 5_000)
        compose.onNodeWithText(text(R.string.album_lookup_quality_strong)).assertDoesNotExist()
    }
}
