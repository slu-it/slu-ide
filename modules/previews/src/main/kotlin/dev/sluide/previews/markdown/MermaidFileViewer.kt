package dev.sluide.previews.markdown

import dev.sluide.fileviewers.SyntaxHighlighters
import dev.sluide.previews.loadPage
import dev.sluide.previews.preview.PageAsset
import dev.sluide.previews.preview.Preview
import dev.sluide.previews.preview.PreviewFileViewer
import dev.sluide.previews.preview.PreviewPage
import dev.sluide.textediting.CommentSyntax
import javafx.scene.web.WebEngine
import org.jsoup.nodes.Element
import org.springframework.stereotype.Component
import java.nio.file.Path

/** Shows Mermaid diagrams (`.mmd`, `.mermaid`) as highlighted source beside the drawn diagram ([MermaidPreview]). */
@Component
class MermaidFileViewer(
    highlighters: SyntaxHighlighters,
) : PreviewFileViewer(
        setOf("mmd", "mermaid"),
        checkNotNull(highlighters.forLanguage("mermaid")),
        MermaidPreview,
        CommentSyntax.MERMAID,
    )

/**
 * The file as one diagram, drawn like ` ```mermaid ` fences in Markdown ([MermaidAssets], `mermaid.js`), but
 * with `data-errors`: a diagram that does not parse shows Mermaid's error message instead of nothing. On the body,
 * `mermaid-file` and `zoomable` make the page scroll instead of the diagram and give the diagram the zoom
 * (`sluide.setZoom`, [dev.sluide.previews.preview.ZoomControls]), which its `data-zoom-…` attributes describe for
 * `preview.js`: fitted into the room below the note or at a fixed scale, a click on the diagram switching between
 * fitted and 100%.
 */
internal object MermaidPreview : Preview {
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) = engine.loadPage(render(text, dark))

    override val zooms get() = true

    /**
     * The page of [source], with [note] (if any) as a line above the diagram; both are only ever text and the source
     * an attribute value, never HTML. The nodes and subgraphs whose ids are [links] are clickable: `mermaid.js` marks
     * them and hands a click on one to the view ([Preview.openNode]) instead of zooming. The page loads [assets] after
     * Mermaid's (the workflow graph's stylesheet).
     */
    fun render(
        source: String,
        dark: Boolean,
        note: String? = null,
        links: Set<String> = emptySet(),
        assets: List<PageAsset> = emptyList(),
    ): String {
        val body =
            Element("body")
                .addClass("mermaid-file")
                .addClass("zoomable")
                .attr("data-zoom-target", "pre.mermaid svg")
                .attr("data-zoom-click", "pre.mermaid")
                .attr("data-zoom-fit", "room")
        if (note != null) body.appendElement("p").addClass("diagram-note").text(note)
        val pre =
            body
                .appendElement("pre")
                .addClass("mermaid")
                .attr("data-source", source)
                .attr("data-errors", "")
                .text(source)
        if (links.isNotEmpty()) pre.attr("data-node-links", links.joinToString(" "))
        return PreviewPage.render(body, dark, MermaidAssets.all + assets)
    }
}
