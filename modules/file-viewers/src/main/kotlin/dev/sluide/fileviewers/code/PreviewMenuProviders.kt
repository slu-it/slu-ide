package dev.sluide.fileviewers.code

import dev.sluide.fileviewers.EditorMenuTarget
import javafx.scene.control.MenuItem

/**
 * The providers of the items for a place in the rendered view of an editor's text (a preview), in the order added;
 * a provider goes when its handle is closed. FX thread.
 */
internal class PreviewMenuProviders {
    private class Entry(
        val items: (EditorMenuTarget) -> List<MenuItem>,
    )

    private val providers = mutableListOf<Entry>()

    /** Adds [items]; closing the handle removes it (closing twice is harmless). */
    fun add(items: (EditorMenuTarget) -> List<MenuItem>): AutoCloseable {
        val entry = Entry(items)
        providers += entry
        return AutoCloseable { providers.removeAll { it === entry } }
    }

    /** The items of every provider for [target], in the order the providers were added. */
    fun itemsFor(target: EditorMenuTarget): List<MenuItem> = providers.toList().flatMap { it.items(target) }
}
