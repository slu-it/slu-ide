package dev.sluide.fileexplorer

import java.nio.file.Path

/**
 * Where an entry drag goes while the pointer is outside the explorer's tree (ADR 0206), e.g. onto an editor; the points
 * are screen coordinates. The explorer owns the gesture and keeps its drag image; this only receives the pointer.
 */
interface ExplorerDragOutside {
    /**
     * FX thread. The pointer is outside the tree at the screen point while [files] are dragged; `true` = a target there
     * takes them.
     */
    fun over(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ): Boolean

    /** The pointer went back into the tree, or the drag ended without a drop outside (Escape, cancel, focus loss). */
    fun exit()

    /** Released outside the tree at the point; `true` = a target took them. */
    fun drop(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ): Boolean
}
