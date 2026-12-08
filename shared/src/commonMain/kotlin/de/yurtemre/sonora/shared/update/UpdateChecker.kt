package de.yurtemre.sonora.shared.update

import de.yurtemre.sonora.shared.model.UpdateChannel
import de.yurtemre.sonora.shared.repo.api.Clock

sealed interface UpdateFailure {
    data object NoNetwork : UpdateFailure
    data class RateLimited(val resetAtMs: Long) : UpdateFailure
    data class Server(val code: Int) : UpdateFailure
    data object NoAsset : UpdateFailure
    data object Malformed : UpdateFailure
    data class Unknown(val message: String? = null) : UpdateFailure
}

sealed interface UpdateCheckResult {
    data object UpToDate : UpdateCheckResult
    data class Available(
        val release: Release,
        val version: SemVer,
        val apkAsset: ReleaseAsset,
        val checksumAsset: ReleaseAsset,
        val notesMarkdown: String,
    ) : UpdateCheckResult
    data class Failed(val reason: UpdateFailure) : UpdateCheckResult
}

/** Checks GitHub Releases for a newer version than [localVersionName] (SPEC §7). No "skip version" (D-51). */
class UpdateChecker(
    private val client: GitHubReleasesClient,
    private val clock: Clock,
    private val localVersionName: String,
    /** Optional connectivity probe; returns false when there is no validated network. */
    private val isOnline: () -> Boolean = { true },
) {
    suspend fun check(channel: UpdateChannel): UpdateCheckResult {
        if (!isOnline()) return UpdateCheckResult.Failed(UpdateFailure.NoNetwork)
        val local = SemVer.parseLocal(localVersionName)
            ?: return UpdateCheckResult.Failed(UpdateFailure.Unknown("Bad local version $localVersionName"))

        val candidate: Pair<Release, SemVer> = when (channel) {
            UpdateChannel.PreRelease -> when (val r = client.list(20)) {
                is FetchResult.Err -> return UpdateCheckResult.Failed(r.reason)
                is FetchResult.Ok -> r.value.filter { !it.draft }
                    .mapNotNull { rel -> SemVer.parse(rel.tagName)?.let { rel to it } }
                    .maxByOrNull { it.second }
                    ?: return UpdateCheckResult.UpToDate
            }
            UpdateChannel.Stable -> when (val r = stableCandidate()) {
                is FetchResult.Err -> return UpdateCheckResult.Failed(r.reason)
                is FetchResult.Ok -> r.value ?: return UpdateCheckResult.UpToDate
            }
            UpdateChannel.Main -> {
                val stable = when (val r = stableCandidate()) {
                    is FetchResult.Err -> return UpdateCheckResult.Failed(r.reason)
                    is FetchResult.Ok -> r.value
                }
                val main = when (val r = client.mainBuild()) {
                    is FetchResult.Ok -> rollingVersion(r.value)?.let { r.value to it }
                    is FetchResult.Err ->
                        if (r.reason == UpdateFailure.Server(404)) null else return UpdateCheckResult.Failed(r.reason)
                }
                listOfNotNull(stable, main).maxByOrNull { it.second } ?: return UpdateCheckResult.UpToDate
            }
        }
        val (release, remote) = candidate
        if (!isNewer(remote, local, channel)) return UpdateCheckResult.UpToDate
        val apkName = apkAssetName(remote)
        val apk = release.assets.firstOrNull { it.name == apkName }
        val sha = release.assets.firstOrNull { it.name == "$apkName.sha256" }
        if (apk == null || sha == null) return UpdateCheckResult.Failed(UpdateFailure.NoAsset)
        return UpdateCheckResult.Available(release, remote, apk, sha, release.body.orEmpty())
    }

    /**
     * Standard SemVer comparison, plus a one-way migration from legacy `<X.Y.Z>-nightly.<ts>` installs to
     * `<X.Y.Z>-main.<ts>` on [UpdateChannel.Main] (since `"main" < "nightly"` lexicographically in SemVer).
     */
    private fun isNewer(remote: SemVer, local: SemVer, channel: UpdateChannel): Boolean {
        if (remote > local) return true
        if (channel == UpdateChannel.Main &&
            remote.major == local.major && remote.minor == local.minor && remote.patch == local.patch &&
            local.preRelease.firstOrNull() == "nightly" && remote.preRelease.firstOrNull() == "main"
        ) {
            val localTs = local.preRelease.getOrNull(1)?.toLongOrNull() ?: return false
            val remoteTs = remote.preRelease.getOrNull(1)?.toLongOrNull() ?: return false
            return remoteTs > localTs
        }
        return false
    }

    /** `/releases/latest`: Ok(null) when it is not a stable release. */
    private suspend fun stableCandidate(): FetchResult<Pair<Release, SemVer>?> = when (val r = client.latest()) {
        // 404: the repository has no stable release yet.
        is FetchResult.Err -> if (r.reason == UpdateFailure.Server(404)) FetchResult.Ok(null) else r
        is FetchResult.Ok -> {
            val v = SemVer.parse(r.value.tagName)
            when {
                v == null -> FetchResult.Err(UpdateFailure.Malformed)
                v.isPreRelease || r.value.prerelease -> FetchResult.Ok(null)
                else -> FetchResult.Ok(r.value to v)
            }
        }
    }

    /** Version of the rolling main build from its `sonora-<version>.apk` asset (needs the `.sha256` too). */
    private fun rollingVersion(release: Release): SemVer? {
        val names = release.assets.map { it.name }.toSet()
        return names.asSequence()
            .filter { it.startsWith("sonora-") && it.endsWith(".apk") && "$it.sha256" in names }
            .mapNotNull { SemVer.parse(it.removePrefix("sonora-").removeSuffix(".apk")) }
            .maxOrNull()
    }

    companion object {
        fun apkAssetName(version: SemVer): String = "sonora-$version.apk"

        /** Whether an automatic check may run now (respects rate-limit reset; no time throttle). */
        fun shouldAutoCheck(nowMs: Long, rateLimitResetMs: Long): Boolean =
            nowMs >= rateLimitResetMs
    }
}
