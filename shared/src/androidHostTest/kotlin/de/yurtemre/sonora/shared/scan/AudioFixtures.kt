package de.yurtemre.sonora.shared.scan

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File

/** Minimal real audio files for host tests: ID3v2.4 + MPEG frames that jaudiotagger reads like a normal MP3. */
internal object AudioFixtures {
    private fun syncsafe(v: Int) = byteArrayOf(((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(), ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte())
    private fun be32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    private fun frame(id: String, body: ByteArray) = id.encodeToByteArray() + syncsafe(body.size) + byteArrayOf(0, 0) + body
    private fun text(id: String, s: String) = frame(id, byteArrayOf(3) + s.encodeToByteArray())

    /** Writes an MP3 with a title, optional USLT [uslt] text and optional SYLT lines ([sylt], text to ms). */
    fun mp3(file: File, title: String, uslt: String? = null, sylt: List<Pair<String, Long>> = emptyList(), genre: String? = null): File {
        var frames = text("TIT2", title) + text("TPE1", "Artist") + text("TALB", "Album")
        if (genre != null) frames += text("TCON", genre)
        if (uslt != null) frames += frame("USLT", byteArrayOf(3) + "eng".encodeToByteArray() + byteArrayOf(0) + uslt.encodeToByteArray())
        if (sylt.isNotEmpty()) {
            var body = byteArrayOf(3) + "eng".encodeToByteArray() + byteArrayOf(2, 1, 0)
            for ((t, ms) in sylt) body += t.encodeToByteArray() + byteArrayOf(0) + be32(ms)
            frames += frame("SYLT", body)
        }
        val payload = frames + ByteArray(64)
        val tag = "ID3".encodeToByteArray() + byteArrayOf(4, 0, 0) + syncsafe(payload.size) + payload
        // MPEG1 layer III, 128 kbps, 44.1 kHz: 417-byte frames.
        val mpeg = ByteArray(417).also { it[0] = 0xFF.toByte(); it[1] = 0xFB.toByte(); it[2] = 0x90.toByte(); it[3] = 0x44 }
        val audio = ByteArrayOutputStream().apply { repeat(40) { write(mpeg) } }.toByteArray()
        file.parentFile?.mkdirs()
        file.writeBytes(tag + audio)
        return file
    }

    /** A [Context] good enough for the scanners on the host: only app-private directories. */
    class HostContext(private val files: File) : android.content.ContextWrapper(null) {
        override fun getFilesDir(): File = files.apply { mkdirs() }
        override fun getCacheDir(): File = File(files, "cache").apply { mkdirs() }
        override fun getApplicationContext(): Context = this
    }
}
