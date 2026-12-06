package de.yurtemre.sonora.devicesync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * The shared LAN search for device sync senders (D-99): the receiver screen ([discover], through
 * [HubSenderDiscovery]) and the optional background warm-up ([warm]) hold one [DiscoveryHub] search, so the senders
 * (and the remembered ones that still answer) are already listed when the screen opens.
 */
class DeviceSyncDiscoveryHub(
    scope: CoroutineScope,
    upstream: () -> Flow<List<DiscoveredSender>>,
    graceMs: Long = DiscoveryHub.GRACE_MS,
) : DiscoveryHub<DiscoveredSender>(scope, upstream, graceMs)

/**
 * What the device sync controller discovers through: the hub's list, without this phone's own advertisement
 * ([ownServiceName], set while this phone is a sender) so a warm search never offers the phone to itself.
 */
class HubSenderDiscovery(
    private val hub: DiscoveryHub<DiscoveredSender>,
    private val ownServiceName: () -> String? = { null },
) : SenderDiscoverySource {
    override fun discover(): Flow<List<DiscoveredSender>> =
        hub.discover().map { list ->
            val own = ownServiceName()
            if (own == null) list else list.filter { it.serviceName != own }
        }
}
