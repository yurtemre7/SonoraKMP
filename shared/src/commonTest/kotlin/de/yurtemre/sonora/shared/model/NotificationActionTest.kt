package de.yurtemre.sonora.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

class NotificationActionTest {
    @Test
    fun fromStorage_roundTripsAllValuesAndDefaultsToClose() {
        NotificationAction.entries.forEach { action ->
            assertEquals(action, NotificationAction.fromStorage(action.storageName))
        }
        assertEquals(NotificationAction.Close, NotificationAction.fromStorage(null))
        assertEquals(NotificationAction.Close, NotificationAction.fromStorage("invalid"))
    }
}
