package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.OffsetEdit
import javafx.scene.control.IndexRange
import java.net.URI
import java.net.URISyntaxException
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
 * A link destination for the file path [path]: `%`, `#` and `?` become `%25`, `%23` and `%3F` (the preview resolves a
 * link or image through a URI, whose fragment and query it drops and whose escapes it decodes; a lone `%` does not
 * resolve at all), then as [destination].
 */
internal fun pathDestination(path: String): String =
    destination(path.replace("%", "%25").replace("#", "%23").replace("?", "%3F"))

/**
 * A link destination for [raw]: backslashes doubled, line breaks as `%0A` / `%0D`, and when it has whitespace,
 * parentheses or angle brackets wrapped in `<...>` with `<` and `>` escaped, as CommonMark has it.
 */
internal fun destination(raw: String): String {
    val escaped = raw.replace("\n", "%0A").replace("\r", "%0D").replace("\\", "\\\\")
    if (escaped.none { it.isWhitespace() || it in "()<>" }) return escaped
    return "<" + escaped.replace("<", "\\<").replace(">", "\\>") + ">"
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
