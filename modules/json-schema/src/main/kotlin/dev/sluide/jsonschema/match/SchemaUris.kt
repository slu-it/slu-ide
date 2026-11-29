package dev.sluide.jsonschema.match

import java.net.URI
import java.net.URISyntaxException

/** What a `$schema` value or YAML modeline value names (ADR 0200). */
internal sealed interface SchemaValue {
    /** A plain `https://` URL ([url] normalized, no fragment) or, with [plainHttp], an `http://` one (bundled aliases only). */
    data class Remote(
        val url: String,
        val plainHttp: Boolean,
    ) : SchemaValue

    /** A path with no scheme, to resolve against the file's folder. */
    data class Relative(
        val path: String,
    ) : SchemaValue

    /** Anything else: unusable, never fetched and never read. */
    data object Ignored : SchemaValue
}

/** The URI rules of the schema lookups. */
internal object SchemaUris {
    private const val MAX_LENGTH = 2048
    private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.\\-]*:")
    private val HOST = Regex("^[A-Za-z0-9]([A-Za-z0-9.\\-]*[A-Za-z0-9])?$")

    /**
     * The spelling every lookup uses: no fragment, `http` read as `https`, host in lower case,
     * `json.schemastore.org` read as `www.schemastore.org`. Null for anything that
     * is not an http(s) URL with a host and without credentials.
     */
    fun normalize(uri: String): String? {
        val parsed = parse(uri.substringBefore('#').trim()) ?: return null
        val scheme = parsed.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = parsed.host ?: return null
        if (parsed.rawUserInfo != null) return null
        val port = if (parsed.port >= 0) ":${parsed.port}" else ""
        val query = parsed.rawQuery?.let { "?$it" }.orEmpty()
        val lower = host.lowercase()
        // schemastore.org answers on two hosts with the same files: one address for lookups and for the cache.
        val canonical = if (lower == "json.schemastore.org") "www.schemastore.org" else lower
        return "https://$canonical$port${parsed.rawPath}$query"
    }

    /** Sorts a value: only a lower-case `https://` URL with a plain ASCII host can ever be fetched. */
    fun classify(value: String): SchemaValue {
        val text = value.trim()
        if (text.isEmpty() || text.length > MAX_LENGTH) return SchemaValue.Ignored
        if (text.any { it.code <= 0x1f || it.code == 0x7f || it == '\\' }) return SchemaValue.Ignored
        if (text.startsWith("/")) return SchemaValue.Ignored
        if (SCHEME.containsMatchIn(text)) {
            // A pointer into the file would need the schema cut out of it: not supported, so not one.
            return if (text.substringAfter('#', "").isEmpty()) remote(text) else SchemaValue.Ignored
        }
        return SchemaValue.Relative(text)
    }

    private fun remote(text: String): SchemaValue {
        val plainHttp = text.startsWith("http://")
        if (!plainHttp && !text.startsWith("https://")) return SchemaValue.Ignored
        if (text.any { it.code > 0x7e }) return SchemaValue.Ignored
        // A parseable address with a host and without credentials; the host is plain ASCII, the port is not 0.
        val url = normalize(text) ?: return SchemaValue.Ignored
        val uri = URI(url)
        if (!HOST.matches(uri.host) || uri.port == 0) return SchemaValue.Ignored
        return SchemaValue.Remote(url, plainHttp)
    }

    private fun parse(text: String): URI? =
        try {
            URI(text)
        } catch (_: URISyntaxException) {
            null
        }
}
