package dev.sluide.editors.preview

/** A [page] built from [text] that the view is to show; a live build's [measure] times its update. */
internal class ArrivedPage(
    val page: BuiltPage,
    val text: String,
    val measure: LiveMeasure?,
)

/**
 * How a view shows the pages it builds (ADR 0209): a [MORPH][LiveUpdate.MORPH] or [SWAP][LiveUpdate.SWAP] preview's
 * page is [updated][update] in place while the shown page is [loaded][pageLoaded] and has the same frame; otherwise,
 * and for every other preview, it is [loaded][load] whole. An in-place page that arrives while a whole load runs waits
 * for that load ([loaded]); a newer one takes its place. FX thread, FX-free.
 */
internal class InPlaceUpdates(
    private val mechanism: () -> LiveUpdate?,
    private val pageLoaded: () -> Boolean,
    private val load: (ArrivedPage) -> Unit,
    private val update: (LiveUpdate, ArrivedPage) -> Unit,
) {
    /** The frame of the page loaded whole last; null: none, or the view showed a blank page since. */
    private var frame: String? = null

    /** Whether a whole load runs that an in-place page has to wait for. */
    private var loading = false

    /** The newest in-place page that waits for the running load. */
    private var waiting: ArrivedPage? = null

    /** Shows [arrived]: in place, whole, or after the running load. */
    fun apply(arrived: ArrivedPage) {
        val how = mechanism().takeIf { it == LiveUpdate.MORPH || it == LiveUpdate.SWAP }
        when {
            how == null -> loadWhole(arrived)

            // It waits unmeasured: its time would include the load's.
            loading -> waiting = ArrivedPage(arrived.page, arrived.text, null)

            pageLoaded() && arrived.page.frame == frame -> update(how, arrived)

            else -> loadWhole(arrived)
        }
    }

    private fun loadWhole(arrived: ArrivedPage) {
        frame = arrived.page.frame
        loading = true
        load(arrived)
    }

    /** The view's whole load finished: the page that waited for it shows. */
    fun loaded() {
        loading = false
        val next = waiting ?: return
        waiting = null
        apply(next)
    }

    /** The view shows a blank page (stopped): nothing waits, and the next page loads whole. */
    fun forget() {
        frame = null
        loading = false
        waiting = null
    }
}
