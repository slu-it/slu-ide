package dev.sluide.editors.core.code

import javafx.scene.control.MenuItem

/**
 * The providers of the items for a place in the rendered view of an editor's text (a preview), in the order added;
 * a provider goes when its handle is closed. FX thread.
 */
internal class PreviewMenuProviders {
    private class Entry(
        val items: (Int, Boolean) -> List<MenuItem>,
    )

    private val providers = mutableListOf<Entry>()

    /** Adds [items]; closing the handle removes it (closing twice is harmless). */
    fun add(items: (offset: Int, current: Boolean) -> List<MenuItem>): AutoCloseable {
        val entry = Entry(items)
        providers += entry
        return AutoCloseable { providers.removeAll { it === entry } }
    }

    /**
     * The items of every provider for the node at [offset] of the page's text ([current]: it is the editor's), in the
     * order the providers were added.
     */
    fun itemsFor(
        offset: Int,
        current: Boolean,
    ): List<MenuItem> = providers.toList().flatMap { it.items(offset, current) }
}
