package de.yurtemre.sonora.shared.jam

import de.yurtemre.sonora.shared.model.Song

/**
 * Common ground: which songs does everyone in a Jam own? Opt-in, per Jam, LAN only (D-97).
 *
 * Nobody sends a title or an artist. Every opted-in device sends [hash]es instead: a truncated SHA-256 over the Jam's
 * session salt and the normalized (title, artist) of each of its songs. The salt is made by the host when it opts in,
 * travels in the Jam state over the encrypted Jam channel, lives in memory only and changes every time the host opts
 * in again, so hashes of one session say nothing about another and cannot be matched against a precomputed table of
 * well-known songs. The host intersects the lists ([CommonGroundRoom]) and sends back only the hashes every opted-in
 * device has; each device then finds those hashes among its own songs.
 */
object CommonGround {
    /** Hex characters kept of each hash (64 bits: collisions are negligible for a library, and the frame stays small). */
    const val HASH_LENGTH = 16

    /** Most hashes in one frame (about 1 MB of JSON, well inside the frame limit); a larger library is cut off. */
    const val MAX_HASHES = 50_000

    /** Longest salt a device accepts from a host. */
    const val MAX_SALT_LENGTH = 64

    /** Whether [salt] is a usable session salt (non-blank, bounded). */
    fun isValidSalt(salt: String?): Boolean = salt != null && salt.isNotBlank() && salt.length <= MAX_SALT_LENGTH

    /**
     * The text that is hashed for a song: lower-cased title and artist with everything but letters and digits
     * collapsed to single spaces, so case, punctuation and spacing differences between two phones' tags do not matter.
     * Stable by contract: changing it changes every hash.
     */
    fun normalize(title: String, artist: String): String = fold(title) + UNIT_SEPARATOR + fold(artist)

    /** The hash of one song under [salt] ([HASH_LENGTH] lower-case hex characters). */
    fun hash(salt: String, title: String, artist: String): String {
        val digest = Sha256.digest((salt + SALT_SEPARATOR + normalize(title, artist)).encodeToByteArray())
        val hex = StringBuilder(HASH_LENGTH)
        for (i in 0 until HASH_LENGTH / 2) {
            val b = digest[i].toInt() and 0xFF
            hex.append(HEX[b ushr 4]).append(HEX[b and 0xF])
        }
        return hex.toString()
    }

    /**
     * [library] by hash under [salt]. Songs that normalize alike (two files of one song) share a hash; the one with
     * the lowest id represents it. Holds at most [MAX_HASHES] entries.
     */
    fun index(salt: String, library: List<Song>): Map<String, Song> {
        val out = LinkedHashMap<String, Song>()
        for (song in library.sortedBy { it.id }) {
            if (out.size >= MAX_HASHES) break
            out.getOrPut(hash(salt, song.title, song.artist)) { song }
        }
        return out
    }

    private fun fold(s: String): String {
        val out = StringBuilder(s.length)
        var gap = false
        for (c in s.lowercase()) {
            if (c.isLetterOrDigit()) {
                if (gap && out.isNotEmpty()) out.append(' ')
                gap = false
                out.append(c)
            } else {
                gap = true
            }
        }
        return out.toString()
    }

    private const val UNIT_SEPARATOR = '\u001F'
    private const val SALT_SEPARATOR = '\u0000'
    private const val HEX = "0123456789abcdef"
}

/**
 * The host's side of one Common ground session (pure; the caller moves the frames): its own hashes, the hashes each
 * opted-in guest sent, and what all of them have. Guests that did not opt in never appear. A guest that sends an
 * empty list opts out again.
 */
class CommonGroundRoom(val salt: String, hostHashes: Collection<String>) {
    private val host: Set<String> = hostHashes.toSet()
    private val guests = LinkedHashMap<String, Set<String>>()

    /** Ids of the guests that opted in, in the order they did. */
    val guestIds: List<String> get() = guests.keys.toList()

    /** People that took part: the host and every opted-in guest. */
    val participants: Int get() = 1 + guests.size

    /** Records [hashes] as guest [id]'s songs (an empty list opts it out). */
    fun submit(id: String, hashes: Collection<String>) {
        if (hashes.isEmpty()) guests.remove(id) else guests[id] = hashes.toSet()
    }

    /** The guest left or dropped: it no longer counts. */
    fun remove(id: String) {
        guests.remove(id)
    }

    /** Hashes everyone has; empty while no guest opted in (a lone host has nothing to compare with). */
    fun common(): Set<String> {
        if (guests.isEmpty()) return emptySet()
        var all = host
        for (g in guests.values) all = all.intersect(g)
        return all
    }
}

/** SHA-256 in plain Kotlin (the common code has no platform digest). */
internal object Sha256 {
    private val K = longArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
        0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
        0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
        0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
    ).map { it.toInt() }.toIntArray()

    private val INITIAL = longArrayOf(
        0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
    ).map { it.toInt() }.toIntArray()

    private fun Int.rotr(n: Int) = (this ushr n) or (this shl (32 - n))

    fun digest(message: ByteArray): ByteArray {
        val bitLength = message.size.toLong() * 8
        val padded = ByteArray(((message.size + 8) / 64 + 1) * 64)
        message.copyInto(padded)
        padded[message.size] = 0x80.toByte()
        for (i in 0 until 8) padded[padded.size - 1 - i] = (bitLength ushr (8 * i)).toByte()

        val h = INITIAL.copyOf()
        val w = IntArray(64)
        for (block in 0 until padded.size / 64) {
            val base = block * 64
            for (t in 0 until 16) {
                val o = base + t * 4
                w[t] = ((padded[o].toInt() and 0xFF) shl 24) or ((padded[o + 1].toInt() and 0xFF) shl 16) or
                    ((padded[o + 2].toInt() and 0xFF) shl 8) or (padded[o + 3].toInt() and 0xFF)
            }
            for (t in 16 until 64) {
                val s0 = w[t - 15].rotr(7) xor w[t - 15].rotr(18) xor (w[t - 15] ushr 3)
                val s1 = w[t - 2].rotr(17) xor w[t - 2].rotr(19) xor (w[t - 2] ushr 10)
                w[t] = w[t - 16] + s0 + w[t - 7] + s1
            }
            var a = h[0]; var b = h[1]; var c = h[2]; var d = h[3]
            var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
            for (t in 0 until 64) {
                val s1 = e.rotr(6) xor e.rotr(11) xor e.rotr(25)
                val ch = (e and f) xor (e.inv() and g)
                val t1 = hh + s1 + ch + K[t] + w[t]
                val s0 = a.rotr(2) xor a.rotr(13) xor a.rotr(22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val t2 = s0 + maj
                hh = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2
            }
            h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
        }
        val out = ByteArray(32)
        for (i in 0 until 8) for (j in 0 until 4) out[i * 4 + j] = (h[i] ushr (24 - 8 * j)).toByte()
        return out
    }
}
