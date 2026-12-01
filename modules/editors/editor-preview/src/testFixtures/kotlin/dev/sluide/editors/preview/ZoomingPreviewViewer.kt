package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
import javafx.scene.web.WebEngine
import org.jsoup.nodes.Element
import java.nio.file.Path

/**
 * A viewer of `.mmd` files (a name no module's tests need otherwise) whose page zooms, as a diagram's does
 * ([Preview.zooms]): it opens split, a plain page that says "diagram" beside the source. For tests of other modules
 * that need a zooming preview without a type module's viewer.
 */
class ZoomingPreviewViewer :
    PreviewFileViewer(
        setOf("mmd"),
        CoreHighlighters.json,
        object : Preview {
            override fun load(
                engine: WebEngine,
                file: Path,
                text: String,
                dark: Boolean,
                root: Path,
            ) = engine.loadPage(PreviewPage.render(Element("body").addClass("zoomable").text("diagram"), dark))

            override val zooms get() = true
        },
    )
