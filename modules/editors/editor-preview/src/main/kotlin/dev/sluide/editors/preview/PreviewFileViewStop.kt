package dev.sluide.editors.preview

import javafx.application.Platform

/** Shows a blank preview with a notice saying [why], until [resume]. */
internal fun PreviewFileView.stop(why: String) {
    stopped = true
    figures.close()
    live.pause()
    inPlace.forget()
    shownText = null
    lastValid.blank()
    preview.themed(dark, null)
    noticeView.show(why)
    Platform.runLater { engine.loadContent("") }
}

internal fun PreviewFileView.resume() {
    if (disposed || wiped) return
    stopped = false
    noticeView.hide()
    rerender()
}

/**
 * The preview left its page. Right after the user's input (e.g. a link clicked in an HTML file) the target opens
 * elsewhere and the page comes back; otherwise the page navigated on its own and the preview [stops][stop].
 */
internal fun PreviewFileView.navigatedAway(location: String) {
    if (stopped) return
    if (noticeView.isUserInput()) {
        openLink(location)
        Platform.runLater(::rerender)
    } else {
        stop("The page tried to go to $location on its own. It is not shown, so that it cannot keep doing so.")
    }
}

/** Opens what [href] leads to (see [resolveLink]) through the [host]. */
internal fun PreviewFileView.openLink(href: String) {
    host?.open(preview.linkTarget(href, file))
}
