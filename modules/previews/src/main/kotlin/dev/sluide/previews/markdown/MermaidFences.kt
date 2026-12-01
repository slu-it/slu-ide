package dev.sluide.previews.markdown

import dev.sluide.previews.preview.FenceBlock
import dev.sluide.previews.preview.FenceRenderer
import dev.sluide.previews.preview.FenceSession
import dev.sluide.previews.preview.PageAsset
import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Element
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Draws the ` ```mermaid ` fences of Markdown pages with Mermaid (bundled in `vendor/mermaid`, `securityLevel:
 * 'strict'`): in the preview the page's script draws them (`sluide.renderDiagrams`, `preview.js`) from the source kept
 * in `data-source`, so that they can be drawn again in the other colour scheme; for an export [renderer] draws them in
 * both themes. Spring uses the constructor without arguments; after PlantUML among the fence renderers.
 */
@Component
@Order(2)
class MermaidFenceRenderer internal constructor(
    private val renderer: ExportRenderer,
) : FenceRenderer {
    @Autowired
    constructor() : this(WebViewExportRenderer())

    override val languages = setOf("mermaid")

    override fun session(
        rerender: () -> Unit,
        runLater: (Runnable) -> Unit,
    ): FenceSession = MermaidFences(renderer)
}

/**
 * The Mermaid fences of a page: each a `pre.mermaid` with its source as text and in `data-source`, which the page's
 * script draws; an export draws them with [renderer] instead ([drawAll]).
 */
internal class MermaidFences(
    private val renderer: ExportRenderer,
) : FenceSession {
    override fun placeholder(block: FenceBlock): String =
        Element("pre")
            .addClass("mermaid")
            .attr("data-source", block.code)
            .attr("data-line", block.line.toString())
            .text(block.code)
            .outerHtml()

    /** Nothing to insert: the page's script draws the diagrams. */
    override fun insert(page: Element): List<String> = emptyList()

    override fun assets(): List<PageAsset> =
        listOf(
            PageAsset(
                "/dev/sluide/previews/vendor/mermaid/mermaid.min.js",
                PageAsset.Kind.SCRIPT,
                "sluide.renderDiagrams();",
            ),
        )

    /**
     * Replaces the diagrams in [page] by their drawings as [renderer] gives them (Mermaid's sanitised SVG in both themes,
     * as the preview inserts them); a diagram that could not be drawn shows its error. Returns the problems for the user.
     */
    override fun drawAll(page: Element): List<String> {
        val diagrams = page.select("pre.mermaid")
        val rendering = renderer.render(emptyList(), diagrams.map { it.attr("data-source") })
        return diagrams.zip(rendering.diagrams).mapIndexedNotNull { i, (diagram, drawn) ->
            val (light, dark) = drawn.light to drawn.dark
            if (drawn.error == null && light != null && dark != null) {
                val replacement = Element("div").addClass("diagram")
                replacement.appendElement("div").addClass("diagram-light").appendChild(DataNode(light))
                replacement.appendElement("div").addClass("diagram-dark").appendChild(DataNode(dark))
                diagram.replaceWith(replacement)
                null
            } else {
                val error = drawn.error ?: "Not drawn"
                val shown = Element("pre").addClass("mermaid").addClass("error").text(error)
                // Not Mermaid's error, so no syntax error.
                if (drawn.failed) shown.addClass("failed")
                diagram.replaceWith(shown)
                "Diagram ${i + 1} could not be drawn: $error"
            }
        }
    }

    override fun close() {}
}
