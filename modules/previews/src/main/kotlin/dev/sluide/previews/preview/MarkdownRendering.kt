package dev.sluide.previews.preview

import org.jsoup.nodes.Element
import java.nio.file.Path

/**
 * Markdown rendered for the pages of other file types (a notebook's Markdown cells and Markdown outputs), as the
 * Markdown preview renders it; a Spring bean of the Markdown preview. Without one, such Markdown shows as its text.
 */
interface MarkdownRendering {
    /**
     * The session of one view, created with the view's preview (FX thread): [rerender] builds the view's page again
     * when a fence's drawing arrives, [runLater] goes back to the FX thread.
     */
    fun session(
        rerender: () -> Unit,
        runLater: (Runnable) -> Unit,
    ): MarkdownSession
}

/**
 * The Markdown of one view's pages. While a page is built, each piece of Markdown becomes its [body]; once the page is
 * whole, [insert] draws the fences into it and [assets] names what the page loads. [close] is called when the view is
 * disposed.
 */
interface MarkdownSession : AutoCloseable {
    /**
     * The sanitised HTML of [markdown] from a file in [folder] (relative images embedded from there), with the
     * placeholders of its drawn fences; their error lines are called [label] ("Cell 3, line").
     */
    fun body(
        markdown: String,
        folder: Path,
        label: String,
    ): String

    /** Replaces the fence placeholders of the whole [page] (sanitised) by drawings; returns lines for the user. */
    fun insert(page: Element): List<String>

    /** What the page last passed to [insert] loads: KaTeX if it has math, the assets of the fences it has. */
    fun assets(): List<PageAsset>
}
