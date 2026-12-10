package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.AsciidocResult
import dev.sluide.editors.asciidoc.engine.asciidoctorStylesheet
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.fenceLanguage
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.FenceSessions
import dev.sluide.editors.preview.PageAsset
import dev.sluide.editors.preview.PreviewHtml
import dev.sluide.editors.preview.PreviewPage
import dev.sluide.editors.preview.writeHighlighted
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.nio.file.Path

/**
 * The preview page of an AsciiDoc conversion (ADR 0210), built on the view's build thread:
 * - each diagram block (`pre[data-asciidoc-diagram]`) is the placeholder of the view's [FenceSessions], drawn after
 *   the sanitiser like a Markdown fence;
 * - a `[source,x]` listing is highlighted like the code views when [highlighters] knows `x`;
 * - the HTML is sanitised ([PreviewHtml]): passthrough blocks bring the author's HTML unchanged;
 * - the page has Asciidoctor's default [stylesheet] after the previews' own and [RESET] between them, so that it looks
 *   as Asciidoctor renders it; it is light in a dark scheme too (`always-light`), as the user decided.
 */
internal class AsciidocPage(
    private val highlighters: (String) -> SyntaxHighlighter?,
    stylesheet: String = asciidoctorStylesheet(),
) {
    private val style = withoutRemote(stylesheet)

    /** The page of [result], the conversion of a file in [folder], with its diagrams drawn by [fences]. */
    fun built(
        result: AsciidocResult,
        folder: Path,
        fences: FenceSessions,
    ): BuiltPage {
        val converted = Jsoup.parseBodyFragment(result.body)
        placeDiagrams(converted, result, fences)
        highlightListings(converted)
        val body = PreviewHtml.sanitized(converted.body().html(), folder)
        // The sanitiser embeds local images; any other would be loaded from elsewhere (ADR 0165), or not at all.
        body.select("img[src]").forEach { if (!it.attr("src").startsWith("data:")) it.removeAttr("src") }
        fences.insert(body)
        // Asciidoctor's own page has the document in #content, which its stylesheet lays out.
        val content = body.prependElement("div").id("content")
        content.insertChildren(0, body.childNodes().drop(1))
        return PreviewPage.built(
            body.addClass(LIGHT),
            false,
            listOf(RESET) + fences.assets(),
            extraStyles = listOf(style),
        )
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
        private const val LIGHT = "always-light"

        /** What takes back the previews' base stylesheet where Asciidoctor's leaves it alone. */
        val RESET = PageAsset("/dev/sluide/editors/asciidoc/preview/asciidoc-preview.css", PageAsset.Kind.STYLE)

        /** A page that says [text] instead of a document ("Starting Asciidoctor…"); light like a document's. */
        fun message(text: String): BuiltPage {
            val body = Jsoup.parseBodyFragment("").body().addClass(LIGHT)
            body.appendElement("p").text(text)
            return PreviewPage.built(body, false)
        }
    }
}

/** `@import url(…)`, `@import "…"` and the like, up to the `;` that ends it. */
private val IMPORT = Regex("""(?i)@import\b[^;]*;?""")

/** A `url(…)` that leads off the machine: `http:`, `https:` or protocol-relative, any case, quoted or not. */
private val REMOTE_URL = Regex("""(?i)url\(\s*['"]?\s*(?:https?:|//)[^)]*\)""")

/**
 * [css] without what would load from elsewhere (pages load nothing remote, ADR 0165): its imports go, a remote `url()`
 * becomes `none`.
 */
internal fun withoutRemote(css: String): String = REMOTE_URL.replace(IMPORT.replace(css, ""), "none")
