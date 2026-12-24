package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.fileops.AudioContainer
import java.io.File
import java.nio.ByteBuffer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * M4A files with 64-bit chunk offsets (`co64`): the tag library moves the audio when the tags in front of it grow, but
 * leaves these offsets as they were, so the file would play noise.
 */
class Mp4LongOffsetsTest {
    private val dir = File.createTempFile("mp4", "").also { it.delete(); it.mkdirs() }

    @AfterTest fun cleanup() { dir.deleteRecursively() }

    private class Atom(val type: String, val start: Int, val body: Int, val end: Int)

    private fun atoms(b: ByteArray, from: Int = 0, to: Int = b.size): List<Atom> = buildList {
        var at = from
        while (at + 8 <= to) {
            val size = ByteBuffer.wrap(b, at, 4).int
            add(Atom(String(b, at + 4, 4, Charsets.ISO_8859_1), at, at + 8, at + size))
            at += size
        }
    }

    private fun atom(type: String, body: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray(Charsets.ISO_8859_1)).put(body).array()

    /** The atoms of [b] with the one chunk offset table replaced: by a `co64` ([long]) or kept, pointing at [audioAt]. */
    private fun withOffset(b: ByteArray, long: Boolean, audioAt: Long): ByteArray =
        atoms(b).map { a ->
            val body = b.copyOfRange(a.body, a.end)
            when (a.type) {
                "moov", "trak", "mdia", "minf", "stbl" -> atom(a.type, withOffset(body, long, audioAt))
                "stco" ->
                    if (long) atom("co64", ByteBuffer.allocate(16).putInt(0).putInt(1).putLong(audioAt).array())
                    else atom("stco", ByteBuffer.allocate(12).putInt(0).putInt(1).putInt(audioAt.toInt()).array())
                else -> atom(a.type, body)
            }
        }.fold(ByteArray(0), ByteArray::plus)

    /** The ffmpeg fixture (one chunk of sound) laid out anew. */
    private fun m4a(long: Boolean, indexFirst: Boolean): File {
        val src = javaClass.getResourceAsStream("/tags/tone.m4a")!!.use { it.readBytes() }
        val parts = atoms(src).associate { it.type to src.copyOfRange(it.start, it.end) }
        val head = parts.getValue("ftyp")
        val mdat = parts.getValue("mdat")
        val moovSize = withOffset(parts.getValue("moov"), long, 0).size
        val moov = withOffset(parts.getValue("moov"), long, (head.size + (if (indexFirst) moovSize else 0) + 8).toLong())
        return File(dir, "a.m4a").apply { writeBytes(if (indexFirst) head + moov + mdat else head + mdat + moov) }
    }

    /** The first bytes the player would decode: those the chunk offset points at. */
    private fun soundOf(f: File): ByteArray {
        val b = f.readBytes()
        fun find(from: Int, to: Int): Long? = atoms(b, from, to).firstNotNullOfOrNull { a ->
            when (a.type) {
                "moov", "trak", "mdia", "minf", "stbl" -> find(a.body, a.end)
                "stco" -> ByteBuffer.wrap(b, a.body + 8, 4).int.toLong()
                "co64" -> ByteBuffer.wrap(b, a.body + 8, 8).long
                else -> null
            }
        }
        val at = find(0, b.size)!!.toInt()
        return b.copyOfRange(at, at + 256)
    }

    private val cover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(20_000) { (it * 7).toByte() }

    private fun edit(f: File) {
        val base = TagWriter.read(f, AudioContainer.Mp4, "x")
        TagWriter.write(f, AudioContainer.Mp4, base.copy(title = "New"), base, cover)
    }

    @Test fun aFileWhoseSoundWouldBreakIsRefusedAndLeftAlone() {
        val f = m4a(long = true, indexFirst = true)
        val before = f.readBytes()
        assertFailsWith<Mp4LongOffsetsException> { edit(f) }
        assertContentEquals(before, f.readBytes())
    }

    @Test fun longOffsetsBehindTheSoundCanBeEdited() {
        val f = m4a(long = true, indexFirst = false)
        val sound = soundOf(f)
        edit(f)
        assertContentEquals(sound, soundOf(f))
        assertEquals("New", TagWriter.read(f, AudioContainer.Mp4, "x").title)
    }

    @Test fun shortOffsetsInFrontOfTheSoundCanBeEdited() {
        val f = m4a(long = false, indexFirst = true)
        val sound = soundOf(f)
        edit(f)
        assertContentEquals(sound, soundOf(f))
        assertEquals("New", TagWriter.read(f, AudioContainer.Mp4, "x").title)
    }
}
