package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
import javafx.scene.web.WebEngine
import org.jsoup.nodes.Element
import java.nio.file.Path

/**
 * A viewer of `.txtpage` files whose preview is a plain page that shows the saved text of the file, and zooms as a
 * document (scripts off): for the tests of the preview base that need a page which follows the file.
 */
internal class TextPageViewer :
    PreviewFileViewer(
        setOf("txtpage"),
        CoreHighlighters.json,
        object : Preview {
            override fun load(
                engine: WebEngine,
                file: Path,
                text: String,
                dark: Boolean,
                root: Path,
            ) = engine.loadPage(PreviewPage.render(Element("body").text(text), dark))
        },
    )
