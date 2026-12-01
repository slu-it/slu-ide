package dev.sluide.editors.plantuml

import dev.sluide.editors.plantuml.engine.Diagram
import dev.sluide.editors.plantuml.engine.Rendering
import dev.sluide.editors.plantuml.preview.PlantUmlFenceRenderer
import dev.sluide.editors.preview.FenceRenderer
import java.util.concurrent.CompletableFuture

/**
 * What a fake PlantUML engine draws for a source, in the shape of the engine's own result, which is internal: the
 * [parts] in source order and whether the built-in layout drew them.
 */
class FakeDrawing(
    val parts: List<Part>,
    val builtInLayout: Boolean = false,
) {
    sealed interface Part

    /** A drawn page: its SVG in the light colours and in the dark mode. */
    data class Drawn(
        val lightSvg: String,
        val darkSvg: String,
    ) : Part

    /** A page that failed: PlantUML's message and the 1-based line in the caller's numbering, if one fits. */
    data class Failed(
        val message: String,
        val line: Int?,
    ) : Part
}

private fun FakeDrawing.toRendering() =
    Rendering(
        parts.map {
            when (it) {
                is FakeDrawing.Drawn -> Diagram.Drawn(it.lightSvg, it.darkSvg)
                is FakeDrawing.Failed -> Diagram.Failed(it.message, it.line)
            }
        },
        builtInLayout,
    )

/** The PlantUML fence renderer with the drawings of [draw] instead of the engine's. */
fun fakePlantUmlFenceRenderer(draw: (source: String, firstLine: Int) -> CompletableFuture<FakeDrawing>): FenceRenderer =
    PlantUmlFenceRenderer { source, firstLine -> draw(source, firstLine).thenApply { it.toRendering() } }
