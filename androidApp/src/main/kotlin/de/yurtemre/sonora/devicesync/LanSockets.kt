package de.yurtemre.sonora.devicesync

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Sockets to another phone on the same Wi-Fi. A Wi-Fi without internet (a phone's hotspot, a router on its own) is often
 * not Android's default network: mobile data is, and an ordinary socket would leave through that and never arrive.
 */
class LanSockets(private val context: Context) {
    /** An unconnected socket that reaches [host], a numeric address. */
    fun newSocket(host: String): Socket = runCatching { boundToWifi(host) }.getOrNull() ?: Socket()

    /** Null when the default network is fine, or no Wi-Fi of this phone contains [host]. */
    @Suppress("DEPRECATION") // allNetworks: a callback would answer too late for one connection
    private fun boundToWifi(host: String): Socket? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val lan = { caps: NetworkCapabilities? ->
            caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        }
        if (lan(cm.getNetworkCapabilities(cm.activeNetwork))) return null
        val address = InetAddress.getByName(host)
        val wifi = cm.allNetworks.firstOrNull { network ->
            val caps = cm.getNetworkCapabilities(network)
            lan(caps) && caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == false &&
                cm.getLinkProperties(network)?.linkAddresses.orEmpty().any { it.contains(address) }
        } ?: return null
        return wifi.socketFactory.createSocket()
    }

    private fun LinkAddress.contains(other: InetAddress) = sameSubnet(address.address, other.address, prefixLength)

    companion object {
        /** Whether the first [prefixLength] bits of two addresses agree. */
        fun sameSubnet(a: ByteArray, b: ByteArray, prefixLength: Int): Boolean {
            if (a.size != b.size) return false
            return (0 until prefixLength.coerceAtMost(a.size * 8)).all { bit ->
                val mask = 0x80 ushr (bit % 8)
                (a[bit / 8].toInt() and mask) == (b[bit / 8].toInt() and mask)
            }
        }

        /** Whether other phones can reach this one through interface [name]: not mobile data, not a VPN. */
        fun isLan(name: String): Boolean = NOT_LAN.none { name.startsWith(it, ignoreCase = true) }

        /**
         * Whether this phone is on any local network, as a client or as the host of a hotspot (which Android does not
         * list among its networks, so the interfaces are asked). True when they cannot be read.
         */
        suspend fun isOnLan(): Boolean = withContext(Dispatchers.IO) {
            runCatching {
                NetworkInterface.getNetworkInterfaces().toList().any { i ->
                    isLan(i.name) && i.isUp && !i.isLoopback && hasLanAddress(i.inetAddresses.toList())
                }
            }.getOrDefault(true)
        }

        /** An interface that is up without a network has no address, or only a link-local IPv6 one. */
        fun hasLanAddress(addresses: List<InetAddress>): Boolean =
            addresses.any { !it.isLoopbackAddress && (it is Inet4Address || !it.isLinkLocalAddress) }

        private val NOT_LAN = listOf("rmnet", "v4-", "ccmni", "pdp", "ppp", "tun", "tap", "wg", "ipsec", "clat", "seth", "dummy", "ifb")
    }
}
