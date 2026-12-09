package dev.sluide.editors.notebook

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.MarkdownSession
import dev.sluide.editors.preview.PageAsset
import dev.sluide.editors.preview.PreviewHtml
import dev.sluide.editors.preview.PreviewPage
import dev.sluide.editors.preview.writeHighlighted
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URLDecoder
import java.nio.file.Path
import java.util.Base64

/**
 * Renders a Jupyter notebook (nbformat 4) as a preview page (ADR 0017):
 * - Markdown cells through the view's [MarkdownSession] (math and diagrams included), with their `attachment:`
 *   images; without one (no [dev.sluide.editors.preview.MarkdownRendering] bean) as their text;
 * - code cells highlighted in the notebook's language, with their execution count;
 * - stored outputs: PNG, JPEG and SVG images (as `<img>`), HTML (sanitised like Markdown by [PreviewHtml], e.g. pandas tables), plain
 *   text and streams, and errors with their traceback (ANSI colours removed). Outputs are shown, never run.
 *
 * A file that is no JSON, or JSON of another shape, shows "Not a valid notebook".
 */
internal object NotebookRenderer {
    private val mapper = JsonMapper.builder().build()
    private val ansiCodes = Regex("""\u001B\[[0-9;]*[A-Za-z]""")

    /**
     * The notebook's stylesheet. A page loads it after the Markdown session's assets, so its rules come after theirs, as
     * they did when all were one stylesheet.
     */
    val STYLE = PageAsset("/dev/sluide/editors/notebook/notebook.css", PageAsset.Kind.STYLE)

    /** Marker path for `attachment:` images, which the sanitiser would drop; see [markdownCell]. */
    private const val ATTACHMENT = ".sluide-attachment/"

    /**
     * The page of the notebook [text], a file in [folder]; its Markdown cells and Markdown outputs rendered by the
     * view's [markdown] session if there is one, their fences in the cell's or output's lines, their errors naming the
     * cell (or its output) and the line. The page of an invalid notebook loads none of the session's assets.
     */
    fun render(
        text: String,
        folder: Path,
        highlighters: (String) -> SyntaxHighlighter?,
        dark: Boolean,
        markdown: MarkdownSession?,
    ): String = built(text, folder, highlighters, dark, markdown).html

    /** The page [render] gives as a [BuiltPage], whose problem is what the page of an invalid notebook says. */
    fun built(
        text: String,
        folder: Path,
        highlighters: (String) -> SyntaxHighlighter?,
        dark: Boolean,
        markdown: MarkdownSession?,
    ): BuiltPage {
        val body = Element("body").addClass("notebook")
        val problem = fill(body, text, folder, highlighters, markdown)
        val assets = if (problem == null) markdown?.assets().orEmpty() else emptyList()
        return PreviewPage.built(body, dark, assets + STYLE, problem = problem)
    }

    /**
     * Fills [body] with the cells of the notebook [text]; if it is not a valid notebook, the body says so and that is
     * returned ("Not a valid notebook: …").
     */
    private fun fill(
        body: Element,
        text: String,
        folder: Path,
        highlighters: (String) -> SyntaxHighlighter?,
        markdown: MarkdownSession?,
    ): String? {
        val problem =
            try {
                val notebook = mapper.readTree(text)
                if (notebook.isObject && notebook.path("cells").isArray) {
                    try {
                        cells(body, notebook, folder, highlighters, markdown)
                    } finally {
                        // Also when a later cell fails the page: its placeholders must not stay for the next one.
                        markdown?.insert(body)
                    }
                    null
                } else {
                    "no JSON object with a list of cells"
                }
            } catch (e: JacksonException) {
                // Not JSON, or JSON of another shape (e.g. an object where text belongs).
                e.originalMessage
            }
        if (problem == null) return null
        val message = "Not a valid notebook: $problem"
        body.empty()
        body.appendElement("p").addClass("notebook-error").text(message)
        return message
    }

    private fun cells(
        body: Element,
        notebook: JsonNode,
        folder: Path,
        highlighters: (String) -> SyntaxHighlighter?,
        markdown: MarkdownSession?,
    ) {
        val metadata = notebook.path("metadata")
        val language =
            metadata
                .path("language_info")
                .path("name")
                .asString()
                .ifEmpty { metadata.path("kernelspec").path("language").asString() }
                .ifEmpty { "python" }
                .lowercase()
        val highlighter = highlighters(language)
        for ((index, cell) in notebook.path("cells").values().withIndex()) {
            when (cell.path("cell_type").asString()) {
                "markdown" -> {
                    markdownCell(body, cell, folder, markdown, "Cell ${index + 1}, line")
                }

                "code" -> {
                    // Markdown outputs are drawn like Markdown cells, their errors naming the output, in its lines.
                    codeCell(body, cell, highlighter, folder) { text ->
                        markdown(markdown, text, folder, "Cell ${index + 1} output, line")
                    }
                }

                else -> {
                    body
                        .appendElement("div")
                        .addClass("cell raw")
                        .appendElement("pre")
                        .text(cell.source())
                }
            }
        }
    }

    /** [text] rendered by [session], or as text without one. */
    private fun markdown(
        session: MarkdownSession?,
        text: String,
        folder: Path,
        label: String,
    ): Element {
        if (session == null) return Element("div").also { it.appendElement("pre").text(text) }
        return Jsoup.parseBodyFragment(session.body(text, folder, label)).body()
    }

    private fun markdownCell(
        body: Element,
        cell: JsonNode,
        folder: Path,
        session: MarkdownSession?,
        label: String,
    ) {
        val div = body.appendElement("div").addClass("cell markdown")
        // Images attached to the cell (`![x](attachment:name.png)`, `<img src="attachment:…">`): the sanitiser drops
        // the `attachment:` scheme, so they get a marker path first and are embedded afterwards.
        val markdown =
            cell
                .source()
                .replace("](attachment:", "]($ATTACHMENT")
                .replace("src=\"attachment:", "src=\"$ATTACHMENT")
        appendAll(div, markdown(session, markdown, folder, label))
        for (image in div.select("img[src^=$ATTACHMENT]")) {
            val name = URLDecoder.decode(image.attr("src").removePrefix(ATTACHMENT), Charsets.UTF_8)
            val data = cell.path("attachments").path(name)
            val type = data.propertyNames().firstOrNull { it.startsWith("image/") }
            if (type == null) image.removeAttr("src") else image.attr("src", dataUri(type, data.path(type)))
        }
    }

    private fun codeCell(
        body: Element,
        cell: JsonNode,
        highlighter: SyntaxHighlighter?,
        folder: Path,
        markdown: (String) -> Element,
    ) {
        val div = body.appendElement("div").addClass("cell code")
        val count = cell.path("execution_count").takeIf { it.isNumber }?.asInt()
        div.appendElement("div").addClass("prompt").text("In [${count ?: " "}]:")
        highlighted(div.appendElement("pre").appendElement("code"), cell.source(), highlighter)
        for (output in cell.path("outputs").values()) output(div, output, folder, markdown)
    }

    private fun output(
        div: Element,
        output: JsonNode,
        folder: Path,
        markdown: (String) -> Element,
    ) {
        val out = div.appendElement("div").addClass("output")
        when (output.path("output_type").asString()) {
            "stream" -> {
                out.addClass(output.path("name").asString())
                out.appendElement("pre").text(stripAnsi(output.path("text").joined()))
            }

            "error" -> {
                val traceback = output.path("traceback").values().joinToString("\n") { it.asString() }
                val text =
                    traceback.ifEmpty {
                        "${output.path(
                            "ename",
                        ).asString()}: ${output.path("evalue").asString()}"
                    }
                out.addClass("error").appendElement("pre").text(stripAnsi(text))
            }

            else -> {
                rich(out, output.path("data"), folder, markdown)
            }
        }
    }

    /** The richest representation of an `execute_result` or `display_data` that the preview can show. */
    private fun rich(
        out: Element,
        data: JsonNode,
        folder: Path,
        markdown: (String) -> Element,
    ) {
        val image = listOf("image/png", "image/jpeg").firstOrNull { data.has(it) }
        // Plotting libraries often store HTML that is only scripts, which sanitising leaves empty.
        val html =
            data
                .takeIf {
                    it.has("text/html")
                }?.let { PreviewHtml.sanitized(it.path("text/html").joined(), folder) }
        when {
            image != null -> {
                out.appendElement("img").attr("src", dataUri(image, data.path(image)))
            }

            data.has("image/svg+xml") -> {
                val svg = Base64.getEncoder().encodeToString(data.path("image/svg+xml").joined().toByteArray())
                out.appendElement("img").attr("src", "data:image/svg+xml;base64,$svg")
            }

            html != null && (html.text().isNotBlank() || html.selectFirst("img, table") != null) -> {
                appendAll(out, html)
            }

            data.has("text/markdown") -> {
                appendAll(out, markdown(data.path("text/markdown").joined()))
            }

            data.has("text/plain") -> {
                out.appendElement("pre").text(stripAnsi(data.path("text/plain").joined()))
            }
        }
    }

    /** [code] as text with the highlighter's token spans, like fenced code in Markdown. */
    private fun highlighted(
        element: Element,
        code: String,
        highlighter: SyntaxHighlighter?,
    ) {
        writeHighlighted(code, highlighter, { element.appendText(it) }) { token, styleClass ->
            element.appendElement("span").addClass(styleClass).text(token)
        }
    }

    /** Moves all of [source]'s nodes into [target], text between and around its elements too. */
    private fun appendAll(
        target: Element,
        source: Element,
    ) = source.childNodes().toList().forEach { target.appendChild(it) }

    /** Base64 image data from a notebook (often split into lines) as a `data:` URI. */
    private fun dataUri(
        type: String,
        base64: JsonNode,
    ) = "data:$type;base64,${base64.joined().filterNot(Char::isWhitespace)}"

    /** A cell's `source`: a string, or a list of lines to join (nbformat allows both). */
    private fun JsonNode.source() = path("source").joined()

    private fun JsonNode.joined(): String = if (isArray) values().joinToString("") { it.asString() } else asString()

    private fun stripAnsi(text: String) = ansiCodes.replace(text, "")
}
