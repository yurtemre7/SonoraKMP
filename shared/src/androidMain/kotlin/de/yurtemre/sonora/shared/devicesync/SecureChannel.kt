package de.yurtemre.sonora.shared.devicesync

import java.io.DataInputStream
import java.io.DataOutputStream
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.HKDFParameters

/**
 * Authenticated encrypted device sync frames after pairing (DSYNC-03). Each [Frame] is encoded with [FrameCodec]
 * and sealed as one AES-256-GCM record `[len:int][ciphertext ‖ 16-byte tag]`. Keys and 4-byte nonce prefixes come
 * from HKDF-SHA256 over the J-PAKE keying material, one pair per direction (`c2s` receiver → sender, `s2c`
 * sender → receiver); the nonce is prefix ‖ 64-bit big-endian record counter from 0, so a replayed, reordered,
 * reflected or altered record fails its tag check → [DeviceSyncAuthException]. After any send or receive failure
 * the channel is broken: both directions then throw [DeviceSyncProtocolException].
 *
 * GCM is the platform's, which is many times faster; if its provider is missing or fails, BouncyCastle's takes over
 * with the same bytes on the wire ([FallbackRecordCipher]). The handshake and HKDF are always BouncyCastle's.
 * [send] and [receive] block; [send] may be called from another thread than [receive].
 */
class SecureChannel internal constructor(
    private val input: DataInputStream,
    private val output: DataOutputStream,
    keyingMaterial: ByteArray,
    role: Role,
    platformCipher: (ByteArray) -> RecordCipher?,
) {
    constructor(input: DataInputStream, output: DataOutputStream, keyingMaterial: ByteArray, role: Role) :
        this(input, output, keyingMaterial, role, ::PlatformRecordCipher)

    private class Direction(keyingMaterial: ByteArray, info: String, platformCipher: (ByteArray) -> RecordCipher?) {
        val cipher: RecordCipher
        private val prefix: ByteArray
        private var counter = 0L

        init {
            val okm = ByteArray(KEY_SIZE + PREFIX_SIZE)
            HKDFBytesGenerator(SHA256Digest()).apply {
                init(HKDFParameters(keyingMaterial, ByteArray(0), info.encodeToByteArray()))
                generateBytes(okm, 0, okm.size)
            }
            val key = okm.copyOf(KEY_SIZE)
            cipher = FallbackRecordCipher(key, platformCipher)
            key.fill(0)
            prefix = okm.copyOfRange(KEY_SIZE, okm.size)
            okm.fill(0)
        }

        /** The next record's nonce; the counter moves on whatever becomes of the record. */
        fun nextNonce(): ByteArray {
            check(counter != Long.MAX_VALUE) { "Record counter exhausted" }
            val nonce = prefix.copyOf(NONCE_SIZE)
            for (i in 0 until 8) nonce[PREFIX_SIZE + i] = (counter ushr (56 - 8 * i)).toByte()
            counter++
            return nonce
        }
    }

    private val c2s = Direction(keyingMaterial, "sonora-sync v1 c2s", platformCipher)
    private val s2c = Direction(keyingMaterial, "sonora-sync v1 s2c", platformCipher)
    private val outgoing = if (role == Role.Sender) s2c else c2s
    private val incoming = if (role == Role.Sender) c2s else s2c
    private val sendLock = Any()
    private val receiveLock = Any()
    @Volatile private var broken = false

    fun send(frame: Frame) {
        val plain = FrameCodec.encode(frame)
        synchronized(sendLock) {
            checkUsable()
            breakOnFailure {
                val sealed = outgoing.cipher.seal(outgoing.nextNonce(), plain)
                output.writeInt(sealed.size)
                output.write(sealed)
                output.flush()
            }
        }
    }

    fun receive(): Frame = synchronized(receiveLock) {
        checkUsable()
        breakOnFailure {
            val length = input.readInt()
            if (length !in TAG_SIZE..MAX_RECORD) throw DeviceSyncProtocolException("Bad record length $length")
            val sealed = ByteArray(length).also(input::readFully)
            val plain = incoming.cipher.open(incoming.nextNonce(), sealed)
            val (type, payloadLength) = FrameCodec.decodeHeader(plain)
            if (payloadLength != plain.size - FrameCodec.HEADER_SIZE) throw DeviceSyncProtocolException("Record/frame length mismatch")
            FrameCodec.decodeBody(type, plain.copyOfRange(FrameCodec.HEADER_SIZE, plain.size))
        }
    }

    private fun checkUsable() {
        if (broken) throw DeviceSyncProtocolException("Channel broken by an earlier failure")
    }

    /** Any failure leaves the stream position or the counters out of step with the peer: refuse further use. */
    private inline fun <T> breakOnFailure(block: () -> T): T =
        try {
            block()
        } catch (e: Throwable) {
            broken = true
            throw e
        }

    private companion object {
        const val KEY_SIZE = 32
        const val PREFIX_SIZE = 4
        const val NONCE_SIZE = 12
        const val TAG_SIZE = RecordCipher.TAG_SIZE
        const val MAX_RECORD = FrameCodec.HEADER_SIZE + FrameCodec.MAX_CONTROL + TAG_SIZE
    }
}
