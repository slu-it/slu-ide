package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.AsciidocResult
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.fenceLanguage
import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.FenceSessions
import dev.sluide.editors.preview.PageAsset
import dev.sluide.editors.preview.PreviewHtml
import dev.sluide.editors.preview.writeHighlighted
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.nio.file.Path

/**
 * What the preview page ([AsciidocPage]) and the HTML export share of building a page from a conversion (ADR 0210):
 * the sanitised body with the diagrams' placeholders and the highlighted listings, and the frame around it.
 */
internal class AsciidocBody(
    private val highlighters: (String) -> SyntaxHighlighter?,
) {
    /**
     * The body of [result], the conversion of a file in [folder]: each diagram block is the placeholder of [fences],
     * `[source,x]` listings are highlighted, the HTML is sanitised ([PreviewHtml]: passthrough blocks bring the
     * author's HTML unchanged) and local images are embedded. The caller deals with the other images and the
     * sessions' output, then [wrapContent]s the body.
     */
    fun sanitized(
        result: AsciidocResult,
        folder: Path,
        fences: FenceSessions,
    ): Element {
        val converted = Jsoup.parseBodyFragment(result.body)
        placeDiagrams(converted, result, fences)
        highlightListings(converted)
        return PreviewHtml.sanitized(converted.body().html(), folder)
    }

    /** Replaces each diagram block by its session's placeholder, matched in page order with [result]'s diagrams. */
    private fun placeDiagrams(
        converted: Document,
        result: AsciidocResult,
        fences: FenceSessions,
    ) {
        val diagrams = result.diagrams.iterator()
        for (pre in converted.select("pre[data-asciidoc-diagram]")) {
            if (!diagrams.hasNext()) break
            val diagram = diagrams.next()
            val block = FenceBlock(diagram.language, diagram.code, diagram.line, diagram.firstContentLine + 1, "Line")
            val session = fences.sessionFor(block) ?: continue
            pre.before(session.placeholder(block))
            pre.remove()
        }
    }

    /** Highlights the code of each `[source,x]` listing whose language has a highlighter and that has no callouts. */
    private fun highlightListings(converted: Document) {
        for (code in converted.select("pre.highlight > code[data-lang]")) {
            // Callouts (`b.conum`) are elements in the code; highlighting would flatten them to text.
            if (code.childrenSize() > 0) continue
            val text = code.wholeText()
            code.empty()
            // Without a highlighter for the language, all of it is plain text again.
            writeHighlighted(text, highlighters(fenceLanguage(code.attr("data-lang"))), {
                code.appendText(it)
            }) { token, styleClass ->
                code.appendElement("span").addClass(styleClass).text(token)
            }
        }
    }

    companion object {
        /** The body class that keeps the page light whatever the scheme (`sluide.setDark`, `preview.js`). */
        const val LIGHT = "always-light"

        /** What takes back the previews' base stylesheet where Asciidoctor's leaves it alone. */
        val RESET = PageAsset("/dev/sluide/editors/asciidoc/preview/asciidoc-preview.css", PageAsset.Kind.STYLE)

        /** Asciidoctor's own page has the document in #content, which its stylesheet lays out. */
        fun wrapContent(body: Element) {
            val content = body.prependElement("div").id("content")
            content.insertChildren(0, body.childNodes().drop(1))
        }
    }
}
