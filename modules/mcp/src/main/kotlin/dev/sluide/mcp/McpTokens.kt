package dev.sluide.mcp

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat

/**
 * The bearer tokens of the sessions that may call the server, in memory only, one per session (ADR 0220).
 * Thread-safe.
 *
 * Tokens are kept as their SHA-256 only, and a lookup finds a token by its hash: the time a lookup takes depends on
 * the hash of what was sent, which tells nothing about a valid token, so the comparison is constant-time where it
 * matters.
 */
class McpTokens {
    private val random = SecureRandom()

    /** The session ([McpSessionId.value]) of each token's hash; a session has at most one entry. Guarded by `this`. */
    private val sessionsByHash = HashMap<String, String>()

    /** A new random token (256 bits, URL-safe Base64) for [session]; it replaces the session's previous token. */
    fun mint(session: McpSessionId): String {
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
        val hash = hash(token)
        synchronized(this) {
            sessionsByHash.values.remove(session.value)
            sessionsByHash[hash] = session.value
        }
        return token
    }

    /** Ends [session]'s token; its requests get 401 from now on. */
    fun revoke(session: McpSessionId) {
        synchronized(this) { sessionsByHash.values.remove(session.value) }
    }

    /** Ends every token. */
    fun revokeAll() {
        synchronized(this) { sessionsByHash.clear() }
    }

    /** The session [token] belongs to, or `null` for a token that is unknown or revoked. */
    fun sessionOf(token: String): McpSessionId? {
        val hash = hash(token)
        return synchronized(this) { sessionsByHash[hash] }?.let(::McpSessionId)
    }

    private fun hash(token: String): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)))
}
