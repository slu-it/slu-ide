package dev.sluide.editors.preview

import dev.sluide.editors.core.FocusWhenShown
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.core.cutAtWidth
import dev.sluide.editors.core.fixedWidth
import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.Tooltip
import javafx.scene.input.DragEvent
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseEvent
import javafx.scene.layout.BorderPane
import javafx.scene.paint.Color
import javafx.scene.web.WebView
import netscape.javascript.JSObject
import org.jsoup.nodes.Element
import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignC

/** What the view says while it shows the last version of a figure of this [kind] that the document no longer draws. */
internal fun keptMessage(kind: FigureKind): String =
    when (kind) {
        FigureKind.DRAWING -> "Does not parse, showing the last drawing"

        FigureKind.BITMAP -> "Not found, showing the last image"

        // An image of the document's or a diagram that its owner draws as one (PlantUML): the page does not tell.
        FigureKind.SVG_IMAGE -> "Showing the last version"
    }

/**
 * One figure of a preview, maximized (ADR 0219): a bar over a web view of its own that shows it fitted, at a scale or
 * panned (`figure-view.js`), in the colours of the figure's document ([FigureContent.dark]). It knows no document: who
 * opens it gives it the figure ([show]) and its [place], [steps][step] to another by -1 or 1 and [closes][onClose] it.
 * A link in a drawing goes to [openLink], as does one or a file dropped onto the page; without [copies] there is no Copy
 * Image.
 *
 * Its keys work in the bar and on the page: Escape closes, Left and Right step, Shortcut+C copies; those of
 * [ZoomControls] zoom.
 *
 * Everything runs on the FX thread.
 */
internal class FigureView(
    dark: Boolean,
    copies: Boolean,
    private val openLink: (String) -> Unit,
    private val step: (Int) -> Unit,
    private val onClose: () -> Unit,
) {
    val webView =
        WebView().apply {
            isContextMenuEnabled = false
            // Until the page paints its own. Not quite opaque, so that JavaFX paints the whole page when it scrolls. Else
            // it moves what is painted and adds what comes into view, but leaves out a corner when the figure goes down
            // and sideways at once.
            pageFill = figureBackground(dark).let { Color.rgb(it.red, it.green, it.blue, ALMOST_OPAQUE) }
        }
    private val engine = webView.engine

    private val focus = FocusWhenShown()

    /** Whether the page is there to show figures. */
    private var loaded = false

    /** Whether the page is gone for good: the view was [closed][close], or something in a drawing sent it elsewhere. */
    private var gone = false

    val zoom = ZoomControls(PageZoom(engine) { loaded })

    /** The figure shown, or about to be: the last one given to [show]. */
    var content: FigureContent? = null
        private set

    /** The figure the page showed when last asked ([shown]). */
    private var lastShown: FigureContent? = null

    /** Copy Image, unless the content must not leave the view. */
    val copy = if (copies) FigureCopyControls(::shown) else null

    val previousButton = button(MaterialDesignC.CHEVRON_LEFT, "Previous (Left)") { step(-1) }
    val nextButton = button(MaterialDesignC.CHEVRON_RIGHT, "Next (Right)") { step(1) }
    val closeButton = button(MaterialDesignC.CLOSE, "Close (Escape)", onClose)

    val counter =
        Label().apply {
            alignment = Pos.CENTER
            // One width for every place, so that the buttons beside it stay where they are.
            fixedWidth("888 / 888")
        }

    /** Says that what shows is the last version of a figure the document no longer draws ([kept]). */
    val message =
        Label().apply {
            styleClass += "figure-view-message"
            val messages = FigureKind.entries.map(::keptMessage)
            cutAtWidth(messages.first(), *messages.drop(1).toTypedArray())
            visibleProperty().bind(textProperty().isNotEmpty)
            managedProperty().bind(visibleProperty())
        }

    private val steps = ToolbarGroup(listOf(previousButton, counter, nextButton))

    private val bar =
        WrappingToolbar().apply {
            styleClass += "preview-toolbar"
            leading.setAll(
                listOfNotNull(ToolbarGroup(listOf(zoom.node)), copy?.let { ToolbarGroup(listOf(it.node)) }, message),
            )
            trailing.setAll(steps, ToolbarGroup(listOf(closeButton)))
        }

    val node: Node =
        BorderPane(webView).apply {
            top = bar
            // Opening it must not widen the preview's side of the split pane.
            minWidth = 0.0
        }

    /** Receives the page's link clicks and its zoom; the web view holds it only weakly. */
    private val bridge =
        PageBridge(
            openLink = openLink,
            nodeClicked = {},
            zoomChanged = zoom::zoomed,
            problemFound = {},
            figureClicked = {},
            figuresUpdated = {},
        )

    /** Whether the pointer was pressed here, other than by the rest of a double-click that opened the view. */
    private var pressed = false

    /** Whether what shows is only the last version of its figure: the bar says so ([keptMessage]) until it is not. */
    var kept = false
        set(value) {
            field = value
            message.text =
                content
                    ?.kind
                    ?.takeIf { value }
                    ?.let(::keptMessage)
                    .orEmpty()
        }

    init {
        zoom.install(webView)
        node.addEventFilter(KeyEvent.KEY_PRESSED, ::onKey)
        node.addEventFilter(MouseEvent.ANY, ::skipOpeningClick)
        webView.addEventFilter(DragEvent.DRAG_DROPPED, ::onDrop)
        place(1, 1)
        engine.loadWorker.stateProperty().subscribe { state ->
            if (state == Worker.State.SUCCEEDED && !gone) {
                loaded = true
                (engine.executeScript("window") as JSObject).setMember("sluideBridge", bridge)
                content?.let { show(it) }
            }
        }
        engine.locationProperty().subscribe { location ->
            if (!gone && !isPageFromString(location)) {
                leave()
                // Not while the page navigates.
                Platform.runLater(onClose)
            }
        }
        engine.loadPage(PreviewPage.render(FRAME, dark, ASSETS))
    }

    /**
     * Shows [figure] in place of the shown one once it is loaded: fitted, or if [keepZoom] at the zoom and where the
     * page is scrolled to now.
     */
    fun show(
        figure: FigureContent,
        keepZoom: Boolean = false,
    ) {
        if (gone) return
        // It was about another figure.
        if (!keepZoom) copy?.clear()
        // Asked before the page has another one to show.
        shown()
        content = figure
        if (loaded) script().call("show", figure.html, figure.dark, !keepZoom)
    }

    /** What `figure-view.js` offers, once the page is [loaded]. */
    private fun script() = engine.executeScript("window.sluide.figureView") as JSObject

    /** The figure the page shows, which is still the one before [content] while that loads; `null` if there is none yet. */
    private fun shown(): FigureContent? {
        if (loaded && script().call("showsLast") == true) lastShown = content
        return lastShown
    }

    /** Says that the figure is number [number] of the [count] that previous and next go through. */
    fun place(
        number: Int,
        count: Int,
    ) {
        counter.text = "$number / $count"
        previousButton.isDisable = number == 1
        nextButton.isDisable = number == count
        steps.isVisible = count > 1
        steps.isManaged = count > 1
    }

    /** Focuses the page, once it is in a scene. */
    fun focus() = focus.request(webView)

    /** Whether the focus is in the page or the bar. */
    fun hasFocus(): Boolean = generateSequence(node.scene?.focusOwner) { it.parent }.any { it === node }

    /** Ends the view: its page is emptied. A copy that runs still reaches the clipboard. */
    fun close() {
        leave()
        focus.cancel()
        copy?.clear()
        content = null
        lastShown = null
        engine.load("")
    }

    private fun leave() {
        gone = true
        loaded = false
    }

    private fun onKey(event: KeyEvent) {
        val modified = event.isShiftDown || event.isControlDown || event.isAltDown || event.isMetaDown
        when {
            // Without copies too: WebKit's own copy ends the whole process when nothing is selected, as here always.
            COPY_KEYS.any { it.match(event) } -> copy?.copy()

            modified -> return

            event.code == KeyCode.ESCAPE -> onClose()

            event.code == KeyCode.LEFT -> step(-1)

            event.code == KeyCode.RIGHT -> step(1)

            else -> return
        }
        event.consume()
    }

    /** The view opens under the pointer at the first click on a figure's icon: the second one is not for what is there. */
    private fun skipOpeningClick(event: MouseEvent) {
        if (event.eventType == MouseEvent.MOUSE_PRESSED && event.clickCount == 1) pressed = true
        if (!pressed && event.clickCount > 1) event.consume()
    }

    /**
     * Opens the dropped address, if there is one. No drop reaches WebKit, which would go there, and to that of an earlier
     * drag: the web view keeps the content of the first one.
     */
    private fun onDrop(event: DragEvent) {
        event.consume()
        openLink(event.dragboard.url ?: return)
        event.isDropCompleted = true
    }

    private fun button(
        icon: Ikon,
        tooltip: String,
        action: () -> Unit,
    ) = Button(null, FontIcon(icon)).apply {
        isFocusTraversable = false
        this.tooltip = Tooltip(tooltip)
        setOnAction { action() }
    }

    private companion object {
        /** One step of 255 below opaque. */
        const val ALMOST_OPAQUE = 254 / 255.0

        /** With Control and with Command on every platform: which of them WebKit copies at is its own affair. */
        val COPY_KEYS =
            listOf(KeyCode.C, KeyCode.INSERT).flatMap {
                listOf(
                    KeyCodeCombination(it, KeyCombination.CONTROL_DOWN),
                    KeyCodeCombination(it, KeyCombination.META_DOWN),
                )
            }

        val ASSETS =
            listOf(
                PageAsset("/dev/sluide/editors/preview/figure-view.css", PageAsset.Kind.STYLE),
                PageAsset("/dev/sluide/editors/preview/figure-view.js", PageAsset.Kind.SCRIPT),
            )

        /** The figure in the page, as its html says: an image, or a drawing in its wrapper. */
        const val FIGURE = "body > img, body > div > svg"

        /** The empty page: the figure is what zooms, fitted to the window, and where a click zooms. */
        val FRAME =
            Element("body")
                .addClass("zoomable")
                .attr("data-zoom-target", FIGURE)
                .attr("data-zoom-click", FIGURE)
    }
}
