package dev.sluide.editors.plantuml.preview

import dev.sluide.editors.plantuml.engine.Diagram
import dev.sluide.editors.plantuml.engine.PlantUml
import dev.sluide.editors.plantuml.engine.Rendering
import dev.sluide.editors.plantuml.engine.plantUmlBlocks
import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.FenceRenderer
import dev.sluide.editors.preview.FenceSession
import dev.sluide.editors.preview.PageAsset
import org.jsoup.nodes.Element
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * Draws the PlantUML fences (` ```plantuml `, ` ```puml `) of Markdown pages with [render] (the app's `PlantUml`, ADR
 * 0193); an empty fence stays an empty code block. Each view's session has its own [DiagramRenders]. Spring uses the
 * constructor without arguments; first among the fence renderers, so an export lists its problems first.
 */
@Component
@Order(1)
class PlantUmlFenceRenderer internal constructor(
    private val render: (source: String, firstLine: Int) -> CompletableFuture<Rendering>,
) : FenceRenderer {
    @Autowired
    constructor() : this({ source, firstLine -> PlantUml.shared.render(source, firstLine) })

    override val languages = setOf("plantuml", "puml")

    override fun draws(block: FenceBlock) = block.code.isNotBlank()

    override fun session(
        rerender: () -> Unit,
        runLater: (Runnable) -> Unit,
    ): FenceSession {
        val renders = DiagramRenders(render, rerender, runLater)
        // An export waits for each drawing: it never fails, and the engine gives up on one after 20 s.
        return PlantUmlFences(renders::get, { source, firstLine -> render(source, firstLine).join() }, renders::detach)
    }
}

/**
 * The PlantUML fences of one view's pages (a Markdown file, all Markdown cells of a notebook). Each fence's
 * [placeholder] is an empty element, marked by a class of this session that the text cannot know, and [insert] replaces
 * the placeholders in the sanitised page by the diagrams ([PlantUmlHtml.diagrams]) as [get] has them (the view's
 * `DiagramRenders.get`: null while one is drawn) or by "Drawing the diagram…", [drawAll] by those [draw] waits for;
 * each carries the fence's `data-line`. So the fence's text never becomes HTML: it reaches the page only as the
 * engine's SVG in a `data:` URI, which the sanitiser would drop. A fence without a `@start…` line is wrapped in
 * `@startuml`/`@enduml`. The source is drawn from line 1 on, so that a fence moved by an edit above it, or the same
 * fence twice, is drawn once; its error lines are shifted to the text's when the page is built: the source's first line
 * is the fence's first content line, or the line before it for a wrapped fence. [close] runs [detach].
 */
internal class PlantUmlFences(
    private val get: (source: String, firstLine: Int) -> Rendering?,
    private val draw: (source: String, firstLine: Int) -> Rendering,
    private val detach: () -> Unit,
) : FenceSession {
    private class Fence(
        val source: String,
        val firstLine: Int,
        val line: Int,
        val label: String,
    )

    private val marker = "plantuml-fence-" + UUID.randomUUID()

    /** The fences of the page being built. */
    private val fences = mutableListOf<Fence>()

    /**
     * The fences of the previous page, in order: the last drawing shown in each place and the text it belongs to (a
     * kept drawing stays with its old text), or the fence's text and null if none was shown.
     */
    private var shown: List<Pair<String, Rendering?>> = emptyList()

    override fun placeholder(block: FenceBlock): String {
        val code = block.code
        fences +=
            if (plantUmlBlocks(code)) {
                Fence(code, block.firstContentLine, block.line, block.label)
            } else {
                Fence(
                    "@startuml\n" + code.removeSuffix("\n") + "\n@enduml\n",
                    block.firstContentLine - 1,
                    block.line,
                    block.label,
                )
            }
        return "<div class=\"$marker-${fences.size - 1}\"></div>"
    }

    override fun insert(page: Element): List<String> = replace(page, get, ::identify)

    override fun drawAll(page: Element): List<String> = replace(page, draw) { element, _ -> unmark(element) }

    override fun assets(): List<PageAsset> = PlantUmlAssets.all

    override fun close() = detach()

    /**
     * Replaces the placeholders in [page], the sanitised page with all of them, by the fences' diagrams as [drawing]
     * has them, and starts the next page. A fence whose drawing is not there yet shows the drawing the previous page
     * showed in its place, if that fence was edited: if the previous page had as many fences and the previous one's text
     * is nowhere on this page (else it was moved). Returns a line for the user about each failed diagram shown:
     * "PlantUML diagram (line N) could not be drawn: …", N being the error's line in the text, or the fence's opening
     * line if PlantUML named none (the drawing took too long, for example), or "…: no @start…/@end… block" for a fence
     * PlantUML found no block in: it shows a note. [finish] gets what a fence is replaced by, and the source of what
     * that shows.
     */
    private fun replace(
        page: Element,
        drawing: (source: String, firstLine: Int) -> Rendering?,
        finish: (element: Element, source: String) -> Unit,
    ): List<String> {
        val fences = fences.toList()
        this.fences.clear()
        val previous = shown.takeIf { it.size == fences.size }.orEmpty()
        val sources = fences.map { it.source }.toSet()
        val shown = mutableListOf<Pair<String, Rendering?>>()
        val failed = mutableListOf<String>()
        fences.forEachIndexed { index, fence ->
            // Gone if the file's HTML swallowed it (an unclosed `<textarea>` takes the rest as text); it still counts.
            val placeholder = page.selectFirst("div.$marker-$index")
            if (placeholder == null) {
                shown += fence.source to null
                return@forEachIndexed
            }
            val drawn = drawing(fence.source, 1)
            val kept = if (drawn == null) previous.getOrNull(index)?.takeIf { it.first !in sources } else null
            val rendering = drawn ?: kept?.second
            // A kept drawing stays with the text it belongs to, so that it is kept again until the new one is there.
            shown += kept ?: (fence.source to drawn)
            // A `@start…` line without its `@end…` (the fence is not wrapped then): PlantUML makes no block of it.
            val noBlock = rendering != null && rendering.diagrams.isEmpty()
            if (noBlock) {
                failed +=
                    "PlantUML diagram (line ${fence.line + 1}) could not be drawn: no @start…/@end… block"
            }
            for (diagram in rendering?.diagrams.orEmpty().filterIsInstance<Diagram.Failed>()) {
                val line = diagram.line?.let { it + fence.firstLine - 1 } ?: (fence.line + 1)
                failed += "PlantUML diagram (line $line) could not be drawn: ${diagram.message}"
            }
            val element =
                if (rendering == null) {
                    PlantUmlHtml.drawing()
                } else if (noBlock) {
                    PlantUmlHtml.noBlock(inFence = true)
                } else {
                    PlantUmlHtml.diagrams(rendering, fence.label, fence.firstLine - 1)
                }
            finish(element, shown.last().first)
            placeholder.replaceWith(element.attr("data-line", fence.line.toString()))
        }
        this.shown = shown
        return failed
    }

    /**
     * Tells the figures of [element] that have no image apart from those of other fences, as `figures.js` would take
     * them for the same by their equal notes: by the [source] of what they show, only its hash, as the text itself
     * stays out of the page.
     */
    private fun identify(
        element: Element,
        source: String,
    ) {
        val id = UUID.nameUUIDFromBytes(source.toByteArray())
        element.select("[data-figure]").forEachIndexed { index, figure ->
            if (figure.selectFirst("img") == null) figure.attr("data-source", "$id-$index")
        }
    }

    /** An export shows no figure maximized: [element], a fence's own, loses their marks. */
    private fun unmark(element: Element) {
        element.select("[data-figure]").removeAttr("data-figure").removeAttr("data-figure-failed")
    }
}
