package de.yurtemre.sonora.shared.settings

import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.platform.createRecoveringPreferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class SettingsCorruptionTest {
    @Test fun corruptFileFallsBackToDefaultsAndStaysWritable() = runBlocking {
        val file = File.createTempFile("settings", ".preferences_pb")
        file.writeBytes(ByteArray(64) { 0xFF.toByte() }) // not a valid protobuf
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repo = SettingsRepository(createRecoveringPreferencesDataStore(scope) { file })
            assertEquals(AppSettings(), repo.settings.first())
            repo.setUserName("Emi") // the replaced file accepts writes again
            assertEquals("Emi", repo.settings.first().userName)
        } finally {
            scope.cancel()
            file.delete()
        }
    }
}
