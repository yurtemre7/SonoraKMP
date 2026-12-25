package de.yurtemre.sonora.shared.devicesync

import java.security.GeneralSecurityException
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.engines.AESEngine
import org.bouncycastle.crypto.modes.GCMBlockCipher
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter

/** AES-256-GCM with a 16-byte tag for one key. The caller never seals two different records with the same nonce. */
internal interface RecordCipher {
    /** Ciphertext followed by the tag. */
    fun seal(nonce: ByteArray, plain: ByteArray): ByteArray

    /** The plaintext, only once its tag has been checked; a wrong tag is a [DeviceSyncAuthException]. */
    fun open(nonce: ByteArray, sealed: ByteArray): ByteArray

    companion object {
        const val TAG_SIZE = 16
        const val AUTH_FAILED = "record_auth_failed"
    }
}

/** BouncyCastle's lightweight GCM: plain Java, the same on every Android version, but slow. */
internal class BouncyCastleRecordCipher(key: ByteArray) : RecordCipher {
    private val key = KeyParameter(key)
    private val cipher = GCMBlockCipher.newInstance(AESEngine.newInstance())

    override fun seal(nonce: ByteArray, plain: ByteArray): ByteArray = run(true, nonce, plain)

    override fun open(nonce: ByteArray, sealed: ByteArray): ByteArray = try {
        run(false, nonce, sealed)
    } catch (e: InvalidCipherTextException) {
        throw DeviceSyncAuthException(RecordCipher.AUTH_FAILED)
    }

    private fun run(encrypt: Boolean, nonce: ByteArray, input: ByteArray): ByteArray {
        cipher.init(encrypt, AEADParameters(key, RecordCipher.TAG_SIZE * 8, nonce))
        val out = ByteArray(cipher.getOutputSize(input.size))
        cipher.doFinal(out, cipher.processBytes(input, 0, input.size, out, 0))
        return out
    }
}

/** The platform's GCM, which uses the processor's AES instructions. Throws whatever its provider throws. */
internal class PlatformRecordCipher(key: ByteArray) : RecordCipher {
    private val key = SecretKeySpec(key, "AES")
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")

    override fun seal(nonce: ByteArray, plain: ByteArray): ByteArray = run(Cipher.ENCRYPT_MODE, nonce, plain)

    override fun open(nonce: ByteArray, sealed: ByteArray): ByteArray = try {
        run(Cipher.DECRYPT_MODE, nonce, sealed)
    } catch (e: BadPaddingException) { // AEADBadTagException is one
        throw DeviceSyncAuthException(RecordCipher.AUTH_FAILED)
    }

    private fun run(mode: Int, nonce: ByteArray, input: ByteArray): ByteArray {
        cipher.init(mode, key, GCMParameterSpec(RecordCipher.TAG_SIZE * 8, nonce))
        return cipher.doFinal(input)
    }
}

/**
 * The [platform] cipher while it works, else [BouncyCastleRecordCipher] for the rest of the connection. Both give the
 * same bytes for the same key, nonce and plaintext, so doing a record over after a provider failure repeats no nonce
 * with other data. A wrong tag is an answer, not a failure: it is never tried again.
 */
internal class FallbackRecordCipher(key: ByteArray, platform: (ByteArray) -> RecordCipher?) : RecordCipher {
    private var platform: RecordCipher? = orNull { platform(key) }
    private val safe = BouncyCastleRecordCipher(key)

    override fun seal(nonce: ByteArray, plain: ByteArray): ByteArray =
        onPlatform(plain.size + RecordCipher.TAG_SIZE) { it.seal(nonce, plain) } ?: safe.seal(nonce, plain)

    override fun open(nonce: ByteArray, sealed: ByteArray): ByteArray =
        onPlatform(sealed.size - RecordCipher.TAG_SIZE) { it.open(nonce, sealed) } ?: safe.open(nonce, sealed)

    private inline fun onPlatform(expectedSize: Int, block: (RecordCipher) -> ByteArray): ByteArray? {
        val out = platform?.let { orNull { block(it) } }?.takeIf { it.size == expectedSize }
        if (out == null) platform = null
        return out
    }

    /** Null when the provider fails; a [DeviceSyncAuthException] passes through. */
    private inline fun <T> orNull(block: () -> T): T? = try {
        block()
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: RuntimeException) {
        null
    }
}
