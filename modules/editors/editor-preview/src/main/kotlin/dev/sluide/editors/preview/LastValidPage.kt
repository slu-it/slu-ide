package dev.sluide.editors.preview

/**
 * What a view does with the page of a text that does not parse (ADR 0209): while a valid page shows, that page stays
 * ([keeps]) and the [notice] above it says "Showing the last valid text — <message>"; otherwise the problem page (the
 * parser's error page) loads without it. A valid page hides the notice. FX thread.
 */
internal class LastValidPage {
    /** The notice; not focusable. */
    val notice = LimitationBanner("preview-problem")

    /** Whether the page shown was built from a text that parses. */
    private var validShown = false

    /** Whether [page] is not to be loaded, as it has a problem and a valid page shows; shows or hides the notice. */
    fun keeps(page: BuiltPage): Boolean {
        if (page.problem != null && validShown) {
            notice.update(noticeOf(page.problem))
            return true
        }
        notice.update(null)
        validShown = page.problem == null
        return false
    }

    /** A preview that loads by itself kept its page for a text with the problem [message], or (null) has none. */
    fun reported(message: String?) = notice.update(message?.let(::noticeOf))

    /** The view shows a blank page (stopped or wiped): no valid page to keep, no notice with the parser's message. */
    fun blank() {
        validShown = false
        notice.update(null)
    }

    private fun noticeOf(problem: String) = "Showing the last valid text — $problem"
}
