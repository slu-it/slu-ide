package dev.sluide.editors.jsonyaml.yaml

import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.HtmlPage
import dev.sluide.editors.preview.appendFoldState
import java.util.Locale

/**
 * Renders YAML as a formatted page for the preview (ADR 0079), laid out by [YamlLayout]: one line per entry or item,
 * every non-empty mapping and sequence a `<details>` that can be folded, with its path (`data-path`,
 * `/0/spec/containers/1`, for `collapsed` and the page's `sluide.folds.collapsed()`) and the source line it starts on
 * (`data-line`, 0-based like the other previews, for scroll sync). A page that is not complete (empty, with an error,
 * or cut off at [MAX_NODES]) also keeps the `collapsed` it was given in a hidden `#fold-state` element, so folds survive
 * an invalid save in between. Comments are dropped; anchors, aliases, tags, duplicate keys and the spelling of scalars
 * are kept. Parsing: [YamlParser].
 */
internal object YamlRenderer {
    /** The most nodes (scalars, aliases, collections) a page shows; the rest of a larger file is left out with a note. */
    const val MAX_NODES = 100_000

    /** The most characters of its tree a page holds (rows, attributes and paths); the rest is left out with a note. */
    const val MAX_PAGE_CHARS = 20_000_000

    private val stylesheet = HtmlPage.resource("/dev/sluide/editors/preview/preview.css")
    private val treeStylesheet = HtmlPage.resource("/dev/sluide/editors/preview/fold-tree.css")
    private val script = HtmlPage.resource("/dev/sluide/editors/preview/preview.js")
    private val treeScript = HtmlPage.resource("/dev/sluide/editors/preview/fold-tree.js")

    /** The formatted page of [text]; collections whose path is in [collapsed] start closed. */
    fun render(
        text: String,
        dark: Boolean,
        collapsed: Set<String> = emptySet(),
        resolved: Boolean = false,
    ): String = render(text, dark, collapsed, MAX_NODES, resolved)

    internal fun render(
        text: String,
        dark: Boolean,
        collapsed: Set<String>,
        maxNodes: Int,
        resolved: Boolean = false,
        pageLimit: Int = MAX_PAGE_CHARS,
    ): String = built(text, dark, collapsed, resolved, maxNodes, pageLimit).html

    /**
     * The page of [text] as a [BuiltPage] ([render] is its html): its frame is the same for every text but differs
     * for the [resolved] page, whose folds are kept apart, so that a page is morphed into the shown one only if that
     * is of the same kind; its problem is the parser's message, which the page shows too.
     */
    fun built(
        text: String,
        dark: Boolean,
        collapsed: Set<String> = emptySet(),
        resolved: Boolean = false,
        maxNodes: Int = MAX_NODES,
        pageLimit: Int = MAX_PAGE_CHARS,
    ): BuiltPage {
        // Editors may save a byte order mark.
        val source = text.removePrefix("\uFEFF")
        val written = if (source.isBlank()) null else YamlParser.parse(source, maxNodes, text.length - source.length)
        val parsed = if (resolved && written != null) YamlResolve.resolve(written, maxNodes) else written
        val body =
            buildString {
                val complete =
                    parsed != null && parsed.documents.isNotEmpty() && parsed.error == null && !parsed.truncated
                if (parsed == null || (parsed.documents.isEmpty() && parsed.error == null)) {
                    if (collapsed.isNotEmpty()) appendFoldState(collapsed, pageLimit)
                    append("<p class=\"fold-note\">Empty file</p>")
                } else {
                    if (parsed.error != null) {
                        append("<p class=\"fold-error\">").append(HtmlPage.escape(parsed.error)).append("</p>")
                    }
                    // No line breaks between the blocks: they would show as blank lines.
                    append("<div class=\"fold-tree\">")
                    val sink = HtmlSink(this, collapsed, pageLimit)
                    YamlLayout(sink).write(parsed.documents)
                    append("</div>")
                    // A page that is not complete or was cut lacks folds; the next render still needs the closed ones,
                    // those it lacks before those it shows (which the page itself reports).
                    if (collapsed.isNotEmpty() && (!complete || sink.cut)) {
                        appendFoldState(collapsed, pageLimit, sink.paths)
                    }
                    if (sink.cut) {
                        append(
                            "<p class=\"fold-note\">Showing the first part of the page: its size limit was reached.</p>",
                        )
                    } else if (parsed.truncated) {
                        append("<p class=\"fold-note\">Showing the first ")
                            .append("%,d".format(Locale.ROOT, maxNodes))
                            .append(" nodes.</p>")
                    }
                }
            }
        val html =
            HtmlPage.render(
                dark,
                listOf(stylesheet, treeStylesheet),
                listOf(script, treeScript),
                listOf("fold-page"),
            ) { append(body) }
        return BuiltPage(html, if (resolved) "yaml-resolved" else "yaml", body, parsed?.error)
    }

    /** Lines as `<div>`s, folds as `<details>`, open unless their path is in [collapsed]. */
    private class HtmlSink(
        private val out: StringBuilder,
        private val collapsed: Set<String>,
        private val limit: Int,
    ) : YamlSink {
        /** Per open block: a plain one, a fold (`<details>`), or one that was left out with the rest of the page. */
        private val blocks = ArrayList<Int>()

        private val start = out.length

        /** Whether the page ended at [limit] characters: no row after the last written one is in it. */
        var cut = false
            private set

        override val full get() = cut

        /** The paths of the folds written. */
        val paths = HashSet<String>()

        private var copied = false

        override fun copied(on: Boolean) {
            copied = on
        }

        override fun line(
            parts: List<YamlPart>,
            line: Int?,
            offset: Int?,
            end: String,
        ) {
            if (cut) return
            val before = out.length
            row(parts, line, offset)
            fits(before)
        }

        /** Keeps what was appended since [before] if the page still holds [limit] characters, else takes it back. */
        private fun fits(before: Int): Boolean {
            if (out.length - start <= limit) return true
            out.setLength(before)
            cut = true
            return false
        }

        private fun row(
            parts: List<YamlPart>,
            line: Int?,
            offset: Int?,
        ) {
            out.append("<div")
            if (copied) out.append(" class=\"copied\"")
            if (line != null) out.append(" data-line=\"").append(line).append('"')
            if (offset != null) out.append(" data-offset=\"").append(offset).append('"')
            out.append('>')
            // An empty div would take no height.
            if (parts.isEmpty()) out.append("<br>") else write(parts)
            out.append("</div>")
        }

        override fun open(
            parts: List<YamlPart>,
            line: Int,
            offset: Int,
            path: String?,
            size: String,
            end: String,
        ) {
            if (cut) {
                blocks += SKIPPED
                return
            }
            val before = out.length
            if (path == null) {
                row(parts, line, offset)
                out.append("<div class=\"children\">")
            } else {
                out.append("<details")
                if (copied) out.append(" class=\"copied\"")
                if (path !in collapsed) out.append(" open")
                out
                    .append(" data-path=\"")
                    .append(HtmlPage.escape(path))
                    .append("\" data-line=\"")
                    .append(line)
                    .append("\" data-offset=\"")
                    .append(offset)
                    .append("\"><summary>")
                write(parts)
                out.append("<span class=\"tail\"> … ").append(size).append("</span></summary><div class=\"children\">")
            }
            blocks +=
                if (!fits(before)) {
                    SKIPPED
                } else if (path == null) {
                    PLAIN
                } else {
                    FOLD
                }
            if (path != null && blocks.last() == FOLD) paths += path
        }

        override fun close() {
            val block = blocks.removeLast()
            if (block == SKIPPED) return
            out.append("</div>")
            if (block == FOLD) out.append("</details>")
        }

        private fun write(parts: List<YamlPart>) {
            for (part in parts) {
                val text = HtmlPage.escape(part.text)
                if (part.style == null) {
                    out.append(text)
                } else {
                    out
                        .append("<span class=\"")
                        .append(part.style)
                        .append('"')
                    if (part.offset != null) out.append(" data-offset=\"").append(part.offset).append('"')
                    out
                        .append(">")
                        .append(text)
                        .append("</span>")
                }
            }
        }

        private companion object {
            const val PLAIN = 0
            const val FOLD = 1
            const val SKIPPED = 2
        }
    }
}
