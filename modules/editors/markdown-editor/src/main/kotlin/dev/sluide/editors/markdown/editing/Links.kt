package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.TextChange
import javafx.scene.control.IndexRange
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.nio.file.Path

/** A URI scheme at the start of a destination (`http:`, `mailto:`, `file:`). */
internal val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

private val URL_PREFIXES = listOf("http://", "https://", "mailto:")

/**
 * Whether [text] is one URL, for pasting over a selection: a single token (surrounding whitespace ignored) that starts
 * with `http://`, `https://` or `mailto:` (any case) and has something behind that. `www.x` is no URL: as a link
 * destination it would be a relative path.
 */
internal fun isUrl(text: String): Boolean {
    val token = text.trim()
    if (token.any { it.isWhitespace() }) return false
    return URL_PREFIXES.any { token.length > it.length && token.startsWith(it, ignoreCase = true) }
}

/**
 * The Markdown for a link or, with [image], an image to [target] from a document in [markdownFolder] (both absolute and
 * normalized): `[name.ext](relative/path)`, for an image `![name](relative/path)` with the name without its extension.
 * The path has `/` on every OS and `..` where it goes up; a target equal to the folder is `.`. There is no file system
 * access, so a folder is linked like a file. The text escapes `\`, `[`, `]`, `` ` ``, `*`, `_`, `~` and `<`; the
 * path is wrapped in `<...>` when it has whitespace, parentheses or angle brackets ([destination]). A name with a
 * line break becomes `%0A` in the path, which the preview does not resolve to the file.
 */
internal fun linkText(
    target: Path,
    markdownFolder: Path,
    image: Boolean,
): String {
    val name = target.fileName?.toString().orEmpty()
    val dot = name.lastIndexOf('.')
    val label = if (image && dot > 0) name.substring(0, dot) else name
    return (if (image) "!" else "") + "[" + escapeLabel(label) + "](" +
        pathDestination(relativePath(target, markdownFolder)) +
        ")"
}

/**
 * The path from [folder] to [target] with `/` on every OS, `..` where it goes up, `.` for the folder itself; for
 * another Windows drive the absolute path. Both absolute and normalized; no file system access.
 */
internal fun relativePath(
    target: Path,
    folder: Path,
): String {
    val relative =
        try {
            folder.relativize(target)
        } catch (_: IllegalArgumentException) {
            // No relative path between different roots (Windows drives): the absolute path.
            val root = target.root
            return (if (root == null) "" else root.toString().replace('\\', '/')) + names(target)
        }
    return if (relative.toString().isEmpty()) "." else names(relative)
}

private fun names(path: Path): String = (0 until path.nameCount).joinToString("/") { path.getName(it).toString() }

internal fun escapeLabel(label: String): String =
    buildString {
        for (c in label) {
            if (c in "\\[]`*_~<") append('\\')
            append(c)
        }
    }

/**
 * The file path a link destination [raw] (without query and fragment) leads to, decoded exactly as the preview
 * resolves it (`URI(...).path`, spaces taken as `%20`): `%20`, `%23`, `%3F`, `%25` and every other escape undone.
 * Null when it is no URI (a lone `%`): the preview cannot open it either.
 */
internal fun decodedLinkPath(raw: String): String? =
    try {
        URI(raw.replace(" ", "%20")).path
    } catch (_: URISyntaxException) {
        null
    }

/**
 * The fragment [raw] of a link as the preview looks it up (`decodeURIComponent`): its escapes undone as UTF-8; as
 * written when they are no valid escapes (the preview finds no such place either).
 */
internal fun decodedFragment(raw: String): String =
    try {
        URLDecoder.decode(raw.replace("+", "%2B"), Charsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        raw
    }

/**
 * A link destination for the file path [path]: the characters that a URI refuses or cuts at become escapes (the
 * preview resolves a link or image through a URI, whose fragment and query it drops and whose escapes it decodes; a
 * lone `%` or a `[` does not resolve at all), then as [destination].
 */
internal fun pathDestination(path: String): String = destination(escapedPath(path))

/**
 * The file path [raw] as a destination without the `<...>` wrapping: [uriEscaped], which leaves no backslash, angle
 * bracket or line break, and `./` in front of a relative path whose first segment has a `:`, which a URI would take
 * for a scheme (the preview and the check would not open the file). For completion too, which offers names where a
 * destination is already open. A Windows path with another drive (`C:/x`) is left as it is.
 */
internal fun escapedPath(raw: String): String {
    val escaped = uriEscaped(raw)
    val schemeLike = ':' in escaped.substringBefore('/') && !DRIVE.containsMatchIn(escaped)
    return if (schemeLike) "./$escaped" else escaped
}

private val DRIVE = Regex("^[A-Za-z]:/")

/** The ASCII characters that `java.net.URI` refuses in a path, besides space and the controls, or that end it. */
private const val URI_REFUSED = "%#?\"<>[\\]^`{|}"

/**
 * [path] with every character that the preview's `URI` would refuse or cut at percent-encoded (as UTF-8): `%`, `#`,
 * `?`, `"`, `<`, `>`, `[`, `\`, `]`, `^`, `` ` ``, `{`, `|`, `}`, controls and spaces other than the plain one. A plain
 * space stays: the preview takes it as `%20`.
 */
private fun uriEscaped(path: String): String =
    buildString {
        for (c in path) {
            val refused = c in URI_REFUSED || Character.isISOControl(c) || (c != ' ' && Character.isSpaceChar(c))
            if (refused) {
                c.toString().toByteArray(Charsets.UTF_8).forEach { append('%').append("%02X".format(it)) }
            } else {
                append(c)
            }
        }
    }

private fun bodyEscaped(raw: String): String = raw.replace("\n", "%0A").replace("\r", "%0D").replace("\\", "\\\\")

private fun angleEscaped(text: String): String = text.replace("<", "\\<").replace(">", "\\>")

/**
 * A link destination for [raw]: backslashes doubled, line breaks as `%0A` / `%0D`, and when it has whitespace,
 * parentheses or angle brackets wrapped in `<...>` with `<` and `>` escaped, as CommonMark has it.
 */
internal fun destination(raw: String): String {
    val escaped = bodyEscaped(raw)
    if (escaped.none { it.isWhitespace() || it in "()<>" }) return escaped
    return "<" + angleEscaped(escaped) + ">"
}

/**
 * Makes the selection a link: `[selection](url)`. With [url] the caret ends behind the `)`; without (null) between
 * `(` and `)`. An empty selection gives `[]()` or `[](url)` with the caret between the brackets. The [url] goes
 * through [destination].
 */
internal fun insertLink(
    text: String,
    selection: IndexRange,
    url: String?,
): TextChange {
    val start = selection.start
    val end = selection.end
    val tail = "](" + destination(url.orEmpty()) + ")"
    val edits =
        if (start == end) {
            listOf(OffsetEdit(start, start, "[$tail"))
        } else {
            listOf(OffsetEdit(start, start, "["), OffsetEdit(end, end, tail))
        }
    val caret =
        when {
            start == end -> start + 1
            url == null -> end + 3
            else -> end + 1 + tail.length
        }
    return TextChange(edits, IndexRange(caret, caret))
}
