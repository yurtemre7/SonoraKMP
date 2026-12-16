package de.yurtemre.sonora.shared.platform

import de.yurtemre.sonora.shared.net.CachedResponse
import de.yurtemre.sonora.shared.net.ResponseCache
import java.io.File
import java.security.MessageDigest

/**
 * Disk cache for online responses under the app's cache directory (the system may clear it; entries are only a
 * speed-up). One file per key: `<expiresAtMs>\n<status>\n<body>`.
 */
class FileResponseCache(private val dir: File) : ResponseCache {
    private fun fileFor(key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, hash)
    }

    override fun get(key: String, nowMs: Long): CachedResponse? = try {
        val f = fileFor(key)
        if (!f.isFile) null else {
            val text = f.readText()
            val a = text.indexOf('\n')
            val b = text.indexOf('\n', a + 1)
            val expires = text.substring(0, a).toLong()
            if (expires <= nowMs) { f.delete(); null }
            else CachedResponse(text.substring(a + 1, b).toInt(), text.substring(b + 1), expires)
        }
    } catch (e: Exception) {
        null // unreadable or corrupt entry: treat as a miss
    }

    override fun put(key: String, value: CachedResponse) {
        try {
            dir.mkdirs()
            val f = fileFor(key)
            val tmp = File(dir, "${f.name}.${Thread.currentThread().id}.tmp")
            tmp.writeText("${value.expiresAtMs}\n${value.status}\n${value.body}")
            if (!tmp.renameTo(f)) {
                f.delete()
                if (!tmp.renameTo(f)) tmp.delete()
            }
        } catch (e: Exception) {
            // cache is best effort
        }
    }

    override fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }
}
