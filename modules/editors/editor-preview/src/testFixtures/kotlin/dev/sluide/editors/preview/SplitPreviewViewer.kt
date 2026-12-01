package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
import javafx.scene.web.WebEngine
import org.jsoup.nodes.Element
import java.nio.file.Path

/**
 * A viewer of `.prv` files (a name no module's tests need otherwise) whose preview does not zoom and opens split, as a
 * Markdown preview does: a plain page that says "split" beside the source. For tests of other modules that need such a
 * preview without a type module's viewer.
 */
class SplitPreviewViewer :
    PreviewFileViewer(
        setOf("prv"),
        CoreHighlighters.json,
        object : Preview {
            override fun load(
                engine: WebEngine,
                file: Path,
                text: String,
                dark: Boolean,
                root: Path,
            ) = engine.loadPage(PreviewPage.render(Element("body").text("split"), dark))
        },
    ) {
    /** Shows the content of a `.prv` file too, as the encrypted view hands it over. */
    override fun opensContent(name: String): Boolean = name.endsWith(".prv", ignoreCase = true)
}
