package dev.sluide.editors.core.code

import dev.sluide.editors.core.FileDropTarget
import javafx.scene.Node
import org.fxmisc.richtext.Caret
import org.fxmisc.richtext.CaretNode
import org.fxmisc.richtext.CodeArea
import java.nio.file.Path

private val log = System.getLogger(FileDrop::class.java.name)

/**
 * The [FileDropTarget] of a code view's [area]: takes drops while a handler is added ([add]) and the area is editable.
 * A point maps to the insertion offset nearest it; while a drag is over the text, an extra caret (a [CaretNode] in the
 * caret's colour, not blinking) shows that offset without moving the area's caret or selection. FX thread.
 */
internal class FileDrop(
    private val area: CodeArea,
) : FileDropTarget {
    private val handlers =
        Handlers<(List<Path>, Int) -> Boolean> { _, e ->
            log.log(System.Logger.Level.ERROR, "A file drop handler of a code editor failed", e)
        }

    /** The insertion caret while a drag is over the text. */
    private var caret: CaretNode? = null

    /** Adds [handler] after the others; closing the handle removes it. */
    fun add(handler: (files: List<Path>, offset: Int) -> Boolean): AutoCloseable = handlers.add(handler)

    override fun dragOver(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ): Boolean {
        val offset = offsetAt(screenX, screenY)
        if (offset == null) {
            dragExit()
            return false
        }
        val shown = caret ?: insertionCaret().also { caret = it }
        shown.moveTo(offset)
        return true
    }

    override fun dragExit() {
        val shown = caret ?: return
        caret = null
        // Also disposes it (GenericStyledArea.removeCaret calls CaretNode.dispose).
        area.removeCaret(shown)
    }

    override fun drop(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ): Boolean {
        dragExit()
        val offset = offsetAt(screenX, screenY) ?: return false
        if (!handlers.handledBy { it(files, offset) }) return false
        area.requestFocus()
        return true
    }

    /**
     * The insertion offset nearest the point while drops are taken and the point is over the shown text, else `null`.
     */
    private fun offsetAt(
        screenX: Double,
        screenY: Double,
    ): Int? {
        if (handlers.isEmpty || !area.isEditable) return null
        if (generateSequence<Node>(area) { it.parent }.any { !it.isVisible }) return null
        val local = area.screenToLocal(screenX, screenY) ?: return null
        if (!area.layoutBounds.contains(local)) return null
        return area.hit(local.x, local.y).insertionIndex
    }

    private fun insertionCaret(): CaretNode =
        CaretNode("drop-caret", area).apply {
            styleClass += "drop-caret"
            // Inline: RichTextFX's stylesheet sets the blink rate of every caret, over a value set in code.
            style = "-rtfx-blink-rate: 0ms;"
            showCaret = Caret.CaretVisibility.ON
            area.addCaret(this)
        }
}
