package dev.sluide.editors.bicep

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.mermaidrendering.MermaidPreview
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.LiveCost
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.PreviewPage
import dev.sluide.editors.preview.loadPage
import dev.sluide.textediting.CommentSyntax
import javafx.scene.web.WebEngine
import org.jsoup.nodes.Element
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * Shows Bicep files (`.bicep`) as highlighted source (the registry's `bicep`) and, one click away, the graph of their
 * resources and modules ([BicepPreview]).
 */
@Component
class BicepFileViewer(
    highlighters: SyntaxHighlighters,
) : PreviewFileViewer(
        setOf("bicep"),
        checkNotNull(highlighters.forLanguage("bicep")),
        BicepPreview,
        CommentSyntax.SLASHES,
    )

/**
 * The resource graph ([BicepResourceGraph]) drawn by Mermaid like a Mermaid file ([MermaidPreview]): zoomable, fitted
 * at first, drawn again in the other colour scheme. A file without resources or modules shows a note instead.
 */
internal object BicepPreview : Preview {
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) = engine.loadPage(build(text, file, dark, root, null).html)

    override val liveUpdate get() = LiveUpdate.SWAP

    // The cost of a swap is Mermaid drawing the graph, which grows with the resources (at most 200 are drawn, some
    // 580 ms), not with the Bicep source's characters: a resource takes some 250 characters at least, a node 2.5 ms.
    override val liveCost get() = LiveCost(55.0, 10.0)

    override fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ) = built(text, dark)

    fun render(
        text: String,
        dark: Boolean,
    ): String = built(text, dark).html

    /**
     * The page of [text] as a [BuiltPage]; if [graphOf] throws, the page of the note "could not be read" with that
     * message as its problem, which keeps the last graph shown. A file without resources is no problem.
     */
    fun built(
        text: String,
        dark: Boolean,
        graphOf: (String) -> BicepResourceGraph = BicepResourceGraph::of,
    ): BuiltPage {
        val graph =
            try {
                graphOf(text)
            } catch (e: RuntimeException) {
                val message = "The resource graph could not be read: ${e.message}"
                return note(message, dark, message)
            }
        if (graph.isEmpty) return note("No resources or modules in this file.", dark)
        return MermaidPreview.built(graph.mermaid, dark, graph.note)
    }

    private fun note(
        text: String,
        dark: Boolean,
        problem: String? = null,
    ): BuiltPage {
        val body = Element("body")
        body.appendElement("p").addClass("diagram-note").text(text)
        return PreviewPage.built(body, dark, problem = problem)
    }

    override val defaultMode get() = PreviewMode.SOURCE

    override val zooms get() = true
}
