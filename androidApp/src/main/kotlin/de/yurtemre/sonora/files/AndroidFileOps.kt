package de.yurtemre.sonora.files

import de.yurtemre.sonora.platform.TagFileAccess
import de.yurtemre.sonora.shared.fileops.FileOps
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/** [FileOps] on `java.io.File`. Never throws; a failure is `false` / `null`. */
class AndroidFileOps : FileOps {
    override fun exists(path: String) = File(path).exists()

    override fun size(path: String) = File(path).length()

    override fun listNames(dir: String): List<String> = File(dir).list()?.toList().orEmpty()

    override fun rename(from: String, to: String): Boolean = try {
        val source = File(from)
        val target = File(to)
        // renameTo replaces an existing file on Linux: never let it. A case-only rename on a case-insensitive
        // volume sees the file itself at the target, which is fine.
        (!target.exists() || from.equals(to, ignoreCase = true)) && source.renameTo(target)
    } catch (_: Exception) {
        false
    }

    override fun copy(from: String, to: String): Boolean = try {
        val target = File(to)
        if (target.exists()) false else {
            File(from).inputStream().use { input -> FileOutputStream(target).use { out -> input.copyTo(out); out.fd.sync() } }
            true
        }
    } catch (_: Exception) {
        false
    }

    override fun delete(path: String): Boolean = try { File(path).delete() } catch (_: Exception) { false }

    override fun mkdirs(dir: String): Boolean = try { File(dir).let { it.isDirectory || it.mkdirs() } } catch (_: Exception) { false }

    override fun syncDir(dir: String) = TagFileAccess.OsDirSync.sync(File(dir))

    /**
     * Text only when the file is valid UTF-8: a CUE sheet in another encoding is left alone rather than rewritten
     * with damaged characters (it keeps naming the old file; its same-name rename still happens).
     */
    override fun readText(path: String): String? = try {
        val bytes = File(path).readBytes()
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    } catch (_: Exception) {
        null
    }

    override fun writeText(path: String, text: String): Boolean = try {
        FileOutputStream(path).use { it.write(text.toByteArray(Charsets.UTF_8)); it.fd.sync() }
        true
    } catch (_: Exception) {
        false
    }

    override fun writeBytes(path: String, bytes: ByteArray): Boolean = try {
        File(path).writeBytes(bytes)
        true
    } catch (_: Exception) {
        false
    }

    override fun hash(path: String): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        File(path).inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (_: Exception) {
        null
    }
}
