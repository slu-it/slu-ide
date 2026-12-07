package dev.sluide.fileexplorer.tree

import dev.sluide.fileexplorer.ExplorerDragOutside
import java.nio.file.Path

/**
 * What [TreeDragAndDrop] tells the [ExplorerDragOutside] while the pointer is outside the tree: `over` for each move,
 * `exit` once when the pointer came back or the drag was cancelled (only if `over` was called since the last exit), and
 * `drop` for a release outside.
 */
internal class OutsideDrag(
    private val target: () -> ExplorerDragOutside?,
) {
    /** Whether `over` was called since the last `exit` or `drop`. */
    private var entered = false

    fun over(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ) {
        val outside = target() ?: return
        entered = true
        outside.over(files, screenX, screenY)
    }

    /** The pointer is inside the tree again, or the drag was cancelled. */
    fun exit() {
        if (!entered) return
        entered = false
        target()?.exit()
    }

    fun drop(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ) {
        entered = false
        target()?.drop(files, screenX, screenY)
    }
}
