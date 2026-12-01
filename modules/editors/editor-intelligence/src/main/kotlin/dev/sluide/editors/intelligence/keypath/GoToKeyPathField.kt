package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.symbols.editorAnchor
import dev.sluide.editors.intelligence.ui.CaretOverlays
import dev.sluide.editors.intelligence.ui.POPUP_CSS
import dev.sluide.editors.intelligence.ui.SearchAnchor
import dev.sluide.editors.intelligence.ui.searchPopupPosition
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.layout.VBox
import javafx.stage.Popup
import javafx.stage.Screen
import javafx.stage.Stage
import javafx.util.Subscription

private const val PROMPT = ".spec.containers[0].image, \$.a, /a/0, a.b"

/**
 * The Go to field (ADR 0197): a titled `TextField` with a problem line in a plain [Popup] at the top centre of the
 * editor's text, built like the rename field (ADR 0149). It takes the focus and its keys: Enter tells the flow the
 * query (a problem shows below the field, which stays), Escape, a click outside, the field losing the focus or the
 * window moving, minimizing or losing the focus close it; then the editor's text area gets the focus back. It is a caret
 * overlay (ADR 0196): it replaces a hover, a quick-fix list or a note, and they replace it. FX thread.
 *
 * @param anchor where to show it, asked on each [show]; `null` for nowhere (the editor is not in a shown window).
 */
internal class GoToKeyPathField(
    private val editor: ExtensibleCodeEditor,
    private val anchor: () -> SearchAnchor? = { editorAnchor(editor) },
) : GoToView,
    AutoCloseable {
    private val title = Label().apply { styleClass += "go-to-key-path-title" }

    /** The field; internal for tests. */
    internal val field =
        TextField().apply {
            styleClass += "go-to-key-path-field"
            promptText = PROMPT
            prefColumnCount = 36
            addEventFilter(KeyEvent.KEY_PRESSED, ::key)
            textProperty().subscribe { _, _ -> showProblem(null) }
        }

    /** What is wrong with the query typed; internal for tests. */
    internal val problem =
        Label().apply {
            styleClass += "go-to-key-path-problem"
            isVisible = false
            isManaged = false
        }

    private val popup =
        Popup().apply {
            content.setAll(
                VBox(4.0, title, field, problem).apply {
                    styleClass += "go-to-key-path-popup"
                    stylesheets += POPUP_CSS
                    addEventFilter(KeyEvent.KEY_TYPED) { if (swallowTyped) it.consume() }
                    addEventFilter(KeyEvent.KEY_PRESSED) { swallowTyped = false }
                    addEventFilter(KeyEvent.KEY_RELEASED) { swallowTyped = false }
                    // Keys the field leaves would go on to the editor beneath.
                    addEventHandler(KeyEvent.ANY) { it.consume() }
                },
            )
            isAutoHide = true
            consumeAutoHidingEvents = false
            // Escape is the field's: it closes and goes no further (an open find bar stays).
            isHideOnEscape = false
            isAutoFix = false
            setOnHidden { hidden() }
        }

    private val overlay = CaretOverlays.register(editor, { popup.isShowing }) { popup.hide() }
    private var submit: (String) -> Unit = {}
    private var watches: List<Subscription> = emptyList()
    private var returnFocus: Node? = null

    /**
     * Whether the keys that opened the field are still down: Linux delivers the character of a chord (Ctrl+Alt+Shift+G
     * is an AltGr character there) after the focus moved here, so it is dropped until a key is released or the next
     * is pressed (as the encrypted tab does after a lock by a key, ADR 0162).
     */
    private var swallowTyped = false

    override val isShowing: Boolean get() = popup.isShowing

    override fun show(
        title: String,
        submit: (String) -> Unit,
        chordHeld: Boolean,
    ): Boolean {
        val at = anchor() ?: return false
        if (!at.owner.isShowing) return false
        hide()
        overlay.shown()
        this.title.text = title
        this.submit = submit
        swallowTyped = chordHeld
        field.text = ""
        returnFocus = at.returnFocus
        popup.show(at.owner, at.area.minX, at.area.minY)
        popup.sizeToScene()
        val screen =
            Screen.getScreensForRectangle(at.area.minX, at.area.minY, at.area.width, at.area.height).firstOrNull()
                ?: Screen.getPrimary()
        val position = searchPopupPosition(at.area, popup.width, screen.visualBounds)
        popup.x = position.x
        popup.y = position.y
        field.requestFocus()
        // Changes only: a window that is not focused when the field opens (no window manager) keeps it.
        watches =
            listOfNotNull(
                at.owner.xProperty().subscribe { _, _ -> hide() },
                at.owner.yProperty().subscribe { _, _ -> hide() },
                at.owner.focusedProperty().subscribe { _, focused -> if (!focused) hide() },
                field.focusedProperty().subscribe { _, focused -> if (!focused) hide() },
                (at.owner as? Stage)?.iconifiedProperty()?.subscribe { _, iconified -> if (iconified) hide() },
            )
        return true
    }

    override fun showProblem(text: String?) {
        problem.text = text.orEmpty()
        problem.isVisible = text != null
        problem.isManaged = text != null
    }

    override fun hide() = popup.hide()

    override fun close() {
        hide()
        overlay.close()
    }

    private fun key(event: KeyEvent) {
        when (event.code) {
            KeyCode.ENTER -> {
                event.consume()
                submit(field.text)
            }

            KeyCode.ESCAPE -> {
                event.consume()
                hide()
            }

            else -> {}
        }
    }

    private fun hidden() {
        watches.forEach { it.unsubscribe() }
        watches = emptyList()
        submit = {}
        val focus = returnFocus
        returnFocus = null
        focus?.requestFocus()
    }
}
