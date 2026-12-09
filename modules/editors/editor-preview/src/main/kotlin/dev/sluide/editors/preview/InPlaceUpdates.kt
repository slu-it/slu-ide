package dev.sluide.editors.preview

import javafx.scene.web.WebEngine
import netscape.javascript.JSException
import netscape.javascript.JSObject

/** A [page] built from [text] that the view is to show; a live build's [measure] times its update. */
internal class ArrivedPage(
    val page: BuiltPage,
    val text: String,
    val measure: LiveMeasure?,
)

/**
 * How a view shows the pages it builds (ADR 0209): a [MORPH][LiveUpdate.MORPH] or [SWAP][LiveUpdate.SWAP] preview's
 * page is changed [in the page][inPage] (its body) while the shown page is [loaded][pageLoaded] and has the same frame,
 * and then [updated] has the view do its part; otherwise, also when the page could not take it, and for every other
 * preview, it is [loaded][load] whole. An in-place page that arrives while a whole load runs waits for that load to end
 * ([loadEnded]); a newer one takes its place. FX thread, FX-free.
 */
internal class InPlaceUpdates(
    private val mechanism: () -> LiveUpdate?,
    private val pageLoaded: () -> Boolean,
    private val load: (ArrivedPage) -> Unit,
    private val inPage: (LiveUpdate, String) -> Boolean,
    private val updated: (ArrivedPage) -> Unit,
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
            how == null -> {
                loadWhole(arrived)
            }

            // It waits unmeasured: its time would include the load's.
            loading -> {
                waiting = ArrivedPage(arrived.page, arrived.text, null)
            }

            pageLoaded() && arrived.page.frame == frame -> {
                if (inPage(how, arrived.page.body)) updated(arrived) else loadWhole(arrived)
            }

            else -> {
                loadWhole(arrived)
            }
        }
    }

    private fun loadWhole(arrived: ArrivedPage) {
        frame = arrived.page.frame
        loading = true
        load(arrived)
    }

    /**
     * The view's whole load ended, loaded or cancelled (a page loaded from a string does not fail): the page that waited
     * for it shows.
     */
    fun loadEnded() {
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

/**
 * Turns the page into one with the body content [body] [how] the preview updates (`sluide.morph`, `sluide.swap` of
 * `preview.js`); the body goes to the page as a Java argument, never as script text. Returns once the page is laid out,
 * true, or false if the page has no such function or it threw.
 */
internal fun WebEngine.updateInPlace(
    how: LiveUpdate,
    body: String,
): Boolean {
    // A page without it gives "undefined".
    val sluide = (executeScript("window") as JSObject).getMember("sluide") as? JSObject ?: return false
    try {
        sluide.call(if (how == LiveUpdate.SWAP) "swap" else "morph", body)
    } catch (_: JSException) {
        return false
    }
    return true
}
