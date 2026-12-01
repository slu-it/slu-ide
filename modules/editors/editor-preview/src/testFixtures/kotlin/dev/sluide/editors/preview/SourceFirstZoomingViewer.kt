package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
import javafx.scene.web.WebEngine
import org.jsoup.nodes.Element
import java.nio.file.Path

/**
 * A viewer of `.dgm` files (a name no module's tests need otherwise) whose page zooms, as a graph preview's does
 * ([Preview.zooms]), but which opens as source alone ([Preview.defaultMode] is [PreviewMode.SOURCE]), like the Bicep
 * viewer. For tests of other modules that need such a preview without a type module's viewer.
 */
class SourceFirstZoomingViewer :
    PreviewFileViewer(
        setOf("dgm"),
        CoreHighlighters.json,
        object : Preview {
            override fun load(
                engine: WebEngine,
                file: Path,
                text: String,
                dark: Boolean,
                root: Path,
            ) = engine.loadPage(PreviewPage.render(Element("body").addClass("zoomable").text("diagram"), dark))

            override val defaultMode get() = PreviewMode.SOURCE

            override val zooms get() = true
        },
    )
