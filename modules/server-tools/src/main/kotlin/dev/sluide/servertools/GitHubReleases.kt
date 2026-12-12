package dev.sluide.servertools

import dev.sluide.localmodels.Checksum
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.util.Locale

private val DIGEST = Regex("sha256:([0-9a-fA-F]{64})")

/**
 * The latest release of [repository] (`owner/repo`) from the GitHub API: JSON, without sign-in. Prereleases and drafts
 * are never "latest".
 */
fun gitHubLatestRelease(
    repository: String,
    api: URI = URI("https://api.github.com"),
): HttpAnswer =
    fetchText(URI("$api/repos/$repository/releases/latest"), mapOf("Accept" to "application/vnd.github+json"))

/** Why a non-200 answer failed; GitHub's rate limit for requests without sign-in gets its own text. */
fun gitHubStatusMessage(
    answer: HttpAnswer,
    toolName: String,
): String {
    val limited =
        answer.headers["x-ratelimit-remaining"] == "0" ||
            answer.body.contains("rate limit", ignoreCase = true)
    return when {
        (answer.status == 403 || answer.status == 429) && limited -> {
            "GitHub's limit of requests without sign-in is used up for now; try again in an hour"
        }

        answer.status == 404 -> {
            "GitHub has no $toolName release"
        }

        else -> {
            "GitHub answered with HTTP status ${answer.status}"
        }
    }
}

/**
 * A tool's releases on GitHub: the latest release's `tag_name` (a leading `v` dropped), `prerelease` and `html_url`, and
 * the asset with the pinned asset name of a platform, with its `size`, `digest` and a download URL on github.com below
 * the releases of [repository]. [fetch] gets the latest release (see [gitHubLatestRelease]); [toolName] is the tool in
 * messages.
 */
class GitHubReleases(
    private val pin: ToolPin,
    private val fetch: () -> HttpAnswer,
    private val repository: String,
    private val toolName: String,
) : UpdateSource {
    override val name = "GitHub"

    override fun latest(): LatestRelease {
        val answer = fetch()
        if (answer.status != 200) return LatestRelease.Failed(gitHubStatusMessage(answer, toolName))
        val json =
            try {
                JsonMapper.shared().readTree(answer.body)
            } catch (_: JacksonException) {
                return LatestRelease.Failed("GitHub's answer is not readable")
            }
        val version = json.path("tag_name").asString("").removePrefix("v")
        val notes = webPage(json.path("html_url").asString(""))
        return LatestRelease.Release(version, notes, json.path("prerelease").asBoolean(false)) { platform ->
            asset(json, version, platform)
        }
    }

    private fun asset(
        json: JsonNode,
        version: String,
        platform: String,
    ): PlatformAsset {
        val assetName = pin.asset(platform)?.name ?: return PlatformAsset.Missing
        val asset =
            json.path("assets").firstOrNull { it.path("name").asString("") == assetName }
                ?: return PlatformAsset.Missing
        val bytes = asset.path("size").asLong(0)
        val sha256 = DIGEST.matchEntire(asset.path("digest").asString(""))?.groupValues?.get(1)
        val url =
            webPage(asset.path("browser_download_url").asString(""))?.takeIf {
                it.host == "github.com" && it.path.startsWith("/$repository/releases/download/")
            }
        if (sha256 == null || bytes <= 0 || url == null) {
            return PlatformAsset.Failed("GitHub lists $assetName of $toolName $version without its size or checksum")
        }
        return PlatformAsset.Found(ToolAsset(assetName, url, bytes, Checksum.Sha256(sha256.lowercase(Locale.ROOT))))
    }
}
