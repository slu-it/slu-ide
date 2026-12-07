package dev.sluide.editors.preview

import dev.sluide.editors.core.FileDropTarget
import java.nio.file.Path

/**
 * The [FileDropTarget] of a [PreviewFileView]: hands the drag to the [source]'s target (which takes it only over the
 * visible text) where [accepts] the screen point, and takes nothing where it does not (the open table of contents
 * floats over the text), hiding the source's insertion caret then.
 */
internal class PreviewFileDrop(
    private val source: FileDropTarget,
    private val accepts: (screenX: Double, screenY: Double) -> Boolean,
) : FileDropTarget {
    override fun dragOver(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ): Boolean {
        if (accepts(screenX, screenY)) return source.dragOver(files, screenX, screenY)
        source.dragExit()
        return false
    }

    override fun dragExit() = source.dragExit()

    override fun drop(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ): Boolean {
        if (accepts(screenX, screenY)) return source.drop(files, screenX, screenY)
        source.dragExit()
        return false
    }
}
