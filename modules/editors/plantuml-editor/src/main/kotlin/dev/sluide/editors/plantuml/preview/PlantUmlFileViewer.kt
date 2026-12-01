package dev.sluide.editors.plantuml.preview

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.plantuml.engine.PlantUml
import dev.sluide.editors.plantuml.engine.Rendering
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.textediting.CommentSyntax
import javafx.stage.Window
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture

/**
 * Shows PlantUML files (`.puml`, `.plantuml`, `.pu`, `.iuml`) as highlighted source beside their diagrams, drawn by
 * the app's PlantUML engine ([PlantUml.shared], ADR 0193) through [render]; each view gets its own [PlantUmlPreview].
 * Spring uses the constructor with the registry.
 */
@Component
class PlantUmlFileViewer internal constructor(
    highlighters: SyntaxHighlighters,
    private val ask: (Window?, Pair<Int, Int>) -> Pair<Int, Int>? = ::askPngSize,
    private val render: (source: String, firstLine: Int) -> CompletableFuture<Rendering>,
) : PreviewFileViewer(
        setOf("puml", "plantuml", "pu", "iuml"),
        checkNotNull(highlighters.forLanguage("plantuml")),
        // Never shown: every view gets its own preview (newPreview).
        PlantUmlPreview(render, ask = ask),
        CommentSyntax.PLANTUML,
    ) {
    @Autowired
    constructor(
        highlighters: SyntaxHighlighters,
    ) : this(highlighters, render = { source, firstLine -> PlantUml.shared.render(source, firstLine) })

    override fun newPreview(): Preview = PlantUmlPreview(render, ask = ask)
}
