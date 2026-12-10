package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.markupediting.LinkSyntax
import dev.sluide.editors.markupediting.relativePath
import java.nio.file.Path

/**
 * The AsciiDoc of the links the image features write (ADR 0212, 0211): `image::path[name]` for an image on a line of
 * its own, `image:path[name]` inside text, `xref:path[name]` for an AsciiDoc file, `link:path[name]` for any other file
 * and `link:path/[name]` for a folder. The path is the relative one ([relativePath]), percent-encoded by [encoded]:
 * a macro target goes through Asciidoctor's quotes, replacements and attribute substitutions, which only letters,
 * digits, `/`, a `.` before a letter or digit and a `-` or `_` between two of them survive (measured with the
 * engine). A label of letters, digits, spaces and a `.`, `-` or `_` between two letters or digits is written as it is;
 * any other is written between `++` (passthrough) when it holds no `+` (and, for an inline image, no `"`); otherwise
 * a link's label escapes `]` as `\]` and is quoted when it holds `=`, and an image's alt text writes `]` as `&#93;`,
 * `"` as `&quot;` and is quoted when it holds `,` or `=` ([linkText], [imageAlt]); the image block takes the second
 * form always, its attribute list ignores passthroughs.
 */
internal object AsciidocLinkSyntax : LinkSyntax {
    override fun image(
        name: String,
        file: Path,
        fromFolder: Path,
        block: Boolean,
    ): String =
        (if (block) "image::" else "image:") + encoded(relativePath(file, fromFolder)) +
            "[" + imageAlt(name, block) + "]"

    override fun fileLink(
        name: String,
        file: Path,
        fromFolder: Path,
    ): String {
        val isDocument =
            file.fileName
                .toString()
                .lowercase()
                .let { it.endsWith(".adoc") || it.endsWith(".asciidoc") }
        return (if (isDocument) "xref:" else "link:") + macro(relativePath(file, fromFolder), name)
    }

    override fun folderLink(
        name: String,
        folder: Path,
        fromFolder: Path,
    ): String = "link:" + macro(relativePath(folder, fromFolder) + "/", name)

    private fun macro(
        path: String,
        name: String,
    ): String = encoded(path) + "[" + linkText(name) + "]"

    private fun linkText(name: String): String {
        if (plain(name)) return name
        if ('+' !in name) return "++$name++"
        val text = name.replace("]", "\\]")
        return if ('=' in name) "\"" + text.replace("\"", "\\\"") + "\"" else text
    }

    private fun imageAlt(
        name: String,
        block: Boolean,
    ): String {
        if (plain(name)) return name
        if (!block && '+' !in name && '"' !in name) return "++$name++"
        val text = name.replace("]", "&#93;").replace("\"", "&quot;")
        return if (',' in name || '=' in name) "\"" + text + "\"" else text
    }

    /** Whether a label needs no quoting: letters, digits, spaces and a `.`, `-` or `_` between two letters or digits. */
    private fun plain(name: String): Boolean {
        var i = 0
        while (i < name.length) {
            val point = name.codePointAt(i)
            val next = i + Character.charCount(point)
            val ok = Character.isLetterOrDigit(point) || point == ' '.code || (point in DOTS && between(name, i, next))
            if (!ok) return false
            i = next
        }
        return true
    }

    /**
     * [path] percent-encoded as UTF-8 except letters and digits, `/`, a `.` followed by a letter or digit (Asciidoctor
     * only replaces `...`), a `-` or `_` between two letters or digits and the `.` and `..` segments; a result that
     * starts with `%` gets `./` before it (an xref target must start with a word character, `#`, `/`, `.`, `:` or
     * `{`).
     */
    internal fun encoded(path: String): String {
        val result =
            path.split('/').joinToString("/") { segment ->
                if (segment == "." || segment == "..") segment else encodedSegment(segment)
            }
        return if (result.startsWith("%")) "./$result" else result
    }

    private fun encodedSegment(segment: String): String =
        buildString {
            var i = 0
            while (i < segment.length) {
                val point = segment.codePointAt(i)
                val next = i + Character.charCount(point)
                if (Character.isLetterOrDigit(point) || joiner(segment, i, point, next)) {
                    appendCodePoint(point)
                } else {
                    String(Character.toChars(point)).toByteArray().forEach { append("%%%02X".format(it)) }
                }
                i = next
            }
        }

    private val DOTS = setOf('.'.code, '-'.code, '_'.code)

    /** Whether the code point at [i] of a target stays: a `.` before a letter or digit, a `-` or `_` between two. */
    private fun joiner(
        segment: String,
        i: Int,
        point: Int,
        next: Int,
    ): Boolean =
        if (point == '.'.code) {
            next < segment.length && Character.isLetterOrDigit(segment.codePointAt(next))
        } else {
            (point == '-'.code || point == '_'.code) && between(segment, i, next)
        }

    /** Whether the code points before [i] and at [next] are both letters or digits. */
    private fun between(
        text: String,
        i: Int,
        next: Int,
    ) = i > 0 && next < text.length &&
        Character.isLetterOrDigit(text.codePointBefore(i)) &&
        Character.isLetterOrDigit(text.codePointAt(next))
}
