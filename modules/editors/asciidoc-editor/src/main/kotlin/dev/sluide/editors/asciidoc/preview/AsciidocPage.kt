package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.AsciidocResult
import dev.sluide.editors.asciidoc.engine.asciidoctorStylesheet
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.FenceSessions
import dev.sluide.editors.preview.FigureAssets
import dev.sluide.editors.preview.PreviewHtml
import dev.sluide.editors.preview.PreviewPage
import org.jsoup.Jsoup
import java.nio.file.Path

/**
 * The preview page of an AsciiDoc conversion (ADR 0210), built on the view's build thread:
 * - each diagram block (`pre[data-asciidoc-diagram]`) is the placeholder of the view's [FenceSessions], drawn after
 *   the sanitiser like a Markdown fence;
 * - a `[source,x]` listing is highlighted like the code views when [highlighters] knows `x`;
 * - the markers of checklist items are `disabled` checkboxes ([AsciidocTaskBoxes]), only in the page;
 * - the HTML is sanitised ([PreviewHtml]): passthrough blocks bring the author's HTML unchanged;
 * - the page has Asciidoctor's default [stylesheet] after the previews' own and [AsciidocBody.RESET] between them, so that it looks
 *   as Asciidoctor renders it; it is light in a dark scheme too (`always-light`), as the user decided.
 */
internal class AsciidocPage(
    highlighters: (String) -> SyntaxHighlighter?,
    stylesheet: String = asciidoctorStylesheet(),
) {
    private val parts = AsciidocBody(highlighters)

    private val style = withoutRemote(stylesheet)

    /** The page of [result], the conversion of [text], a file in [folder], with its diagrams drawn by [fences]. */
    fun built(
        result: AsciidocResult,
        folder: Path,
        fences: FenceSessions,
        text: String,
    ): BuiltPage {
        val body = parts.sanitized(result, folder, fences)
        // The sanitiser embeds local images; any other would be loaded from elsewhere (ADR 0165), or not at all.
        body.select("img[src]").forEach { if (!it.attr("src").startsWith("data:")) it.removeAttr("src") }
        AsciidocTaskBoxes.show(body, text)
        fences.insert(body)
        AsciidocBody.wrapContent(body)
        return PreviewPage.built(
            body.addClass(AsciidocBody.LIGHT),
            false,
            // The figure assets always, so that the first image typed does not change the page's frame, and before the
            // diagrams' own: a diagram script tells the figures' one that it has drawn (ADR 0219).
            listOf(AsciidocBody.RESET) + FigureAssets.all + fences.assets(),
            extraStyles = listOf(style),
        )
    }

    companion object {
        /** A page that says [text] instead of a document ("Starting Asciidoctor…"); light like a document's. */
        fun message(text: String): BuiltPage {
            val body = Jsoup.parseBodyFragment("").body().addClass(AsciidocBody.LIGHT)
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
