package de.yurtemre.sonora.shared.platform

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import de.yurtemre.sonora.shared.scrobble.ListenBrainzAccount
import de.yurtemre.sonora.shared.scrobble.ListenBrainzAccountStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The ListenBrainz token, encrypted with an AES-256-GCM key that lives in the Android Keystore (never leaves it)
 * and written to one app-private file. The app has `allowBackup="false"` and the file is not part of any Sonora
 * backup or device sync; the token is never logged. If the key or file cannot be read (new device, wiped
 * keystore) the account simply reads as "not linked".
 */
class KeystoreListenBrainzAccountStore(private val file: File) : ListenBrainzAccountStore {
    @Serializable
    private data class Stored(val token: String, val userName: String, val needsRelogin: Boolean = false)

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(): ListenBrainzAccount? = withContext(Dispatchers.IO) {
        try {
            if (!file.exists()) return@withContext null
            val raw = file.readBytes()
            if (raw.size <= IV_BYTES) return@withContext null
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, raw, 0, IV_BYTES))
            val s = json.decodeFromString<Stored>(cipher.doFinal(raw, IV_BYTES, raw.size - IV_BYTES).decodeToString())
            ListenBrainzAccount(s.token, s.userName, s.needsRelogin)
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun save(account: ListenBrainzAccount): Unit = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val plain = json.encodeToString(Stored.serializer(), Stored(account.token, account.userName, account.needsRelogin))
        val out = cipher.iv + cipher.doFinal(plain.encodeToByteArray())
        file.absoluteFile.parentFile?.mkdirs()
        val tmp = File(file.absoluteFile.parentFile, file.name + ".tmp")
        tmp.writeBytes(out)
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) { tmp.delete(); throw java.io.IOException("Cannot write ${file.name}") }
        }
    }

    override suspend fun clear(): Unit = withContext(Dispatchers.IO) {
        file.delete()
        File(file.absoluteFile.parentFile, file.name + ".tmp").delete()
        try {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
        } catch (_: Exception) {
            // Nothing to delete.
        }
        Unit
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "sonora_listenbrainz_token"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
