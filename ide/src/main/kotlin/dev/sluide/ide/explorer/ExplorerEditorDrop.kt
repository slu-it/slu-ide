package dev.sluide.ide.explorer

import dev.sluide.editors.core.FileDropTarget
import dev.sluide.editors.core.FileView
import dev.sluide.fileexplorer.ExplorerDragOutside
import javafx.scene.Node
import javafx.stage.PopupWindow
import javafx.stage.Stage
import javafx.stage.Window
import java.nio.file.Path

/** A view of the editor area as the drag routing sees it: where it lies on the screen and what it takes. */
internal interface DropSurface {
    /** The view's drop target, `null` if it takes no drops. */
    val fileDrop: FileDropTarget?

    /** Whether the screen point lies within the view's node. */
    fun contains(
        screenX: Double,
        screenY: Double,
    ): Boolean
}

/**
 * Routes an explorer drag that left the tree (ADR 0206) to the editor area: the first of the shown [surfaces] that
 * contains the pointer and has a [DropSurface.fileDrop] is the one target; when it changes, the old one gets
 * `dragExit` first, so exactly one target shows a drop caret. The drop goes to the target under the point only.
 */
internal class ExplorerEditorDrop(
    private val surfaces: () -> List<DropSurface>,
    /** Whether another window of ours lies over the screen point: then no editor takes the drag. */
    private val covered: (screenX: Double, screenY: Double) -> Boolean,
) : ExplorerDragOutside {
    /** The target that last took the pointer and has not been exited. */
    private var current: FileDropTarget? = null

    private fun targetAt(
        screenX: Double,
        screenY: Double,
    ): FileDropTarget? =
        if (covered(screenX, screenY)) {
            null
        } else {
            surfaces().firstOrNull { it.fileDrop != null && it.contains(screenX, screenY) }?.fileDrop
        }

    /** Makes [target] the current one, after the old one exited if it is another. */
    private fun switchTo(target: FileDropTarget?) {
        if (target === current) return
        current?.dragExit()
        current = target
    }

    override fun over(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ): Boolean {
        val target = targetAt(screenX, screenY)
        switchTo(target)
        return target?.dragOver(files, screenX, screenY) ?: false
    }

    override fun exit() = switchTo(null)

    override fun drop(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ): Boolean {
        val target = targetAt(screenX, screenY)
        switchTo(target)
        current = null
        return target?.drop(files, screenX, screenY) ?: false
    }
}

/**
 * The [view] as a [DropSurface]: the part of its node's bounds on the screen that is not cut off by the clip of an
 * ancestor (a side of a split editor area draws a view wider than itself only up to its own edge); a node that is not
 * in a scene contains nothing.
 */
internal class ViewSurface(
    private val view: FileView,
) : DropSurface {
    override val fileDrop: FileDropTarget? get() = view.fileDrop

    override fun contains(
        screenX: Double,
        screenY: Double,
    ): Boolean {
        val node = view.node
        if (node.localToScreen(node.boundsInLocal)?.contains(screenX, screenY) != true) return false
        return generateSequence<Node>(node) { it.parent }.all { ancestor ->
            val clip = ancestor.clip ?: return@all true
            ancestor.localToScreen(clip.localToParent(clip.boundsInLocal))?.contains(screenX, screenY) == true
        }
    }
}

/**
 * Whether a window of ours (`Window.getWindows()` lists the showing ones) lies above [main] over the screen point: a
 * window [main] owns (a dialog, a popup) or an always-on-top one. During a drag the explorer has the focus, so [main]
 * is in front of its unowned siblings (another project's window, the review window), which JavaFX gives no stacking
 * order: they may lie behind it or be minimized and do not count. The drag image of the explorer does not count
 * either. Windows of other applications cannot be seen from JavaFX, so a drop over one of them that lies over the
 * editor still reaches the editor (a known limit, ADR 0206).
 */
internal fun coveredByOtherWindow(
    main: Window?,
    screenX: Double,
    screenY: Double,
): Boolean =
    Window.getWindows().any { window ->
        window !== main &&
            (window as? Stage)?.isIconified != true &&
            !isDragImage(window) &&
            isAbove(window, main) &&
            screenX >= window.x &&
            screenX < window.x + window.width &&
            screenY >= window.y &&
            screenY < window.y + window.height
    }

/** Whether [window] can lie above [main]: owned by it, directly or through other windows, or always on top. */
private fun isAbove(
    window: Window,
    main: Window?,
): Boolean =
    (window as? Stage)?.isAlwaysOnTop == true ||
        generateSequence(window) { ownerOf(it) }.drop(1).any { it === main }

private fun ownerOf(window: Window): Window? =
    when (window) {
        is Stage -> window.owner
        is PopupWindow -> window.ownerWindow
        else -> null
    }

// The drag image is owned by the main window, so the owner rule would count it; it lies 12 px off the pointer and so
// never contains the point in practice, but it is no window that covers the editor.
private fun isDragImage(window: Window) =
    window is PopupWindow && window.scene?.root?.lookup(".explorer-drag-image") != null
