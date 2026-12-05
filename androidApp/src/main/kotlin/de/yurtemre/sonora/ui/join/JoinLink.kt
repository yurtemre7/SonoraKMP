package de.yurtemre.sonora.ui.join

import de.yurtemre.sonora.devicesync.DeviceSyncDiscovery
import de.yurtemre.sonora.ui.screens.jam.parseJamAddress

/**
 * What the host's QR code carries: the phone's address and the same one-time 6-digit code that is shown as text
 * (never a key; the code stays only the J-PAKE password, D-73). Format, nothing else is accepted:
 *
 * `sonora://jam?h=<host>&p=<port>&c=<6 digits>` and `sonora://sync?h=<host>&p=<port>&c=<6 digits>`
 *
 * Parsing is strict: exact scheme, one of the two kinds, exactly the keys h, p and c once each in any order, no
 * percent-encoding, no whitespace, at most [MAX_LENGTH] characters.
 */
sealed interface JoinLink {
    val host: String
    val port: Int
    val code: String

    data class Jam(override val host: String, override val port: Int, override val code: String) : JoinLink
    data class DeviceSync(override val host: String, override val port: Int, override val code: String) : JoinLink

    fun toUri(): String = "$SCHEME://${if (this is Jam) KIND_JAM else KIND_SYNC}?h=$host&p=$port&c=$code"

    companion object {
        const val SCHEME = "sonora"
        const val KIND_JAM = "jam"
        const val KIND_SYNC = "sync"
        const val MAX_LENGTH = 120
        const val CODE_LENGTH = 6

        /** The link in [text], or null when it is anything else (malformed, oversized, unknown kind, extra keys...). */
        fun parse(text: String): JoinLink? {
            if (text.length > MAX_LENGTH) return null
            val prefix = "$SCHEME://"
            if (!text.startsWith(prefix)) return null
            val parts = text.substring(prefix.length).split('?')
            if (parts.size != 2) return null
            val kind = parts[0]
            if (kind != KIND_JAM && kind != KIND_SYNC) return null
            val pairs = parts[1].split('&')
            if (pairs.size != 3) return null
            val values = HashMap<String, String>()
            for (pair in pairs) {
                val kv = pair.split('=')
                if (kv.size != 2 || kv[0] !in setOf("h", "p", "c") || kv[1].isEmpty()) return null
                if (values.put(kv[0], kv[1]) != null) return null
            }
            val host = values["h"] ?: return null
            val portText = values["p"] ?: return null
            val code = values["c"] ?: return null
            if (code.length != CODE_LENGTH || !code.all { it in '0'..'9' }) return null
            if (kind == KIND_JAM) {
                val address = parseJamAddress("$host:$portText") ?: return null
                return Jam(address.host, address.port, code)
            }
            val address = DeviceSyncDiscovery.parseManual("$host:$portText") ?: return null
            return DeviceSync(address.first, address.second, code)
        }
    }
}

/** Which kind of join a screen accepts. */
enum class JoinKind { Jam, DeviceSync }

fun JoinLink.kind(): JoinKind = if (this is JoinLink.Jam) JoinKind.Jam else JoinKind.DeviceSync
