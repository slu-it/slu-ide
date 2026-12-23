package dev.sluide.editors.preview

import javafx.scene.layout.StackPane
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.CopyOnWriteArrayList

/** A [FigureView] of its own in [container] that shows [content], its page done. */
internal class OpenFigureView(
    container: StackPane,
    content: FigureContent,
    copies: Boolean = true,
) {
    /** What the view told its owner: `open https://…`, `step -1`, `close`. */
    val calls = CopyOnWriteArrayList<String>()

    val view =
        fx {
            FigureView(content.dark, copies, { calls += "open $it" }, { calls += "step $it" }) { calls += "close" }
        }

    val page = FiguresPage(view.webView)

    init {
        fx {
            container.children.setAll(previewViewPane(view.node))
            view.show(content)
        }
        awaitFigure()
    }

    /** Waits until [element] is in the page, loaded. */
    fun awaitFigure(element: String = FIGURE) {
        page.until { page.script("!!$element && $element.complete !== false") == true }
        page.settle()
    }

    companion object {
        /** The shown figure's element. */
        const val FIGURE = "document.querySelector('body > img, body > div > svg')"

        private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()
    }
}
