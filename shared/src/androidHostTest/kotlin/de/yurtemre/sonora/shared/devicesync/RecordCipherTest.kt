package de.yurtemre.sonora.shared.devicesync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.security.ProviderException
import javax.crypto.IllegalBlockSizeException
import javax.crypto.NoSuchPaddingException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * The platform's AES-GCM and BouncyCastle's behind [SecureChannel]: phones with an older version only have the second,
 * so both must write and accept the same bytes, and a failing provider must change nothing but the speed.
 */
class RecordCipherTest {
    private val keyingMaterial = ByteArray(32) { (it * 7 + 3).toByte() }
    private val frames = listOf(
        Frame.Done, Frame.Error(ErrorFrame("e1", "first")), Frame.Chunk(ByteArray(FrameCodec.CHUNK) { it.toByte() }),
    )

    private val old: (ByteArray) -> RecordCipher? = { null }
    private val new: (ByteArray) -> RecordCipher? = ::PlatformRecordCipher

    private fun channel(bytes: ByteArray, out: ByteArrayOutputStream, role: Role, cipher: (ByteArray) -> RecordCipher?) =
        SecureChannel(DataInputStream(ByteArrayInputStream(bytes)), DataOutputStream(out), keyingMaterial, role, cipher)

    private fun write(frames: List<Frame>, role: Role, cipher: (ByteArray) -> RecordCipher?): ByteArray {
        val wire = ByteArrayOutputStream()
        val channel = channel(ByteArray(0), wire, role, cipher)
        frames.forEach(channel::send)
        return wire.toByteArray()
    }

    private fun read(wire: ByteArray, role: Role, cipher: (ByteArray) -> RecordCipher?, count: Int = frames.size): List<Frame> {
        val channel = channel(wire, ByteArrayOutputStream(), role, cipher)
        return List(count) { channel.receive() }
    }

    private fun peer(role: Role) = if (role == Role.Sender) Role.Receiver else Role.Sender

    /** Passes on to [target] and notes every call; [failOn] lets chosen calls fail instead. */
    private class Watched(
        private val target: RecordCipher,
        private val nonces: MutableList<String>,
        private val failOn: (call: Int) -> Exception? = { null },
    ) : RecordCipher {
        private var calls = 0
        private fun note(nonce: ByteArray) {
            nonces += nonce.joinToString("") { "%02x".format(it) }
            failOn(calls++)?.let { throw it }
        }
        override fun seal(nonce: ByteArray, plain: ByteArray): ByteArray { note(nonce); return target.seal(nonce, plain) }
        override fun open(nonce: ByteArray, sealed: ByteArray): ByteArray { note(nonce); return target.open(nonce, sealed) }
    }

    @Test fun theBytesOnTheWireAreThoseOfTheVersionWithoutThePlatformCipher() {
        // Taken from SecureChannel before it used the platform's cipher.
        val expected = mapOf(
            Role.Sender to "05bac3f4adfdd6cff4720b8c233d4b222a1ba411d148731ad61dd29ab137788d",
            Role.Receiver to "30113db512108cbfe010116f2f639076f60fac98539fcb6027b00a0e371f583d",
        )
        for ((role, hash) in expected) for (cipher in listOf(old, new)) {
            val digest = MessageDigest.getInstance("SHA-256").digest(write(frames, role, cipher))
            assertEquals(hash, digest.joinToString("") { "%02x".format(it) }, "$role")
        }
    }

    @Test fun anOldAndANewPhoneUnderstandEachOtherInBothDirections() {
        for (role in Role.entries) {
            assertEquals(frames, read(write(frames, role, old), peer(role), new), "old $role to new")
            assertEquals(frames, read(write(frames, role, new), peer(role), old), "new $role to old")
        }
    }

    @Test fun thePlatformCipherDoesTheWorkAndNoNonceRepeats() {
        val nonces = mutableListOf<String>()
        val watched: (ByteArray) -> RecordCipher? = { Watched(PlatformRecordCipher(it), nonces) }
        val many = List(300) { Frame.Done }
        val wire = write(many, Role.Sender, watched)
        assertEquals(300, nonces.size)
        assertEquals(300, nonces.toSet().size)
        nonces.clear()
        assertEquals(many, read(wire, Role.Receiver, watched, 300))
        assertEquals(300, nonces.toSet().size)
    }

    @Test fun aTamperedRecordIsRefusedByBoth() {
        val record = write(listOf(frames[1]), Role.Sender, new)
        for (i in 4 until record.size) {
            val tampered = record.copyOf().also { it[i] = (it[i].toInt() xor 0x01).toByte() }
            for (cipher in listOf(old, new)) {
                val e = assertFailsWith<DeviceSyncAuthException>("byte $i") { read(tampered, Role.Receiver, cipher, 1) }
                assertEquals("record_auth_failed", e.message)
            }
        }
    }

    @Test fun aTamperedRecordIsAnAnswerAndNoReasonToFallBack() {
        val key = ByteArray(32) { it.toByte() }
        val nonce = ByteArray(12)
        val sealed = BouncyCastleRecordCipher(key).seal(nonce, byteArrayOf(1, 2, 3))
        val asked = mutableListOf<String>()
        val cipher = FallbackRecordCipher(key) { Watched(PlatformRecordCipher(it), asked) }
        val tampered = sealed.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
        assertFailsWith<DeviceSyncAuthException> { cipher.open(nonce, tampered) }
        // Had the other cipher tried it again, the platform's would not be asked any more.
        assertContentEquals(byteArrayOf(1, 2, 3), cipher.open(nonce, sealed))
        assertEquals(2, asked.size)
    }

    @Test fun aReplayedOrShortenedRecordIsRefused() {
        val record = write(listOf(frames[1]), Role.Sender, new)
        assertFailsWith<DeviceSyncAuthException> { read(record + record, Role.Receiver, new, 2) }
        val short = record.copyOf(record.size - 1).also { it[3] = (it[3] - 1).toByte() }
        assertFailsWith<DeviceSyncAuthException> { read(short, Role.Receiver, new, 1) }
    }

    private val failures = listOf(ProviderException("x"), IllegalBlockSizeException("x"), IllegalStateException("x"))

    @Test fun aProviderThatFailsHalfwayChangesNoByteAndIsNotAskedAgain() {
        val expected = write(frames, Role.Sender, old)
        for (failure in failures) {
            val nonces = mutableListOf<String>()
            val failing: (ByteArray) -> RecordCipher? = { key -> Watched(PlatformRecordCipher(key), nonces) { call -> failure.takeIf { call == 1 } } }
            assertContentEquals(expected, write(frames, Role.Sender, failing), "$failure")
            assertEquals(2, nonces.size)
            nonces.clear()
            assertEquals(frames, read(expected, Role.Receiver, failing), "$failure")
            assertEquals(2, nonces.size)
        }
    }

    @Test fun aProviderThatFailsNeverLetsATamperedRecordThrough() {
        val tampered = write(listOf(frames[1]), Role.Sender, old).also { it[20] = (it[20].toInt() xor 0x01).toByte() }
        for (failure in failures) {
            val failing: (ByteArray) -> RecordCipher? = { key -> Watched(PlatformRecordCipher(key), mutableListOf()) { failure } }
            assertFailsWith<DeviceSyncAuthException>("$failure") { read(tampered, Role.Receiver, failing, 1) }
        }
    }

    @Test fun withoutAProviderOrWithOneThatReturnsTooLittleTheChannelStillWorks() {
        val missing: (ByteArray) -> RecordCipher? = { throw NoSuchPaddingException("x") }
        val truncating: (ByteArray) -> RecordCipher? = {
            object : RecordCipher {
                override fun seal(nonce: ByteArray, plain: ByteArray) = plain
                override fun open(nonce: ByteArray, sealed: ByteArray) = sealed
            }
        }
        for (cipher in listOf(missing, truncating)) {
            val wire = write(frames, Role.Sender, cipher)
            assertContentEquals(write(frames, Role.Sender, old), wire)
            assertEquals(frames, read(wire, Role.Receiver, cipher))
        }
    }
}
