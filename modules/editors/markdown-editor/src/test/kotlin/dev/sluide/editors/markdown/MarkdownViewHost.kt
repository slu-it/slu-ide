package dev.sluide.editors.markdown

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.sourceArea
import javafx.concurrent.Worker
import javafx.scene.Node
import org.fxmisc.richtext.CodeArea
import org.testfx.api.FxRobot
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** A window that has [extensions] for its code editors, and opens nothing. */
internal fun fileViewHost(extensions: CodeEditorExtensions): FileViewHost =
    object : FileViewHost {
        private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

        override fun openFile(file: Path) = false

        override fun openWebPage(uri: URI) {}

        override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
    }

/** A Markdown view of a file, with the code editor its extensions extended and that editor's source area. */
internal class MarkdownViewShown(
    val view: PreviewFileView,
    val editor: ExtensibleCodeEditor,
    val area: CodeArea,
)

/**
 * Opens the Markdown file [file] in a view whose window has [extensions] for its code editors (one more is added, to
 * catch the editor), puts the view's node into the scene with [place], and waits for the preview page to load.
 */
internal fun markdownViewWith(
    robot: FxRobot,
    file: Path,
    extensions: CodeEditorExtensions,
    place: (Node) -> Unit,
): MarkdownViewShown {
    val view =
        WaitForAsyncUtils
            .asyncFx<PreviewFileView> {
                MarkdownFileViewer(TestHighlighters.registry, TestFences.registry).open(file) as PreviewFileView
            }.get()
    var editor: ExtensibleCodeEditor? = null
    extensions.add {
        editor = it
        null
    }
    robot.interact {
        place(view.node)
        view.host = fileViewHost(extensions)
    }
    WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
        WaitForAsyncUtils.asyncFx<Boolean> { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }.get()
    }
    WaitForAsyncUtils.waitForFxEvents()
    return MarkdownViewShown(view, checkNotNull(editor), view.sourceArea)
}
