package dev.sluide.editors.asciidoc.checks

import org.jsoup.Jsoup
import java.util.TreeSet

/** A link target (`href`) or an image source (`src`) of the rendered page, on [line] of the text and the lines up to [end]. */
internal class RenderedReference(
    val value: String,
    val image: Boolean,
    val line: Int,
    val end: Int,
)

/**
 * The `a[href]` and `img[src]` of the page [body], each on the `data-line` of the block it is in (a table cell has no
 * `data-line` of its own: the nearest one above in page order) and valid up to the next block's line. What
 * Asciidoctor did not render as a link or an image (a listing, an indented literal paragraph, `+...+`, `pass:[...]`)
 * is not in it.
 */
internal fun renderedReferences(body: String): List<RenderedReference> {
    val elements = Jsoup.parseBodyFragment(body).body().allElements
    val lines = TreeSet<Int>()
    elements.mapNotNullTo(lines) { it.attr("data-line").toIntOrNull() }
    var current = 0
    val found = mutableListOf<RenderedReference>()
    for (element in elements) {
        element.attr("data-line").toIntOrNull()?.let { current = it }
        val image = element.tagName() == "img"
        val value = element.attr(if (image) "src" else "href").takeIf { element.hasAttr(if (image) "src" else "href") }
        if (value != null && (image || element.tagName() == "a")) {
            found += RenderedReference(value, image, current, lines.higher(current) ?: Int.MAX_VALUE)
        }
    }
    return found
}

/** A link macro as written on a line: its [macro] (`xref:`, `link:`, `image::`, `image:` or `<<`), [target] and the [start] offset of the target. */
internal class WrittenReference(
    val macro: String,
    val target: String,
    val start: Int,
    val line: Int,
)

// Asciidoctor reads `xlink:` as a link and `ximage:` as an image: no word boundary before a macro.
private val MACRO = Regex("""(xref:|link:|image::|image:)([^\s\[\]]+)\[|(<<)([^\s,<>\[\]]+)""")

/** The macros written in [text], line by line; which of them Asciidoctor renders is for [renderedReferences] to say. */
internal fun writtenReferences(
    text: String,
    starts: List<Int>,
): List<WrittenReference> =
    text.split('\n').flatMapIndexed { index, line ->
        // Asciidoctor drops a `//` comment line (not `///`) before it parses anything.
        if (line.startsWith("//") && line.getOrNull(2) != '/') return@flatMapIndexed emptyList()
        MACRO
            .findAll(line)
            .mapNotNull { match ->
                val target = listOfNotNull(match.groups[2], match.groups[4]).first()
                val macro = if (match.groups[2] != null) match.groupValues[1] else "<<"
                // The block macro `image::` is written at the start of its line.
                if (macro == "image::" && match.range.first != 0) return@mapNotNull null
                WrittenReference(macro, target.value, starts[index] + target.range.first, index)
            }.toList()
    }

/**
 * The `href` or `src` Asciidoctor renders for [written], null when it renders none that names a file: an xref
 * without a `#` is a file only when it has an extension (else an id), one whose path has none gets `.adoc`
 * (`xref:other#a` is `other.adoc#a`), and one that starts with `#` is an id.
 */
internal fun renderedValue(written: WrittenReference): String? {
    if (written.macro != "xref:" && written.macro != "<<") return written.target
    val target = written.target
    val hash = target.indexOf('#')
    return when {
        hash == 0 -> null
        hash < 0 -> target.takeIf { hasExtension(it) }
        hasExtension(target.substring(0, hash)) -> target
        else -> target.substring(0, hash) + ".adoc" + target.substring(hash)
    }
}

private fun hasExtension(path: String) = '.' in path.substringAfterLast('/')
