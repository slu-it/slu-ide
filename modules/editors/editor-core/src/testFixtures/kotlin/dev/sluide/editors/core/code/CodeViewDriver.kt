package dev.sluide.editors.core.code

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import javafx.application.Platform
import javafx.collections.ObservableList
import javafx.scene.Node
import javafx.scene.control.TextField
import org.fxmisc.richtext.CodeArea
import java.nio.file.Path

/** The style class of the gutter's cells. */
const val GUTTER_STYLE: String = Gutter.GUTTER_STYLE

/**
 * Test access to the code view that [CodeFileViewer.open] returns, whose class and members are internal to the module:
 * the text area, the find bar, the soft wrap button and what an extension of a language viewer needs to be tested
 * through the real view.
 */
class CodeViewDriver internal constructor(
    private val view: CodeView,
) {
    val node: Node get() = view.node
    val area: CodeArea get() = view.area
    val findBar = FindBarDriver(view.findBar)
    val softWrapButton: Node get() = view.softWrapButton
    val toolbarItems: ObservableList<Node> get() = view.toolbarItems
    val text: String get() = view.text
    val dirty get() = view.dirty
    var host: FileViewHost?
        get() = view.host
        set(value) {
            view.host = value
        }

    fun save() = view.save()

    fun reload() = view.reload()

    fun dispose() = view.dispose()

    fun focusText() = view.focusText()

    fun moved(to: Path): Boolean = view.moved(to)
}

/** The find bar of a [CodeViewDriver]. */
class FindBarDriver internal constructor(
    private val bar: FindBar,
) {
    val query: TextField get() = bar.query
    val replacement: TextField get() = bar.replacement
    val regex get() = bar.regex

    fun open(
        replacing: Boolean = false,
        fromSelection: Boolean = true,
    ) = bar.open(replacing, fromSelection)

    fun next(focus: Boolean = true) = bar.next(focus)

    fun replaceAll() = bar.replaceAll()
}

/** This view as a [CodeViewDriver]; it must be the view of a [CodeFileViewer]. */
fun FileView.codeView(): CodeViewDriver = CodeViewDriver(this as CodeView)

/** Whether this view is the code view of a [CodeFileViewer]. */
fun FileView.isCodeView(): Boolean = this is CodeView

/**
 * Opens [file] in a code view set up like [viewer] sets it up, with its highlighting handed to [dispatch] instead of
 * the FX thread (a test that never runs it sees no highlighting arrive); [extend] stands in for the viewer's own
 * `extend`. FX thread.
 */
fun openCodeView(
    file: Path,
    viewer: CodeFileViewer,
    dispatch: (Runnable) -> Unit = Platform::runLater,
    extend: (ExtensibleCodeEditor) -> AutoCloseable,
): CodeViewDriver {
    val view =
        CodeView(
            file,
            viewer.sourceHighlighter,
            viewer.comment,
            viewer.defaultIndent,
            ownToolbar = true,
            dispatch = dispatch,
        )
    view.closeOnDispose(extend(view.extensible))
    return CodeViewDriver(view)
}
