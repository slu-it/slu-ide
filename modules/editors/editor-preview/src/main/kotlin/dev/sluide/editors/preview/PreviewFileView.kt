package dev.sluide.editors.preview

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.core.CodeEditor
import dev.sluide.editors.core.CodeEditors
import dev.sluide.editors.core.DiskContent
import dev.sluide.editors.core.EditableFileView
import dev.sluide.editors.core.FileContent
import dev.sluide.editors.core.FileDropTarget
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.FocusWhenShown
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.TextDiff
import dev.sluide.textediting.CommentSyntax
import javafx.application.ColorScheme
import javafx.application.Platform
import javafx.beans.property.BooleanProperty
import javafx.beans.property.ObjectProperty
import javafx.beans.property.ReadOnlyBooleanProperty
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleObjectProperty
import javafx.concurrent.Worker
import javafx.scene.Node
import javafx.scene.control.ToggleGroup
import javafx.scene.input.MouseEvent
import javafx.scene.layout.BorderPane
import javafx.scene.layout.StackPane
import javafx.scene.web.WebView
import netscape.javascript.JSObject
import java.io.IOException
import java.nio.file.Path
import java.time.Duration

/**
 * [file] as highlighted, editable source ([CodeEditor]) and a rendered [preview] in a `WebView`, side by side or one
 * of them alone ([mode], chosen in a toolbar). The preview shows the saved text, or the editor's while [liveEnabled]
 * (ADR 0209, [LiveUpdates]): it follows the window's colour scheme and is rendered again when the file is saved or
 * changes on disk, and while live after a pause in typing. Editing and saving are the source's.
 *
 * If the [preview] [syncs scroll][Preview.syncsScroll], side by side the preview scrolls with the source: the source
 * line at the top of the source is brought to the top of the preview (`sluide.scrollToLine`, interpolating between
 * the blocks' `data-line`). After a reload the preview goes back to where it was: to the source's line side by side,
 * to its old scroll position otherwise.
 *
 * Clicked links never navigate the preview: anchors scroll within it, every other link goes to [host]
 * ([resolveLink]): web pages to the browser, files to Thoreau. Pages without our script (e.g. HTML files) do navigate:
 * a navigation away from the [own page][Preview.isOwnPage] within 2 seconds of a mouse press, key press or drop in
 * the preview is the user's, so its target goes to [host] and the page is shown again. Any other navigation (a meta
 * refresh, a script setting `location`), and the page loading itself again without such input, stops the preview
 * with a notice until the user shows the page again or the file changes, so a page can neither open things on its
 * own nor reload in a loop. A page that cannot be loaded (e.g. no server) stops with a notice too. Only the own page
 * gets the bridge ([PageBridge]).
 *
 * Pages that [offer scripts][Preview.offersScripts] run them only while [scripts] is on, after [confirmScripts]: such
 * a page's scripts can read the files of its [root] and send them to the web.
 *
 * Previews with [headings][Preview.outline] (Markdown) have a table of contents ([toc]): a toggle on the left of the
 * toolbar opens an overlay over the top left of the view that lists the headings, selects the section of the caret (of
 * the preview's top line while only the preview shows) and jumps to the chosen heading in the source and the preview.
 *
 * Every preview has [zoom] controls while the preview shows, kept when the page is rendered again. Images and diagrams
 * that [zoom][Preview.zooms] have them on the left of the toolbar, with Fit, and scale in the page ([PageZoom]);
 * every other preview zooms as a document ([WebViewZoomTarget], ADR 0083), with the controls before the mode toggles.
 * Side by side, a preview that [syncs its scroll][Preview.syncsScroll] lines up with the source's top line again after
 * a zoom.
 *
 * Previews that [fold][Preview.folds] have the [folds] buttons (Collapse All, Expand All) on the left of the toolbar
 * while the preview shows. If they also [copy their text formatted][Preview.copiesFormatted], the Copy Formatted button
 * follows them.
 *
 * A preview's own [actions][Preview.actions] are buttons before the mode toggles, also only while the preview shows.
 */
class PreviewFileView(
    file: Path,
    highlighter: SyntaxHighlighter,
    private val preview: Preview,
    comment: CommentSyntax = CommentSyntax.NONE,
    private val content: FileContent = DiskContent(file),
    liveFloor: Duration = Duration.ofSeconds(1),
    liveLimit: Duration = Duration.ofMillis(500),
) : EditableFileView {
    init {
        preview.requireCompatible()
    }

    /** The file shown; it changes when the file is [moved]. */
    private var file = file.toAbsolutePath().normalize()

    val source: CodeEditor = CodeEditors.open(file, highlighter, comment.line, comment.block, content)
    val webView = WebView().apply { isContextMenuEnabled = false }
    private val engine = webView.engine

    init {
        PreviewContextMenu(webView, preview.liveUpdate?.let { { liveEnabled } }) { offset ->
            source.previewMenuItems(offset, pageIsCurrent())
        }
    }

    val mode: ObjectProperty<PreviewMode> = SimpleObjectProperty(preview.defaultMode)

    private val scroll = PreviewScroll(engine, preview, mode::get, { source.topLine }) { isLoaded }

    private val live =
        LiveUpdates(
            preview,
            { mode.get() != PreviewMode.SOURCE },
            { source.text },
            { scripts.get() },
            ::render,
            liveFloor,
            liveLimit,
        )

    /**
     * Whether the preview follows the editor's unsaved text ([LivePreview], ADR 0209); the window's switch once a host
     * has it, else the view's own, off.
     */
    val liveEnabled: BooleanProperty get() = live.enabled

    /** Whether live updates got too slow for this file: the preview shows the saved text only. */
    val liveBlocked: ReadOnlyBooleanProperty get() = live.blocked

    /** The text of the shown page, once loaded or updated (a [LiveUpdate.LOAD] page's: given to it); null: none. */
    var shownText: String? = null
        private set

    /** The text of the page being loaded, [shownText] once loaded. */
    private var loadingText: String? = null

    /** Whether the shown page is the editor's text: its offsets and lines are the source's. */
    fun pageIsCurrent(): Boolean = shownText == source.text

    /** Whether the page's own scripts run, if the preview [offers that][Preview.offersScripts]. */
    val scripts: BooleanProperty = SimpleBooleanProperty(false)

    /** Asks whether to run the page's scripts after a warning; tests replace it, since it blocks. */
    var confirmScripts: () -> Boolean = { showScriptsWarning(root, file, pane.scene?.window) }

    private val noticeView = PreviewNotice { resume() }

    /** Shown over the preview when the page navigated on its own; see [stop]. */
    val notice get() = noticeView.label

    private val banner = LimitationBanner()

    private val lastValid = LastValidPage()

    /** The preview side: the web view, with [notice] over it when stopped, under the problem notice and the [banner]. */
    val previewPane =
        BorderPane(BorderPane(StackPane(webView, noticeView.node)).apply { top = lastValid.notice })
            .apply { top = banner }

    private val split = SplitView()
    private val modes = ToggleGroup()

    /** The table of contents, if the preview has [headings][Preview.outline]. */
    val toc: TableOfContents? =
        if (preview.hasOutline) {
            TableOfContents(
                headings = { preview.outline(source.text).orEmpty() },
                currentLine = { tocLink.currentLine() },
                navigate = { tocLink.navigateTo(it) },
                restoreFocus = ::focusText,
            )
        } else {
            null
        }

    private val tocLink =
        PreviewTocLink(
            source,
            engine,
            mode,
            { toc },
            { isLoaded },
            { disposed },
            { pane.scene?.focusOwner },
            { focusText() },
        )

    /** The Export button, if the preview [can be exported][Preview.exports] and the content may leave the view. */
    val export: ExportControls? =
        exportControlsFor(preview, content, { shownText ?: source.savedText }, { file }, { pane.scene?.window }) {
            host?.windowService(BackgroundTasks::class.java)
        }

    private val pane =
        BorderPane(if (toc != null) StackPane(split.node, toc.overlay) else split.node).apply {
            styleClass += "preview-view"
            stylesheets +=
                checkNotNull(
                    PreviewFileView::class.java.getResource("/dev/sluide/editors/preview/preview-view.css"),
                ).toExternalForm()
        }

    /** Shows the source's highlight (Read Aloud's) in the page, if the preview [can][Preview.mirrorsHighlights]. */
    private val highlights = PreviewHighlightMirror.attach(preview, source, webView, mode, ::pageIsCurrent)

    /** The zoom of the image or diagram in the page if the preview [zooms][Preview.zooms], else of the document. */
    val zoom =
        if (preview.zooms) {
            ZoomControls(PageZoom(engine) { isLoaded })
        } else {
            // The page reflows: side by side, it lines up with the source again.
            ZoomControls(WebViewZoomTarget(webView)) { scroll.sync() }
        }

    /** The Collapse All and Expand All buttons, if the preview [folds][Preview.folds]. */
    val folds: FoldControls? = if (preview.folds) FoldControls(engine) { isLoaded } else null

    /** The Copy Formatted button, if the preview [copies its text formatted][Preview.copiesFormatted]. */
    val copyFormatted =
        if (preview.copiesFormatted) {
            CopyFormattedControls(
                { preview.formatted(shownText ?: source.savedText) },
            )
        } else {
            null
        }

    /** Its [project folder][FileViewHost.projectFolder] gives the page its [root]. */
    override var host: FileViewHost? = null
        set(value) {
            val oldRoot = root
            field = value
            // Clicking a change marker of the source asks the host for the diff.
            source.host = value
            // A stopped preview renders with the new root when it resumes.
            if (preview.usesRoot && renderedText != null && !stopped && root != oldRoot) rerender()
            // After the rerender: a switch that renders at once has render() see the page asked for already.
            live.attach(value)
        }

    /** The folder whose files the page may use ([Preview.root]). */
    private val root: Path get() = preview.root(file, host?.projectFolder?.toAbsolutePath()?.normalize())

    /** Receives the page's link and node clicks, zoom and problems ([PageBridge]); the WebView holds it only weakly. */
    private val bridge =
        PageBridge(::openLink, { id -> host?.let { preview.openNode(id, it) } }, zoom::zoomed) { message ->
            // A problem still on its way from the page that a wipe or stop replaced shows nothing.
            if (!stopped) shownText = lastValid.keptInPage(message)
        }

    private var renderedText: String? = null
    private var dark = false

    /** Whether the preview stopped after the page navigated on its own ([stop]). */
    private var stopped = false

    /** Whether the view was [disposed][dispose]: it stays stopped for good. */
    private var disposed = false

    /** Whether the view was [wiped][wipe]: it shows nothing again, like a disposed one. */
    private var wiped = false

    /** Focuses the source or the preview once it is shown ([focus]). */
    private val pendingFocus = FocusWhenShown()

    /** Whether the view started a load that has not finished yet; a load it did not start is the page's own doing. */
    private var loading = false

    private val inPlace =
        InPlaceUpdates({ preview.liveUpdate }, { isLoaded }, ::loadWhole, engine::updateInPlace, ::updatedInPlace)

    private val toolbar =
        PreviewToolbar(
            preview,
            modes,
            mode,
            scripts,
            toc,
            export,
            zoom,
            folds,
            copyFormatted,
            webView,
            source.softWrapButton,
            live,
            source.toolbarItems,
        )
    private val buttons = toolbar.buttons

    /** The source's activity: what the window's code editor extensions add to it. */
    override val activity get() = source.activity

    override val readOnlyMarked get() = source.readOnlyMarked

    /**
     * The source's drop target ([CodeEditor.fileDrop], which takes drops only over the visible text); the preview side
     * takes none, nor does the open table of contents, which floats over the source.
     */
    override val fileDrop: FileDropTarget =
        PreviewFileDrop(source.fileDrop) { x, y -> toc?.leavesFree(x, y) ?: true }

    /** The buttons of the preview's [actions][Preview.actions], shown while the preview shows. */
    val actionButtons get() = toolbar.actionButtons

    init {
        pane.top = toolbar.node
        engine.isJavaScriptEnabled = !preview.offersScripts
        scripts.addListener { _, _, allowed ->
            // Also the toggle going back off after the warning was cancelled: nothing changed, nothing to render.
            if (!preview.offersScripts || engine.isJavaScriptEnabled == allowed) return@addListener
            if (allowed && !confirmScripts()) {
                Platform.runLater { scripts.set(false) }
                return@addListener
            }
            engine.isJavaScriptEnabled = allowed
            rerender()
        }
        noticeView.watch(webView)
        DoubleClickJump(webView, source, { preview.jumpsToSource }, ::pageIsCurrent, ::showPosition)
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
            modes.selectToggle(buttons.first { it.userData == mode })
            split.show(mode, source.node, previewPane)
            scroll.sync()
            live.changed()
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

    override val node: Node get() = pane

    override val dirty get() = source.dirty

    override fun save() {
        if (wiped) return
        source.save()
        reload()
    }

    override fun showChanges(diff: TextDiff?) = source.showChanges(diff)

    /** Focuses the source, or the preview while it is shown alone. */
    override fun focusText() = if (mode.get() == PreviewMode.PREVIEW) webView.requestFocus() else source.focusText()

    /**
     * Focuses the preview while it is shown alone, and a zooming one (a diagram) while it shows, so that the zoom keys
     * work at once; otherwise the source, also of a stopped zooming preview in Split. A stopped preview shown alone
     * does not take the focus.
     */
    override fun focus() {
        val mode = mode.get()
        if (mode == PreviewMode.PREVIEW || (mode == PreviewMode.SPLIT && preview.zooms && !stopped)) {
            pendingFocus.request(webView) {
                if (!disposed && !stopped && this.mode.get() != PreviewMode.SOURCE) webView.requestFocus()
            }
        } else {
            pendingFocus.request(source.node) { if (!disposed) source.focusText() }
        }
    }

    override fun reload() {
        if (disposed || wiped) return
        source.reload()
        if (stopped && source.savedText != renderedText) resume() else render()
    }

    /** Goes to the start of [line] of the source, as [showPosition] does. */
    override fun showLine(line: Int) = showPosition(line, 0)

    /**
     * Goes to [column] of [line] of the source, showing it beside the preview if the preview shows alone. The source
     * takes the focus, also once it is in the scene again, in place of a request still pending for the preview.
     */
    override fun showPosition(
        line: Int,
        column: Int,
    ) {
        if (mode.get() == PreviewMode.PREVIEW) mode.set(PreviewMode.SPLIT)
        source.showPosition(line, column)
        pendingFocus.request(source.node) { if (!disposed) source.focusText() }
    }

    /** Reads and saves the file at [to] from now on, keeping the source's text and unsaved changes, and renders it there. */
    override fun moved(to: Path): Boolean {
        // While the page is still the old file's own one; for HTML, it is not the new file's.
        scroll.remember()
        file = to.toAbsolutePath().normalize()
        source.moved(file)
        // The page depends on where the file is: relative links, and for HTML the address it is served at.
        if (!disposed && !stopped) rerender()
        return true
    }

    /** Stops the page for good: a disposed view never renders again, not even on [reload] or [resume]. */
    override fun dispose() {
        if (disposed) return
        disposed = true
        stopped = true
        pendingFocus.cancel()
        copyFormatted?.clear()
        toc?.close()
        highlights?.dispose()
        live.dispose()
        // Before the blank page cancels a running load: the page that waits for it never shows.
        inPlace.forget()
        engine.load("")
        source.dispose()
        preview.detach()
    }

    /**
     * Empties the source, the rendered text, the table of contents and the page, scrubs the parser caches of the FX and
     * the build thread, and stops the view for good like [dispose]; safe before it and twice.
     */
    override fun wipe() {
        wiped = true
        stopped = true
        pendingFocus.cancel()
        source.wipe()
        preview.wipe()
        live.pause()
        inPlace.forget()
        lastValid.blank()
        renderedText = null
        shownText = null
        loadingText = null
        tocLink.forgetJump()
        copyFormatted?.clear()
        toc?.clear()
        engine.load("")
        // For every view, not only confidential content: scrubbing more is harmless.
        scrubParserCaches()
        live.scrubBuildThread()
    }

    /**
     * Renders the text the preview is to show into it, unless it was asked for already: the editor's while the view
     * [follows][LiveUpdates.followed] it (within the budget), else the saved one. Previews that [build][Preview.build] their pages build it
     * off the FX thread; the others [load][Preview.load] it.
     */
    private fun render() {
        if (stopped) return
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

    private fun loadWhole(arrived: ArrivedPage) {
        showing(arrived.text)
        loading = true
        live.loading(arrived.measure)
        engine.loadPage(arrived.page.html)
    }

    /** The page was updated to [arrived] in place: does for it what [onLoaded] does for a load. */
    private fun updatedInPlace(arrived: ArrivedPage) {
        showing(arrived.text)
        lastValid.updating(shownText)
        shownText = arrived.text
        live.updated(arrived.measure)
        if (preview.zooms) engine.executeScript("sluide.applyZoom()")
        scroll.sync()
        highlights?.loaded()
    }

    /** The page of [text] is about to replace the shown one; it is [shownText] once loaded ([onLoaded]) or updated. */
    private fun showing(text: String) {
        loadingText = text
        banner.update(preview.limitation(text))
        tocLink.forgetJump()
        copyFormatted?.clear()
        scroll.remember()
    }

    /** Renders the preview again even though the text did not change. */
    private fun rerender() {
        renderedText = null
        render()
    }

    /** Whether the preview shows its own page, completely loaded; a stopped one shows a blank page. */
    private val isLoaded
        get() =
            !stopped && engine.loadWorker.state == Worker.State.SUCCEEDED && preview.isOwnPage(engine.location, file)

    /**
     * The preview left its page. Right after the user's input (e.g. a link clicked in an HTML file) the target opens
     * elsewhere and the page comes back; otherwise the page navigated on its own and the preview [stops][stop].
     */
    private fun navigatedAway(location: String) {
        if (stopped) return
        if (noticeView.isUserInput()) {
            openLink(location)
            Platform.runLater(::rerender)
        } else {
            stop("The page tried to go to $location on its own. It is not shown, so that it cannot keep doing so.")
        }
    }

    /** Shows a blank preview with a notice saying [why], until [resume]. */
    private fun stop(why: String) {
        stopped = true
        live.pause()
        inPlace.forget()
        shownText = null
        lastValid.blank()
        preview.themed(dark, null)
        noticeView.show(why)
        Platform.runLater { engine.loadContent("") }
    }

    private fun resume() {
        if (disposed || wiped) return
        stopped = false
        noticeView.hide()
        rerender()
    }

    private fun onLoaded() {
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
        if (preview.hasOwnScript) (engine.executeScript("window") as JSObject).setMember("sluideBridge", bridge)
        zoom.applyTo()
        applyTheme()
        scroll.restore()
        highlights?.loaded()
        inPlace.loadEnded()
    }

    private fun applyTheme() {
        val page = engine.takeIf { isLoaded && preview.hasOwnScript }
        page?.executeScript("sluide.setDark($dark)")
        preview.themed(dark, page)
    }

    /** Opens what [href] leads to (see [resolveLink]) through the [host]. */
    private fun openLink(href: String) {
        host?.open(preview.linkTarget(href, file))
    }
}
