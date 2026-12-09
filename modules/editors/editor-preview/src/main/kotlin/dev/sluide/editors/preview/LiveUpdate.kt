package dev.sluide.editors.preview

/**
 * How a preview follows the editor's unsaved text while live preview is on ([Preview.liveUpdate], ADR 0209). The view
 * builds the page with [Preview.build] on the shared build thread for [MORPH], [SWAP] and [RELOAD] and applies it on
 * the FX thread; [LOAD] previews keep their own [Preview.load], called on the FX thread with the editor's text.
 */
enum class LiveUpdate {
    /** The new body is diffed into the shown page (JSON, YAML, XML, Markdown); a full load until P4 adds it. */
    MORPH,

    /** The body is replaced and the diagram drawn again (Mermaid files, Bicep); a full load until P4 adds it. */
    SWAP,

    /** The page built off the FX thread is loaded whole (`loadPage`). */
    RELOAD,

    /** The preview's own [Preview.load] with the editor's text: it is async or cheap already. */
    LOAD,
}

/**
 * A page built off the FX thread by [Preview.build]: the whole page [html] (for `loadPage`), its [body] content (for
 * an in-place update) and its [frame], a string that identifies everything but the body content (assets in order,
 * title, extra styles, body classes but `dark`, body attributes): two pages with equal frames differ only in their
 * body. A text that does not parse has a [problem], the parser's message: the view keeps its last valid page then, and
 * [html] is the parser's error page for a view that shows none yet.
 */
class BuiltPage(
    val html: String,
    val frame: String,
    val body: String,
    val problem: String? = null,
)

/**
 * What a preview's live update is expected to cost before one was measured: [baseMillis] plus [millisPer1000Chars]
 * for every 1000 characters of the text ([LiveBudget]). Measured on Linux with software rendering (ADR 0209).
 */
class LiveCost(
    val baseMillis: Double,
    val millisPer1000Chars: Double,
) {
    /** The expected update of a text of [length] characters, in milliseconds. */
    fun millis(length: Int): Double = baseMillis + millisPer1000Chars * length / 1000

    companion object {
        /** A diff into the shown page (JSON, YAML, XML); Markdown's grows faster, 0.6 ms per 1000 characters. */
        val MORPH = LiveCost(25.0, 0.3)

        /** A body swap with the diagram drawn again (Mermaid, Bicep). */
        val SWAP = LiveCost(55.0, 90.0)

        /** A full page load, also a preview's own [Preview.load]. */
        val RELOAD = LiveCost(20.0, 2.5)

        /** The estimate of [update]; save-only previews (null) cost as a full load. */
        fun of(update: LiveUpdate?): LiveCost =
            when (update) {
                LiveUpdate.MORPH -> MORPH
                LiveUpdate.SWAP -> SWAP
                LiveUpdate.RELOAD, LiveUpdate.LOAD, null -> RELOAD
            }
    }
}
