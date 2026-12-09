package dev.sluide.editors.mermaidrendering

import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.PageAsset
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewPage
import dev.sluide.editors.preview.loadPage
import javafx.scene.web.WebEngine
import org.jsoup.nodes.Element
import java.nio.file.Path

/**
 * The file as one diagram, drawn like ` ```mermaid ` fences in Markdown ([MermaidAssets], `mermaid.js`), but
 * with `data-errors`: a diagram that does not parse shows Mermaid's error message instead of nothing. On the body,
 * `mermaid-file` and `zoomable` make the page scroll instead of the diagram and give the diagram the zoom
 * (`sluide.setZoom`, [dev.sluide.editors.preview.ZoomControls]), which its `data-zoom-…` attributes describe for
 * `preview.js`: fitted into the room below the note or at a fixed scale, a click on the diagram switching between
 * fitted and 100%.
 */
object MermaidPreview : Preview {
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) = engine.loadPage(build(text, file, dark, root, null).html)

    override val zooms get() = true

    override val liveUpdate get() = LiveUpdate.SWAP

    override fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ) = built(text, dark)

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
    ): String = built(source, dark, note, links, assets).html

    /**
     * [render]'s page as a [BuiltPage]: the frame holds the assets, so pages of
     * different sources, notes and links have equal frames, and a swap of the body does not parse Mermaid's 3.5 MB
     * library again. Any thread.
     */
    fun built(
        source: String,
        dark: Boolean,
        note: String? = null,
        links: Set<String> = emptySet(),
        assets: List<PageAsset> = emptyList(),
    ): BuiltPage {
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
        return PreviewPage.built(body, dark, MermaidAssets.all + assets)
    }
}
