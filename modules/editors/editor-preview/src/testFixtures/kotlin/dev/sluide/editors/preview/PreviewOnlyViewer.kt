package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
import javafx.scene.web.WebEngine
import org.jsoup.nodes.Element
import java.nio.file.Path

/**
 * A viewer of `.ipynb` files (a name no module's tests need otherwise) whose preview shows alone, as a notebook's
 * does ([Preview.defaultMode] is [PreviewMode.PREVIEW]): a plain page that says "preview", no source beside it. For
 * tests of other modules that need a viewer that opens in its preview without a type module's viewer.
 */
class PreviewOnlyViewer :
    PreviewFileViewer(
        setOf("ipynb"),
        CoreHighlighters.json,
        object : Preview {
            override fun load(
                engine: WebEngine,
                file: Path,
                text: String,
                dark: Boolean,
                root: Path,
            ) = engine.loadPage(PreviewPage.render(Element("body").text("preview"), dark))

            override val defaultMode get() = PreviewMode.PREVIEW
        },
    )
