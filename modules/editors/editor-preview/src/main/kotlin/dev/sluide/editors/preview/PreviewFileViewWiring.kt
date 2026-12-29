package dev.sluide.editors.preview

import javafx.application.ColorScheme
import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.scene.input.MouseEvent

/** Connects the view's controls, the source, the web engine and the live updates; its `init` calls it. */
internal fun PreviewFileView.wire() {
    pane.top = toolbar.node
    // Below the whole view; the caret position is of the source, which Preview does not show.
    pane.bottom = source.statusLine
    noticeView.watch(webView)
    DoubleClickJump(webView, source, { preview.jumpsToSource }, ::pageIsCurrent, ::showPosition)
    PreviewTaskToggle(webView, source, { preview.togglesTasks }, preview::taskBox, ::pageIsCurrent, live::changed)
    if (toc != null) {
        // A press anywhere in the view, also in the web view, outside the table closes it.
        pane.addEventFilter(MouseEvent.MOUSE_PRESSED, tocLink::closeOnPress)
        source.caretLineProperty.subscribe { _ -> tocLink.refresh() }
        source.onTextChanged { tocLink.refresh() }
    }
    modes.selectedToggleProperty().subscribe { old, new ->
        // A mode is always selected: clicking the selected button keeps it.
        if (new == null) modes.selectToggle(old) else mode.set(new.userData as PreviewMode)
    }
    mode.subscribe { mode ->
        source.statusLineCaretShown.set(mode != PreviewMode.PREVIEW)
        modes.selectToggle(buttons.first { it.userData == mode })
        split.show(mode, source.node, previewPane)
        // The user showed a preview opened source-only for the first time: it renders from now on.
        if (start.release(mode)) render()
        scroll.sync()
        live.changed()
        figures.refresh()
    }
    source.onTextChanged { live.edited() }
    source.onShownLinesChanged { scroll.sync() }
    // Saved, reloaded, or the user kept the unsaved text over the file's new one, which then counts as saved.
    source.savedTextProperty.addListener { _, _, _ -> if (!disposed) render() }
    engine.loadWorker.stateProperty().subscribe { state ->
        if (state == Worker.State.SUCCEEDED) onLoaded()
        // A page that waits for a load the user cancelled (leaving the page) loads whole.
        if (state == Worker.State.CANCELLED) inPlace.loadEnded()
    }
    preview.onProblem(lastValid::reported)
    engine.locationProperty().subscribe { location ->
        if (!location.isNullOrEmpty() && !preview.isOwnPage(location, this.file)) navigatedAway(location)
    }
    pane
        .sceneProperty()
        .flatMap { it.preferences.colorSchemeProperty() }
        .orElse(ColorScheme.LIGHT)
        .subscribe { scheme ->
            dark = scheme == ColorScheme.DARK
            applyTheme()
        }
    preview.attach({ if (!disposed && !stopped) rerender() }) { host }
    // Whoever shows the view sets its host, and with it the root, right after creating it; loading the page
    // before would serve it with the wrong files.
    if (preview.usesRoot) Platform.runLater(::render) else render()
}
