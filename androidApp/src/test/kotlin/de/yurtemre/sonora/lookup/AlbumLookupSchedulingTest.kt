package de.yurtemre.sonora.lookup

import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumLookupSchedulingTest {
    @Test fun wifiOnlyByDefault() {
        assertEquals(NetworkType.UNMETERED, AlbumLookupScheduling.networkType(mobileData = false))
    }

    @Test fun anyConnectionWhenMobileDataIsAllowed() {
        assertEquals(NetworkType.CONNECTED, AlbumLookupScheduling.networkType(mobileData = true))
    }
}
