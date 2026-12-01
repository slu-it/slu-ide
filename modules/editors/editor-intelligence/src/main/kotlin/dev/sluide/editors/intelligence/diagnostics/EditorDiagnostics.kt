package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.core.ExtensibleCodeEditor

/** Who shows an editor's diagnostics now: a language server's ([DiagnosticsFeature]) or a source's. FX thread. */
internal fun interface DiagnosticsOwner {
    /** The diagnostics shown now, placed in the editor's current text. */
    fun diagnostics(): List<PlacedDiagnostic>
}

/**
 * The diagnostics of each editor for the features that act on them rather than show them (ADR 0196): Next/Previous
 * Problem (the quick fixes of a source's diagnostics take their runner directly). Per editor its current
 * [DiagnosticsOwner] and the hover that opens at an offset as F1 does at the caret. Each is set by whoever attaches it
 * and removed when its handle closes (detach, rename, editor disposed, window closed); nothing else removes it, as each
 * holds its editor. FX thread.
 */
internal object EditorDiagnostics {
    private val owners = HashMap<ExtensibleCodeEditor, DiagnosticsOwner>()
    private val hovers = HashMap<ExtensibleCodeEditor, (Int) -> Boolean>()

    /** The owner of [editor]'s diagnostics now, `null` while neither a language server's nor a source's show. */
    fun ownerOf(editor: ExtensibleCodeEditor): DiagnosticsOwner? = owners[editor]

    /** Opens [editor]'s hover at [offset] as F1 does at the caret; `false` without a hover or providers. */
    fun showHoverAt(
        editor: ExtensibleCodeEditor,
        offset: Int,
    ): Boolean = hovers[editor]?.invoke(offset) ?: false

    /** Makes [owner] the owner of [editor]'s diagnostics until the handle is closed (unless another took over). */
    fun own(
        editor: ExtensibleCodeEditor,
        owner: DiagnosticsOwner,
    ): AutoCloseable {
        owners[editor] = owner
        return AutoCloseable { owners.remove(editor, owner) }
    }

    /** Makes [showAt] (an offset; whether it asks) [editor]'s hover until the handle is closed (unless replaced). */
    fun hover(
        editor: ExtensibleCodeEditor,
        showAt: (Int) -> Boolean,
    ): AutoCloseable {
        hovers[editor] = showAt
        return AutoCloseable { hovers.remove(editor, showAt) }
    }
}
