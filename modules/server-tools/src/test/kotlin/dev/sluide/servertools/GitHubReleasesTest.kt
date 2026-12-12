package dev.sluide.servertools

import com.sun.net.httpserver.HttpServer
import dev.sluide.localmodels.Checksum
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * The shared GitHub update source against the answers recorded on 2026-11-07 (trimmed to the fields read and three
 * assets of astral-sh/ty's release 0.0.99, in the test fixtures): what it reads for the repository it is given.
 */
class GitHubReleasesTest {
    private val digest = "1aeb90425e934914f437f30ec7de6f5a55352aa858628903adb08a24a852191e"
    private val assetName = "ty-aarch64-unknown-linux-musl.tar.gz"
    private val downloads = "https://github.com/astral-sh/ty/releases/download/0.0.99"
    private val latest = resource("releases-latest.json")
    private val ok = HttpAnswer(200, emptyMap(), latest)
    private val pin =
        ToolPin(
            "1.0.0",
            mapOf("linux-aarch64" to ToolAsset(assetName, URI("https://example.com/x"), 5, Checksum.Sha256(digest))),
        )

    private fun resource(name: String) = checkNotNull(ServerToolFakes::class.java.getResource(name)) { name }.readText()

    private fun source(
        answer: HttpAnswer,
        repository: String = "astral-sh/ty",
    ) = GitHubReleases(pin, { answer }, repository, "acme-ls")

    private fun release(
        answer: HttpAnswer = ok,
        repository: String = "astral-sh/ty",
    ) = assertIs<LatestRelease.Release>(source(answer, repository).latest())

    private fun asset(
        answer: HttpAnswer = ok,
        repository: String = "astral-sh/ty",
    ) = release(answer, repository).asset("linux-aarch64")

    private fun HttpAnswer.replaced(
        original: String,
        replacement: String,
    ) = copy(body = body.replace(original, replacement))

    @Test
    fun `the latest release is its tag, its notes page and its prerelease flag`() {
        val plain = release()
        val pre = release(ok.replaced("\"prerelease\": false", "\"prerelease\": true"))

        assertEquals("0.0.99", plain.version)
        assertEquals(URI("https://github.com/astral-sh/ty/releases/tag/0.0.99"), plain.releaseNotes)
        assertFalse(plain.prerelease)
        assertEquals(true, pre.prerelease)
    }

    @Test
    fun `a tag with a v is the version without it`() {
        assertEquals("0.1.0", release(ok.replaced("\"tag_name\": \"0.0.99\"", "\"tag_name\": \"v0.1.0\"")).version)
    }

    @Test
    fun `the asset is the one with the pinned name, with its size and the digest`() {
        val found = assertIs<PlatformAsset.Found>(asset())

        assertEquals(
            ToolAsset(assetName, URI("$downloads/$assetName"), 13_659_057, Checksum.Sha256(digest)),
            found.asset,
        )
    }

    @Test
    fun `an upper-case digest is lower-cased`() {
        val found = assertIs<PlatformAsset.Found>(asset(ok.replaced(digest, digest.uppercase())))

        assertEquals(Checksum.Sha256(digest), found.asset.checksum)
    }

    @Test
    fun `a platform without a pinned asset or a release without it has no build`() {
        assertEquals(PlatformAsset.Missing, release().asset("mac-aarch64"))
        assertEquals(PlatformAsset.Missing, asset(ok.replaced(assetName, "ty-other.tar.gz")))
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "sha256:1aeb90425e934914f437f30ec7de6f5a55352aa858628903adb08a24a852191e|sha1:abc",
            "\"size\": 13659057|\"size\": 0",
            "https://github.com/astral-sh/ty/releases/download/0.0.99/ty-aarch64|https://example.com/ty-aarch64",
            "https://github.com/astral-sh/ty/releases/download/0.0.99/ty-aarch64|https://example.com/astral-sh/ty/releases/download/0.0.99/ty-aarch64",
            "https://github.com/astral-sh/ty/releases/download/0.0.99/ty-aarch64|http://github.com/astral-sh/ty/releases/download/0.0.99/ty-aarch64",
            "https://github.com/astral-sh/ty/releases/download/0.0.99/ty-aarch64|https://github.com/astral-sh/ty/archive/0.0.99/ty-aarch64",
            "https://github.com/astral-sh/ty/releases/download/0.0.99/ty-aarch64|https://github.com/other/ty/releases/download/0.0.99/ty-aarch64",
        ],
    )
    fun `an asset without a usable checksum, size or a download URL of the repository is refused`(
        original: String,
        replacement: String,
    ) {
        assertEquals(
            PlatformAsset.Failed("GitHub lists $assetName of acme-ls 0.0.99 without its size or checksum"),
            asset(ok.replaced(original, replacement)),
        )
    }

    @Test
    fun `the download URL must be below the repository the source was made for`() {
        assertIs<PlatformAsset.Found>(asset(repository = "astral-sh/ty"))
        assertIs<PlatformAsset.Failed>(asset(repository = "rust-lang/rust-analyzer"))
    }

    @Test
    fun `GitHub's rate limit is named, other failures give the status and a missing release the tool`() {
        val recorded = resource("releases-rate-limited.json")
        val limited = HttpAnswer(403, mapOf("x-ratelimit-remaining" to "0"), recorded)
        val tooMany = HttpAnswer(429, emptyMap(), recorded)
        val limitText = "GitHub's limit of requests without sign-in is used up for now; try again in an hour"

        assertEquals(LatestRelease.Failed(limitText), source(limited).latest())
        assertEquals(LatestRelease.Failed(limitText), source(tooMany).latest())
        assertEquals(
            LatestRelease.Failed("GitHub answered with HTTP status 403"),
            source(HttpAnswer(403, emptyMap(), "Forbidden")).latest(),
        )
        assertEquals(
            LatestRelease.Failed("GitHub answered with HTTP status 502"),
            source(HttpAnswer(502, emptyMap(), "")).latest(),
        )
        assertEquals(
            LatestRelease.Failed("GitHub has no acme-ls release"),
            source(HttpAnswer(404, emptyMap(), "")).latest(),
        )
        assertEquals(
            "GitHub has no rust-analyzer release",
            gitHubStatusMessage(HttpAnswer(404, emptyMap(), ""), "rust-analyzer"),
        )
    }

    @Test
    fun `a rate limit text on another status is not the rate limit`() {
        val limited = HttpAnswer(502, mapOf("x-ratelimit-remaining" to "0"), resource("releases-rate-limited.json"))

        assertEquals("GitHub answered with HTTP status 502", gitHubStatusMessage(limited, "x"))
        assertEquals("GitHub has no x release", gitHubStatusMessage(limited.copy(status = 404), "x"))
    }

    @Test
    fun `the rate limit header alone, without the text, names the limit on 403 and 429`() {
        val limitText = "GitHub's limit of requests without sign-in is used up for now; try again in an hour"
        val header = mapOf("x-ratelimit-remaining" to "0")

        assertEquals(limitText, gitHubStatusMessage(HttpAnswer(403, header, "{}"), "x"))
        assertEquals(limitText, gitHubStatusMessage(HttpAnswer(429, header, "{}"), "x"))
        assertEquals(
            "GitHub answered with HTTP status 403",
            gitHubStatusMessage(
                HttpAnswer(
                    403,
                    mapOf("x-ratelimit-remaining" to "5"),
                    "{}",
                ),
                "x",
            ),
        )
        assertEquals("GitHub answered with HTTP status 502", gitHubStatusMessage(HttpAnswer(502, header, "{}"), "x"))
    }

    @Test
    fun `an answer that is not JSON is refused and one without a release has no notes`() {
        assertEquals(LatestRelease.Failed("GitHub's answer is not readable"), source(ok.copy(body = "<html>")).latest())

        val empty = release(ok.copy(body = "{}"))
        assertEquals("", empty.version)
        assertNull(empty.releaseNotes)
    }

    @Test
    fun `the request asks for GitHub's JSON`() {
        val requests = mutableListOf<Pair<String?, String?>>()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/repos/acme/acme-ls/releases/latest") { exchange ->
            requests += exchange.requestHeaders.getFirst("Accept") to exchange.requestHeaders.getFirst("User-Agent")
            val body = "{}".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val answer = gitHubLatestRelease("acme/acme-ls", URI("http://127.0.0.1:${server.address.port}"))

            assertEquals(HttpAnswer(200, answer.headers, "{}"), answer)
            assertEquals(listOf<Pair<String?, String?>>("application/vnd.github+json" to "Thoreau"), requests)
        } finally {
            server.stop(0)
        }
    }
}
