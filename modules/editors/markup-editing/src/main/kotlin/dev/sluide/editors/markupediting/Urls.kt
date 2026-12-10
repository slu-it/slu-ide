package dev.sluide.editors.markupediting

private val URL_PREFIXES = listOf("http://", "https://", "mailto:")

/**
 * Whether [text] is one URL, for pasting over a selection: a single token (surrounding whitespace ignored) that starts
 * with `http://`, `https://` or `mailto:` (any case) and has something behind that. `www.x` is no URL: as a link
 * destination it would be a relative path.
 */
fun isUrl(text: String): Boolean {
    val token = text.trim()
    if (token.any { it.isWhitespace() }) return false
    return URL_PREFIXES.any { token.length > it.length && token.startsWith(it, ignoreCase = true) }
}
