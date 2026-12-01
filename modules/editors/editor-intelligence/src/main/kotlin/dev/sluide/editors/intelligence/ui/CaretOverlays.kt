package dev.sluide.editors.intelligence.ui

import dev.sluide.editors.core.ExtensibleCodeEditor
import java.util.IdentityHashMap

/** One overlay of an editor in [CaretOverlays]: call [shown] when it shows, close it when it is gone for good. */
internal class CaretOverlay(
    private val editor: ExtensibleCodeEditor,
    internal val isShowing: () -> Boolean,
    internal val hide: () -> Unit,
) : AutoCloseable {
    /** Whether another overlay of the editor shows. */
    fun othersShowing(): Boolean = CaretOverlays.anyOtherShowing(editor, this)

    /** Tells the editor's other overlays to hide. */
    fun shown() = CaretOverlays.hideOthers(editor, this)

    override fun close() = CaretOverlays.remove(editor, this)
}

/**
 * The caret overlays of each editor that replace each other (ADR 0196): the hover popup, the quick-fix lists and the
 * caret notes. Each registers whether it shows and a function that hides it; showing one hides the others of the same
 * editor, and a hover opened by the mouse's rest does not show while another shows ([CaretOverlay.othersShowing]).
 * Entries are removed when their handle closes, so nothing outlives its editor's features. FX thread.
 */
internal object CaretOverlays {
    private val overlays = IdentityHashMap<ExtensibleCodeEditor, MutableList<CaretOverlay>>()

    /** How many editors have overlays registered, for tests: none once all handles are closed. */
    internal val editorCount: Int get() = overlays.size

    /** Registers an overlay of [editor] that [hide] hides and [isShowing] tells shows, until the handle is closed. */
    fun register(
        editor: ExtensibleCodeEditor,
        isShowing: () -> Boolean = { false },
        hide: () -> Unit,
    ): CaretOverlay = CaretOverlay(editor, isShowing, hide).also { overlays.getOrPut(editor) { mutableListOf() } += it }

    internal fun hideOthers(
        editor: ExtensibleCodeEditor,
        shown: CaretOverlay,
    ) {
        overlays[editor]?.filter { it !== shown }?.forEach { it.hide() }
    }

    internal fun anyOtherShowing(
        editor: ExtensibleCodeEditor,
        asking: CaretOverlay,
    ): Boolean = overlays[editor]?.any { it !== asking && it.isShowing() } ?: false

    internal fun remove(
        editor: ExtensibleCodeEditor,
        overlay: CaretOverlay,
    ) {
        val list = overlays[editor] ?: return
        list -= overlay
        if (list.isEmpty()) overlays.remove(editor)
    }
}
