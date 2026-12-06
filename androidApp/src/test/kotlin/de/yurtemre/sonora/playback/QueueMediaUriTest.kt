package de.yurtemre.sonora.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueMediaUriTest {
    @Test fun virtualCueTracksAlwaysUseTheFileEvenWhenUnreadable() {
        assertTrue(QueueController.usesFileUri(fileReadable = false, songId = -7L))
        assertTrue(QueueController.usesFileUri(fileReadable = true, songId = -7L))
    }

    @Test fun libraryIdsFallBackToMediaStoreOnlyWhenTheFileIsUnreadable() {
        assertTrue(QueueController.usesFileUri(fileReadable = true, songId = 42L))
        assertFalse(QueueController.usesFileUri(fileReadable = false, songId = 42L))
    }
}
