package de.yurtemre.sonora.ui.screens.settings.privacy

import java.io.File
import org.junit.Test
import kotlin.test.assertEquals

/** The page is the app's full list of permissions (README): a new one in the manifest needs a card, and a card a permission. */
class PermissionCardsTest {
    @Test fun everyPermissionInTheManifestHasACard() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val declared = Regex("""<uses-permission\s+android:name="android\.permission\.(\w+)"""").findAll(manifest).map { it.groupValues[1] }.toSortedSet()
        assertEquals(declared, PermissionCards.flatMap { it.permissions }.toSortedSet())
    }
}
