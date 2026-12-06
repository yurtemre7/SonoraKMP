package de.yurtemre.sonora.jam

import de.yurtemre.sonora.devicesync.DiscoveryHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

/**
 * The shared LAN search for Jams: the join screen ([discover]) and the optional background warm-up ([warm]) hold
 * one [DiscoveryHub] search, so the Jams are already listed when the join screen opens.
 */
class JamDiscoveryHub(
    scope: CoroutineScope,
    upstream: () -> Flow<List<DiscoveredJam>>,
    graceMs: Long = DiscoveryHub.GRACE_MS,
) : DiscoveryHub<DiscoveredJam>(scope, upstream, graceMs)
