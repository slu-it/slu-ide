package dev.sluide.editors.preview

import netscape.javascript.JSObject
import java.io.IOException

/**
 * Renders the text the preview is to show into it, unless it was asked for already: the editor's while the view
 * [follows][LiveUpdates.followed] it (within the budget), else the saved one. Previews that [build][Preview.build] their pages build it
 * off the FX thread; the others [load][Preview.load] it. Nothing while the view is [held][PreviewStart.held].
 */
internal fun PreviewFileView.render() {
    if (stopped || start.held) return
    val followed = live.followed()
    val text = followed ?: source.savedText
    if (text == renderedText) return
    renderedText = text
    val update = preview.liveUpdate
    if (update == null || update == LiveUpdate.LOAD) {
        showing(text)
        // Its page may come long after (PlantUML's): the text given is the best guess of what shows.
        shownText = text
        try {
            loading = true
            preview.load(engine, file, text, dark, root)
        } catch (e: IOException) {
            stop("The preview could not be shown: ${e.message}")
        }
    } else {
        live.build(text, file, dark, root, engine, followed != null, { page, measure ->
            if (!lastValid.keeps(page)) inPlace.apply(ArrivedPage(page, text, measure))
        }) { e -> stop("The preview could not be shown: ${e.message}") }
    }
}

internal fun PreviewFileView.loadWhole(arrived: ArrivedPage) {
    showing(arrived.text)
    loading = true
    live.loading(arrived.measure)
    engine.loadPage(arrived.page.html)
}

/** The page was updated to [arrived] in place: does for it what [onLoaded] does for a load. */
internal fun PreviewFileView.updatedInPlace(arrived: ArrivedPage) {
    showing(arrived.text)
    lastValid.updating(shownText)
    shownText = arrived.text
    live.updated(arrived.measure)
    if (preview.zooms) engine.executeScript("sluide.applyZoom()")
    scroll.sync()
    highlights?.loaded()
    figures.refresh()
}

/** The page of [text] is about to replace the shown one; it is [shownText] once loaded ([onLoaded]) or updated. */
internal fun PreviewFileView.showing(text: String) {
    loadingText = text
    banner.update(preview.limitation(text))
    tocLink.forgetJump()
    copyFormatted?.clear()
    scroll.remember()
}

/** Renders the preview again even though the text did not change. */
internal fun PreviewFileView.rerender() {
    renderedText = null
    render()
}

internal fun PreviewFileView.onLoaded() {
    if (stopped) return
    if (!isLoaded) {
        // Not our page (see navigatedAway): show ours again.
        rerender()
        return
    }
    val started = loading
    loading = false
    // Only the view's own loads; a page loaded from a string never loads itself again, so this is a safeguard.
    if (started) shownText = loadingText
    if (started) live.loaded()
    if (!started && !noticeView.isUserInput()) {
        // The page loaded itself again (a meta refresh, `location.reload()`), and would keep doing so.
        stop("The page tried to reload itself. It is not shown, so that it cannot keep doing so.")
        return
    }
    if (preview.hasOwnScript) {
        (engine.executeScript("window") as JSObject).setMember("sluideBridge", bridge)
        // Kept by updates in place, which keep the body's classes.
        if (preview.togglesTasks) engine.executeScript("document.body.classList.add('task-boxes')")
    }
    zoom.applyTo()
    applyTheme()
    scroll.restore()
    highlights?.loaded()
    inPlace.loadEnded()
}

internal fun PreviewFileView.applyTheme() {
    val page = engine.takeIf { isLoaded && preview.hasOwnScript }
    page?.executeScript("sluide.setDark($dark)")
    preview.themed(dark, page)
    // Also after every load.
    figures.refresh()
}
