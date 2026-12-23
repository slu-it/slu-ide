package dev.sluide.editors.preview

import dev.sluide.editors.core.CodeEditor
import javafx.application.Platform
import javafx.beans.property.ObjectProperty
import javafx.scene.Node
import javafx.scene.input.MouseEvent
import javafx.scene.web.WebEngine

/**
 * What the table of contents of a [PreviewFileView] needs of the source and the page: lines, jumps, refreshing. A jump
 * in the preview shown alone first closes the maximized figure ([closeFigure]).
 */
internal class PreviewTocLink(
    private val source: CodeEditor,
    private val engine: WebEngine,
    private val mode: ObjectProperty<PreviewMode>,
    private val toc: () -> TableOfContents?,
    private val isLoaded: () -> Boolean,
    private val isDisposed: () -> Boolean,
    private val focusOwner: () -> Node?,
    private val focusText: () -> Unit,
    private val closeFigure: () -> Unit,
) {
    private var pending = false

    /** The last jump of the table of contents in the preview; forgotten when the page is rendered again. */
    private var jump: TocJump? = null

    fun forgetJump() {
        jump = null
    }

    /** The source line the table of contents starts from: the caret's, or the preview's top line if the source is hidden. */
    fun currentLine(): Int {
        if (mode.get() == PreviewMode.PREVIEW && isLoaded()) {
            // The page cannot always scroll a heading near its end to the top: where we put it is still its line.
            jump?.let { if (pageState() == it.page) return it.line }
            (engine.executeScript("sluide.topLine()") as? Number)?.let { return it.toInt() }
        }
        return source.caretLine
    }

    /** Updates the open table of contents to the caret and text; calls before it ran are merged into one. */
    fun refresh() {
        if (pending || toc()?.isOpen != true || mode.get() == PreviewMode.PREVIEW) return
        pending = true
        Platform.runLater {
            pending = false
            if (!isDisposed() && mode.get() != PreviewMode.PREVIEW) toc()?.refresh()
        }
    }

    /** Scroll position, height and width of the page; the same values mean the same layout. */
    private fun pageState(): String? =
        engine
            .executeScript("[window.scrollY, document.documentElement.scrollHeight, window.innerWidth].join(',')")
            as? String

    /**
     * A press in the view closes the table of contents unless it is in the table or its button. Afterwards, if the
     * focus is nowhere or in the closed table or in a view that is gone (a toolbar button or a scroll bar was pressed,
     * and neither takes focus), it goes back to the source or the preview.
     */
    fun closeOnPress(event: MouseEvent) {
        val toc = toc() ?: return
        if (!toc.isOpen || toc.contains(event.target)) return
        toc.close()
        Platform.runLater {
            val owner = focusOwner()
            if (!isDisposed() && (owner == null || owner === toc.list || owner.scene == null || !owner.isVisible)) {
                focusText()
            }
        }
    }

    /** Brings [heading] to the top of the source, and of the preview if it is shown alone (else the scroll sync does). */
    fun navigateTo(heading: Heading) {
        source.showLineAtTop(heading.line)
        val line = source.caretLine
        // The heading would be under it.
        if (mode.get() == PreviewMode.PREVIEW) closeFigure()
        if (mode.get() == PreviewMode.PREVIEW && isLoaded()) {
            engine.executeScript("sluide.scrollToLine($line)")
            jump = pageState()?.let { TocJump(line, it) }
        }
        focusText()
    }
}
