package dev.sluide.editors.markdown

import dev.sluide.editors.mermaidrendering.MermaidAssets
import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.FenceRenderer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FenceSession
import dev.sluide.editors.preview.FenceSessions
import dev.sluide.editors.preview.PageAsset
import org.jsoup.nodes.Element

/**
 * Draws ` ```diagram ` fences as `pre.diagram` (source in `data-source`, fence line in `data-line`) for a script to
 * draw, and brings assets to a page that has one: for the tests of how Markdown and notebook pages load what their
 * fences need. The assets are Mermaid's, which are real and handy, not what the fence draws with.
 */
internal class AssetFenceRenderer : FenceRenderer {
    override val languages = setOf("diagram")

    override fun session(
        rerender: () -> Unit,
        runLater: (Runnable) -> Unit,
    ): FenceSession =
        object : FenceSession {
            override fun placeholder(block: FenceBlock): String =
                Element("pre")
                    .addClass("diagram")
                    .attr("data-source", block.code)
                    .attr("data-line", block.line.toString())
                    .text(block.code)
                    .outerHtml()

            override fun insert(page: Element): List<String> = emptyList()

            override fun assets(): List<PageAsset> = MermaidAssets.all

            override fun drawAll(page: Element): List<String> = emptyList()

            override fun close() {}
        }
}

internal object AssetFences {
    val registry = FenceRenderers(listOf(AssetFenceRenderer()))

    /** A view's sessions that never render again. */
    fun sessions(): FenceSessions = registry.sessions({}, Runnable::run)
}
