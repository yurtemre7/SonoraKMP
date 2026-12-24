package de.yurtemre.sonora.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerBackdropTest {
    @Test fun storedNameWins() {
        for (b in PlayerBackdrop.entries) {
            assertEquals(b, PlayerBackdrop.fromStorage(b.storageName, legacyBlur = true))
            assertEquals(b, PlayerBackdrop.fromStorage(b.storageName, legacyBlur = false))
        }
    }

    @Test fun nothingStoredUsesLegacyBlurFlag() {
        assertEquals(PlayerBackdrop.Blur, PlayerBackdrop.fromStorage(null, legacyBlur = true))
        assertEquals(PlayerBackdrop.Tint, PlayerBackdrop.fromStorage(null, legacyBlur = false))
    }

    @Test fun unknownNameUsesLegacyBlurFlag() {
        assertEquals(PlayerBackdrop.Blur, PlayerBackdrop.fromStorage("nope", legacyBlur = true))
        assertEquals(PlayerBackdrop.Tint, PlayerBackdrop.fromStorage("", legacyBlur = false))
        // The removed Poster backdrop keeps the cover behind the player.
        assertEquals(PlayerBackdrop.Blur, PlayerBackdrop.fromStorage("poster", legacyBlur = false))
    }

    @Test fun storageNamesAreUniqueAndStable() {
        assertEquals(
            listOf("tint", "blur", "mesh", "aurora", "duotone"),
            PlayerBackdrop.entries.map { it.storageName },
        )
    }
}
