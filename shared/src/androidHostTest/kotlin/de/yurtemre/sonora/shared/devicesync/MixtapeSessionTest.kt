package de.yurtemre.sonora.shared.devicesync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.util.Collections
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFails
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** D-102: mixtape offers over the real server and client on loopback (pairing and encryption unchanged). */
class MixtapeSessionTest {
    private class MemorySource(private val data: Map<Int, ByteArray>) : SyncFileSource {
        val opened: MutableList<Int> = Collections.synchronizedList(mutableListOf())
        override fun open(file: ManifestFile): InputStream {
            opened += file.id
            return ByteArrayInputStream(data.getValue(file.id))
        }
    }

    private class MemorySink : SyncFileSink {
        private val inProgress = mutableMapOf<Int, ByteArrayOutputStream>()
        val committed = mutableMapOf<Int, ByteArray>()
        override fun begin(file: ManifestFile): OutputStream = ByteArrayOutputStream().also { inProgress[file.id] = it }
        override fun commit(file: ManifestFile, sha256Hex: String) {
            committed[file.id] = inProgress.remove(file.id)!!.toByteArray()
        }
        override fun abort(file: ManifestFile) {
            inProgress.remove(file.id)
        }
    }

    private val bytes = mapOf(0 to Random(1).nextBytes(150_000), 1 to Random(2).nextBytes(900))
    private val secret = mapOf(7 to Random(3).nextBytes(500))
    private val loopback = InetAddress.getLoopbackAddress().hostAddress!!
    private val servers = mutableListOf<DeviceSyncServer>()

    private val offer = checkNotNull(
        MixtapeWire.build(
            protocol = 1,
            playlistName = "Road trip",
            sleeve = MixtapeSleeve("Side A", "Drive safe", "Mia"),
            songs = listOf(
                MixtapeSong("/music/A/one.mp3", bytes.getValue(0).size.toLong(), "One", "Ann", 1000),
                MixtapeSong("/music/B/two.flac", bytes.getValue(1).size.toLong(), "Two", "Bob", 2000),
            ),
            deviceId = "sender-id",
            deviceName = "Sender phone",
            commonRoot = "/music",
        ),
    )

    private fun start(manifest: Manifest, source: SyncFileSource): Pair<DeviceSyncServer, Int> {
        val server = DeviceSyncServer({ manifest }, source, { 1_000_000L })
        servers += server
        return server to server.start()
    }

    @AfterTest fun stop() = servers.forEach { it.stop() }

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(60_000) { block() } }

    private val receiverHello = Hello(1, "receiver-id", "Receiver phone", mixtape = true)

    @Test fun mixtapeIsOfferedAndFetchedWithTheExistingTransport() = test {
        val source = MemorySource(bytes)
        val (server, port) = start(offer.manifest, source)
        val client = DeviceSyncClient()
        val m = client.connect(loopback, port, server.code.value, receiverHello)
        assertEquals("Road trip", assertNotNull(m.mixtape).playlistName)
        assertEquals(listOf("A/one.mp3", "B/two.flac"), m.mixtape!!.tracks.map { it.relPath })
        val sink = MemorySink()
        val result = client.fetch(listOf(0, 1), sink) {}
        assertEquals(listOf(0, 1), result.committed)
        assertContentEquals(bytes.getValue(0), sink.committed[0])
        assertContentEquals(bytes.getValue(1), sink.committed[1])
        client.close()
    }

    @Test fun clientRefusesToAskForAFileOutsideTheOffer() = test {
        val source = MemorySource(bytes + secret)
        val (server, port) = start(offer.manifest, source)
        val client = DeviceSyncClient()
        client.connect(loopback, port, server.code.value, receiverHello)
        assertFailsWith<IllegalArgumentException> { client.fetch(listOf(0, 7), MemorySink()) {} }
        client.abort()
        assertEquals(emptyList(), source.opened.toList())
    }

    /** A receiver that bypasses [DeviceSyncClient] and asks for what it should not get. */
    private fun rawReceiver(port: Int, code: String, hello: Hello, script: (SecureChannel, Manifest?) -> Unit) {
        Socket(loopback, port).use { socket ->
            socket.soTimeout = 20_000
            val input = DataInputStream(socket.getInputStream().buffered())
            val output = DataOutputStream(socket.getOutputStream().buffered())
            val key = JpakeHandshake.run(input, output, code, Role.Receiver, hello.deviceId)
            val channel = SecureChannel(input, output, key, Role.Receiver)
            channel.send(Frame.Hello(hello))
            val assembler = ManifestTransfer.Assembler()
            var manifest: Manifest? = null
            while (manifest == null) {
                when (val f = channel.receive()) {
                    is Frame.ManifestPart -> manifest = assembler.add(f)
                    else -> {
                        script(channel, null)
                        return
                    }
                }
            }
            script(channel, manifest)
        }
    }

    @Test fun serverRejectsAFetchOutsideTheMixtapeAndSendsNoFile() = test {
        val source = MemorySource(bytes + secret)
        val (server, port) = start(offer.manifest, source)
        rawReceiver(port, server.code.value, receiverHello) { channel, manifest ->
            assertNotNull(manifest)
            // Id 7 exists in the sender's source but is not in the offer; id 0 is, and must not leak along with it.
            channel.send(Frame.FetchFrame(Fetch(listOf(0, 7))))
            val reply = channel.receive()
            assertEquals(DeviceSyncServer.ERROR_UNKNOWN_FILE, assertIs<Frame.Error>(reply).value.code)
            assertFails { channel.receive() } // the session is over
        }
        assertEquals(emptyList(), source.opened.toList())
    }

    @Test fun serverDoesNotServeFingerprintsForAMixtape() = test {
        val source = MemorySource(bytes)
        val (server, port) = start(offer.manifest, source)
        rawReceiver(port, server.code.value, receiverHello) { channel, _ ->
            channel.send(Frame.FingerprintRequestFrame(FingerprintRequest(listOf(0))))
            assertEquals(DeviceSyncServer.ERROR_UNEXPECTED_FRAME, assertIs<Frame.Error>(channel.receive()).value.code)
        }
        assertEquals(emptyList(), source.opened.toList())
    }

    @Test fun receiverThatDoesNotKnowMixtapesGetsACleanError() = test {
        val (server, port) = start(offer.manifest, MemorySource(bytes))
        val old = Hello(1, "old-receiver", "Old phone") // what an older app sends: no mixtape key, reads as false
        assertEquals(false, old.mixtape)
        val e = assertFailsWith<DeviceSyncProtocolException> {
            DeviceSyncClient().connect(loopback, port, server.code.value, old)
        }
        assertEquals(DeviceSyncServer.ERROR_MIXTAPE_UNSUPPORTED, e.message)
    }

    @Test fun inconsistentOfferIsNotSent() = test {
        val broken = offer.manifest.copy(files = offer.manifest.files.take(1))
        val (server, port) = start(broken, MemorySource(bytes))
        val e = assertFailsWith<DeviceSyncProtocolException> {
            DeviceSyncClient().connect(loopback, port, server.code.value, receiverHello)
        }
        assertEquals(DeviceSyncServer.ERROR_MIXTAPE_INVALID, e.message)
    }

    @Test fun senderRefusesAnOfferWithAMaliciousPath() = test {
        val evil = offer.manifest.mixtape!!.let { it.copy(tracks = listOf(it.tracks[0].copy(relPath = "../../evil.mp3"))) }
        val manifest = offer.manifest.copy(mixtape = evil, files = MixtapeWire.filesFor(evil))
        assertTrue(MixtapeWire.isConsistent(manifest)) // consistent, but unsafe: only the validator catches it
        val (server, port) = start(manifest, MemorySource(bytes))
        val e = assertFailsWith<DeviceSyncProtocolException> {
            DeviceSyncClient().connect(loopback, port, server.code.value, receiverHello)
        }
        assertEquals(DeviceSyncServer.ERROR_MIXTAPE_INVALID, e.message)
    }

    @Test fun clientRejectsAHostileSenderOffer() = test {
        val evil = offer.manifest.mixtape!!.let { it.copy(tracks = listOf(it.tracks[0].copy(relPath = "../../evil.mp3"))) }
        val manifest = offer.manifest.copy(mixtape = evil, files = MixtapeWire.filesFor(evil))
        val serverSocket = java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        kotlin.concurrent.thread(isDaemon = true) {
            serverSocket.use {
                it.accept().use { socket ->
                    val input = DataInputStream(socket.getInputStream().buffered())
                    val output = DataOutputStream(socket.getOutputStream().buffered())
                    val key = JpakeHandshake.run(input, output, "246810", Role.Sender, "hostile")
                    val channel = SecureChannel(input, output, key, Role.Sender)
                    channel.receive() as Frame.Hello
                    ManifestTransfer.split(manifest).forEach(channel::send)
                    runCatching { channel.receive() }
                }
            }
        }
        val e = assertFailsWith<DeviceSyncProtocolException> {
            DeviceSyncClient().connect(loopback, serverSocket.localPort, "246810", receiverHello)
        }
        assertEquals(DeviceSyncServer.ERROR_MIXTAPE_INVALID, e.message)
    }

    @Test fun normalSenderIsUnaffectedByAMixtapeAwareReceiver() = test {
        val plain = Manifest(1, "sender-id", "Sender phone", SyncBundle("{}", SyncStats()), offer.manifest.files)
        val (server, port) = start(plain, MemorySource(bytes))
        val client = DeviceSyncClient()
        val m = client.connect(loopback, port, server.code.value, receiverHello)
        assertNull(m.mixtape)
        client.abort()
    }
}
