package de.yurtemre.sonora.platform

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LegacyListenBrainzCleanupTest {
    private val filesDir = Files.createTempDirectory("files").toFile()

    private fun seed() {
        File(filesDir, "scrobble").mkdirs()
        File(filesDir, "scrobble/listenbrainz.token").writeText("secret")
        File(filesDir, "scrobble/listenbrainz.token.tmp").writeText("secret")
        File(filesDir, "scrobble/listenbrainz_queue.json").writeText("[]")
        File(filesDir, "playback").mkdirs()
        File(filesDir, "playback/queue.json").writeText("keep")
    }

    @Test fun deletesTokenAndQueueFilesAndLeavesOthers() = runBlocking {
        seed()
        var keyDeletes = 0
        LegacyListenBrainzCleanup(filesDir, null, deleteKeystoreKey = { keyDeletes++ }).run()
        assertFalse(File(filesDir, "scrobble/listenbrainz.token").exists())
        assertFalse(File(filesDir, "scrobble/listenbrainz.token.tmp").exists())
        assertFalse(File(filesDir, "scrobble/listenbrainz_queue.json").exists())
        assertTrue(File(filesDir, "playback/queue.json").exists())
        assertEquals(1, keyDeletes)
    }

    @Test fun isIdempotentAndSurvivesAFailingKeystore() = runBlocking {
        seed()
        val cleanup = LegacyListenBrainzCleanup(filesDir, null, deleteKeystoreKey = { error("no keystore") })
        cleanup.run()
        cleanup.run()
        assertFalse(File(filesDir, "scrobble").exists())
    }

    @Test fun removesTheFeatureSwitchFromDataStore() = runBlocking {
        val repo = SettingsRepository(PreferenceDataStoreFactory.createWithPath {
            File.createTempFile("settings", ".preferences_pb").also { it.delete() }.toOkioPath()
        })
        val other = booleanPreferencesKey("online_feature_lyrics")
        repo.edit { it[LegacyListenBrainzCleanup.FEATURE_SWITCH] = true; it[other] = true }
        LegacyListenBrainzCleanup(filesDir, repo, deleteKeystoreKey = {}).run()
        var seen: Map<String, Any?> = emptyMap()
        repo.edit { p -> seen = p.asMap().mapKeys { it.key.name } }
        assertFalse("online_feature_listenbrainz" in seen)
        assertEquals(true, seen["online_feature_lyrics"])
    }
}
