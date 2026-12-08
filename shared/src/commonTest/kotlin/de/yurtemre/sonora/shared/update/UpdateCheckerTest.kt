package de.yurtemre.sonora.shared.update

import de.yurtemre.sonora.shared.model.UpdateChannel
import de.yurtemre.sonora.shared.repo.api.Clock
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UpdateCheckerTest {
    private val now = 1_000_000_000L
    private val clock = Clock { now }
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private var lastPath = ""

    private fun rel(v: String, pre: Boolean = v.contains('-'), draft: Boolean = false, assets: Boolean = true) = """
        {"tag_name":"v$v","prerelease":$pre,"draft":$draft,"body":"## $v notes","html_url":"https://x",
         "assets":${if (assets) """[{"name":"sonora-$v.apk","browser_download_url":"https://d/$v.apk","size":10},
           {"name":"sonora-$v.apk.sha256","browser_download_url":"https://d/$v.sha","size":1}]""" else "[]"}}
    """.trimIndent()

    private fun checker(local: String, online: Boolean = true, handler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(io.ktor.client.request.HttpRequestData) -> io.ktor.client.request.HttpResponseData): UpdateChecker {
        val engine = MockEngine { req -> lastPath = req.url.encodedPath + "?" + req.url.encodedQuery; assertEquals("SonoraKMP/dev ( https://github.com/yurtemre7/SonoraKMP )", req.headers[HttpHeaders.UserAgent]); handler(req) }
        return UpdateChecker(GitHubReleasesClient(HttpClient(engine), clock), clock, local) { online }
    }

    @Test fun offersOnlyNewerVersionPerChannel() = runTest {
        newerAvailable()
        olderOrEqualUpToDate()
        prereleaseListMode()
        mainNewerThanInstalledReleaseOffered()
        newerMainOfferedOverOlderInstalledMain()
        newerMainOfferedOverLegacyInstalledNightly()
        stableNewerThanInstalledMainWins()
        preReleaseUserToggleOffGetsNextStable()
    }

    private suspend fun newerAvailable() {
        val r = checker("1.28.1-dev") { respond(rel("1.29.0"), HttpStatusCode.OK, json) }.check(UpdateChannel.Stable)
        assertIs<UpdateCheckResult.Available>(r)
        assertEquals("sonora-1.29.0.apk", r.apkAsset.name)
        assertEquals("sonora-1.29.0.apk.sha256", r.checksumAsset.name)
        assertEquals("## 1.29.0 notes", r.notesMarkdown)
        assertTrue(lastPath.startsWith("/repos/yurtemre7/SonoraKMP/releases/latest"))
    }

    private suspend fun olderOrEqualUpToDate() {
        assertEquals(UpdateCheckResult.UpToDate, checker("1.29.0") { respond(rel("1.28.0"), HttpStatusCode.OK, json) }.check(UpdateChannel.Stable))
        assertEquals(UpdateCheckResult.UpToDate, checker("1.29.0") { respond(rel("1.29.0"), HttpStatusCode.OK, json) }.check(UpdateChannel.Stable))
    }

    private suspend fun prereleaseListMode() {
        // The rolling "main-build" pre-release (tag is not a version) must never be offered on PreRelease.
        val mainBuild = """{"tag_name":"main-build","prerelease":true,"draft":false,"body":"","html_url":"https://x",
            "assets":[{"name":"sonora-9.9.9-main.20991231.apk","browser_download_url":"https://d/n.apk","size":10}]}"""
        val body = "[$mainBuild,${rel("1.30.0-beta.2", draft = true)},${rel("1.30.0-beta.1")},${rel("1.29.0")}]"
        val r = checker("1.29.0") { respond(body, HttpStatusCode.OK, json) }.check(UpdateChannel.PreRelease)
        assertIs<UpdateCheckResult.Available>(r)
        assertEquals("1.30.0-beta.1", r.version.toString())
        assertTrue(lastPath.contains("/releases?") && lastPath.contains("per_page=20"))
    }

    private fun mainBuildRel(v: String) = """{"tag_name":"main-build","prerelease":true,"draft":false,"body":"m","html_url":"https://x",
        "assets":[{"name":"sonora-$v.apk","browser_download_url":"https://d/m.apk","size":10},
        {"name":"sonora-$v.apk.sha256","browser_download_url":"https://d/m.sha","size":1}]}"""

    private fun mainChecker(local: String, stable: String, mainBuild: String?) = checker(local) { req ->
        if (req.url.encodedPath.endsWith("/releases/tags/main-build")) {
            if (mainBuild == null) respond("{}", HttpStatusCode.NotFound, json) else respond(mainBuildRel(mainBuild), HttpStatusCode.OK, json)
        } else respond(rel(stable), HttpStatusCode.OK, json)
    }

    private suspend fun mainNewerThanInstalledReleaseOffered() {
        val r = mainChecker("1.28.1", "1.28.1", "1.28.2-main.202611110317").check(UpdateChannel.Main)
        assertIs<UpdateCheckResult.Available>(r)
        assertEquals("sonora-1.28.2-main.202611110317.apk", r.apkAsset.name)
        // No main build published (404) is not an error.
        assertEquals(UpdateCheckResult.UpToDate, mainChecker("1.28.1", "1.28.1", null).check(UpdateChannel.Main))
    }

    private suspend fun newerMainOfferedOverOlderInstalledMain() {
        val r = mainChecker("1.28.2-main.202611100317", "1.28.1", "1.28.2-main.202611110317").check(UpdateChannel.Main)
        assertIs<UpdateCheckResult.Available>(r)
        assertEquals("1.28.2-main.202611110317", r.version.toString())
    }

    private suspend fun newerMainOfferedOverLegacyInstalledNightly() {
        val r = mainChecker("1.28.2-nightly.202611100317", "1.28.1", "1.28.2-main.202611110317").check(UpdateChannel.Main)
        assertIs<UpdateCheckResult.Available>(r)
        assertEquals("1.28.2-main.202611110317", r.version.toString())
        // Older or equal main timestamp does not downgrade a newer legacy nightly.
        assertEquals(
            UpdateCheckResult.UpToDate,
            mainChecker("1.28.2-nightly.202611110317", "1.28.1", "1.28.2-main.202611100317").check(UpdateChannel.Main),
        )
    }

    private suspend fun stableNewerThanInstalledMainWins() {
        val r = mainChecker("1.28.2-main.202611110317", "1.28.2", "1.28.2-main.202611110317").check(UpdateChannel.Main)
        assertIs<UpdateCheckResult.Available>(r)
        assertEquals("1.28.2", r.version.toString())
    }

    private suspend fun preReleaseUserToggleOffGetsNextStable() {
        val r = checker("1.30.0-beta.1") { respond(rel("1.30.0"), HttpStatusCode.OK, json) }.check(UpdateChannel.Stable)
        assertIs<UpdateCheckResult.Available>(r)
    }

    @Test fun failuresAreReported() = runTest { rateLimited403(); rateLimited429RetryAfter(); serverError(); offline(); missingAsset(); malformedTag() }

    private suspend fun rateLimited403() {
        val r = checker("1.0.0") {
            respond("{}", HttpStatusCode.Forbidden, headersOf("X-RateLimit-Remaining" to listOf("0"), "X-RateLimit-Reset" to listOf("2000000")))
        }.check(UpdateChannel.Stable)
        assertEquals(UpdateCheckResult.Failed(UpdateFailure.RateLimited(2_000_000_000L)), r)
    }

    private suspend fun rateLimited429RetryAfter() {
        val r = checker("1.0.0") { respond("", HttpStatusCode.TooManyRequests, headersOf("Retry-After", "30")) }.check(UpdateChannel.Stable)
        assertEquals(UpdateCheckResult.Failed(UpdateFailure.RateLimited(now + 30_000)), r)
    }

    private suspend fun serverError() {
        assertEquals(UpdateCheckResult.Failed(UpdateFailure.Server(500)),
            checker("1.0.0") { respond("", HttpStatusCode.InternalServerError) }.check(UpdateChannel.Stable))
    }

    private suspend fun offline() {
        assertEquals(UpdateCheckResult.Failed(UpdateFailure.NoNetwork), checker("1.0.0") { throw IOException("down") }.check(UpdateChannel.Stable))
        assertEquals(UpdateCheckResult.Failed(UpdateFailure.NoNetwork), checker("1.0.0", online = false) { error("no call") }.check(UpdateChannel.Stable))
    }

    private suspend fun missingAsset() {
        assertEquals(UpdateCheckResult.Failed(UpdateFailure.NoAsset),
            checker("1.0.0") { respond(rel("1.29.0", assets = false), HttpStatusCode.OK, json) }.check(UpdateChannel.Stable))
    }

    private suspend fun malformedTag() {
        assertEquals(UpdateCheckResult.Failed(UpdateFailure.Malformed),
            checker("1.0.0") { respond("""{"tag_name":"nightly"}""", HttpStatusCode.OK, json) }.check(UpdateChannel.Stable))
    }

}
