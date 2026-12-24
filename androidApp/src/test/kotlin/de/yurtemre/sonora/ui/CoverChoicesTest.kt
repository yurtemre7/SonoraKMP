package de.yurtemre.sonora.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.graphics.ImageBitmap
import de.yurtemre.sonora.ui.sheets.CoverThumbs
import kotlinx.coroutines.CompletableDeferred
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.metadata.CoverImage
import de.yurtemre.sonora.ui.sheets.CoverChoices
import de.yurtemre.sonora.ui.sheets.CoverPreview
import de.yurtemre.sonora.ui.sheets.CoverPreviews
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

/** Choosing among several front covers (D-124): the previews that are loaded and what can be picked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverChoicesTest {
    @get:Rule val compose = createComposeRule()
    private val res = ApplicationProvider.getApplicationContext<Application>().resources

    private val covers = (1..3).map { CoverImage("$it", "https://c/$it-250.jpg", "https://c/$it-500.jpg") }

    private fun image(color: Int): ByteArray = ByteArrayOutputStream().use { out ->
        Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.PNG, 100, out)
        out.toByteArray()
    }

    @Test fun onlyMissingPreviewsAreLoadedAndFailedOnesAgainOnRetry() = runBlocking {
        val previews = CoverPreviews()
        previews.put(covers[0].imageUrl, image(1)) // kept by the batch run
        val asked = mutableListOf<String>()
        previews.load(covers) { url -> asked += url; if (url == covers[1].thumbUrl) image(2) else null }
        assertEquals(listOf(covers[1].thumbUrl, covers[2].thumbUrl), asked)
        assertTrue(previews[covers[1].imageUrl] is CoverPreview.Ready)
        assertEquals(CoverPreview.Failed, previews[covers[2].imageUrl])

        asked.clear()
        previews.load(covers) { url -> asked += url; image(3) }
        assertEquals(listOf(covers[2].thumbUrl), asked)
        assertTrue(previews[covers[2].imageUrl] is CoverPreview.Ready)
    }

    @Test fun bytesThatAreNoImageCountAsFailed() = runBlocking {
        val previews = CoverPreviews()
        previews.put(covers[0].imageUrl, "<html>".encodeToByteArray())
        assertNull(previews[covers[0].imageUrl])
        previews.load(covers.take(1)) { "<html>".encodeToByteArray() }
        assertEquals(CoverPreview.Failed, previews[covers[0].imageUrl])
    }

    @Test fun aTapPicksACoverButNotOneWithoutAPreview() {
        val second = image(2)
        val previews = CoverPreviews().apply {
            put(covers[0].imageUrl, image(1))
            put(covers[1].imageUrl, second)
        }
        var bytes: ByteArray? = null
        compose.setContent {
            var selected by remember { mutableStateOf(covers[0].imageUrl) }
            Column {
                CoverChoices(covers, selected, previews, enabled = true, onSelect = { c, b -> selected = c.imageUrl; bytes = b }, onRetry = {})
            }
        }
        fun option(n: Int) = compose.onNodeWithContentDescription(res.getString(R.string.album_lookup_cover_option, n, 3))
        option(1).assertIsSelected()
        option(3).assertIsNotEnabled() // still loading
        option(2).performClick()
        option(2).assertIsSelected()
        option(1).assertIsNotSelected()
        assertArrayEquals(second, bytes)
        compose.onNodeWithTag("cover_choice_retry").assertDoesNotExist()
    }

    // App review U-21: the tag editor's covers.
    @Test fun theTagEditorSaysWhichCoverIsTakenAndWhenItCannotBeLoaded() {
        val gates = List(2) { CompletableDeferred<ByteArray?>() }
        val thumbs = List(2) { ImageBitmap(4, 4) }
        var taken by mutableStateOf<ByteArray?>(null)
        compose.setContent {
            Column { CoverThumbs(thumbs, enabled = true, chosen = taken != null, fetch = { gates[it].await() }, onChosen = { taken = it }) }
        }
        fun option(n: Int) = compose.onNodeWithContentDescription(res.getString(R.string.album_lookup_cover_option, n, 2))
        fun note(id: Int) = compose.onNodeWithText(res.getString(id))
        option(1).assertIsNotSelected().performClick()
        note(R.string.mb_cover_loading).assertExists()
        compose.runOnIdle { gates[0].complete(null) }
        note(R.string.mb_cover_image_failed).assertExists()
        option(1).assertIsNotSelected()
        option(2).performClick()
        note(R.string.mb_cover_image_failed).assertDoesNotExist()
        compose.runOnIdle { gates[1].complete(image(1)) }
        option(2).assertIsSelected()
        note(R.string.mb_cover_loading).assertDoesNotExist()
        taken = null
        option(2).assertIsNotSelected()
    }

    @Test fun failedPreviewsOfferARetry() {
        val previews = CoverPreviews()
        runBlocking { previews.load(covers) { url -> if (url == covers[0].thumbUrl) image(1) else null } }
        var retries = 0
        compose.setContent {
            Column { CoverChoices(covers, covers[0].imageUrl, previews, enabled = true, onSelect = { _, _ -> }, onRetry = { retries++ }) }
        }
        compose.onNodeWithTag("cover_choice_1").assertIsNotEnabled()
        compose.onNodeWithTag("cover_choice_retry").performClick()
        assertEquals(1, retries)
    }
}
