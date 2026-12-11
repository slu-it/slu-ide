package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.StatusZone
import dev.sluide.editors.intelligence.KeyPathCrumb
import dev.sluide.editors.intelligence.KeyPathPlace
import javafx.scene.control.Label
import javafx.scene.control.Tooltip
import javafx.scene.input.MouseButton
import javafx.scene.layout.HBox

/** The stylesheet of the status item. */
private val KEY_PATH_STATUS_CSS: String =
    checkNotNull(KeyPathStatusItem::class.java.getResource("key-path-status.css")).toExternalForm()

/** What shows an editor's key path below the text: a [KeyPathStatusItem], a fake in tests without a scene. */
internal interface KeyPathStatus : AutoCloseable {
    /** Shows [shown], replacing what showed. */
    fun show(shown: KeyPathShown)
}

/**
 * The key path at the caret as a status item below the text (ADR 0197): `prefix › crumb › crumb`, shortened as
 * [shownCrumbs] says, the `…` and the whole item with the place's tooltip. A left-click on a crumb calls [jump] with
 * it, a right-click on the item [menu] with the screen point; the focus stays where it is (neither a `Label` nor an
 * `HBox` takes it). Dimmed (style class
 * `stale`) while a newer text waits for its index. In the editor's status line for the whole attachment, also while it
 * shows no place (then an empty label keeps its height), so that the text area never changes height as the caret
 * moves. FX thread.
 */
internal class KeyPathStatusItem(
    private val editor: ExtensibleCodeEditor,
    private val jump: (KeyPathCrumb) -> Unit,
    private val menu: (screenX: Double, screenY: Double) -> Unit,
) : KeyPathStatus {
    /** The item; the same node for the whole attachment, its labels replaced as the place changes. */
    val node =
        HBox().apply {
            id = "key-path-status"
            styleClass += "key-path-status"
            // On the item itself: the editor's stylesheets apply to the text area only, not to the status line beside it.
            stylesheets += KEY_PATH_STATUS_CSS
            setOnContextMenuRequested { event ->
                menu(event.screenX, event.screenY)
                event.consume()
            }
            children += empty()
        }

    /** The item's place in the status line, after the caret position, from the start of the attachment to its end. */
    private val handle = editor.addStatusItem(node, StatusZone.PLACE)

    /** The tooltip installed on the whole item, if any. */
    private var itemTooltip: Tooltip? = null

    /** Shows [shown]: its place's labels, dimmed while stale; without a place an empty label, keeping the height. */
    override fun show(shown: KeyPathShown) {
        node.styleClass.remove("stale")
        if (shown.stale) node.styleClass += "stale"
        itemTooltip?.let { Tooltip.uninstall(node, it) }
        itemTooltip = null
        val place = shown.place
        if (place == null) {
            node.children.setAll(empty())
            return
        }
        node.children.setAll(labels(place))
        itemTooltip = place.tooltip?.let(::Tooltip)?.also { Tooltip.install(node, it) }
    }

    /** What the item shows without a place: an empty label, as high as a crumb. */
    private fun empty() = label("", "key-path-empty")

    private fun labels(place: KeyPathPlace): List<Label> {
        val parts = mutableListOf<Label>()
        place.prefix?.let { parts += label(it, "key-path-prefix") }
        for (crumb in shownCrumbs(place.crumbs)) {
            if (parts.isNotEmpty()) parts += label("›", "key-path-separator")
            parts +=
                if (crumb == null) {
                    label("…", "key-path-ellipsis").apply { tooltip = place.tooltip?.let(::Tooltip) }
                } else {
                    crumbLabel(crumb)
                }
        }
        return parts
    }

    private fun crumbLabel(crumb: KeyPathCrumb) =
        label(crumb.label, "key-path-crumb").apply {
            setOnMouseClicked { event ->
                if (event.button == MouseButton.PRIMARY) {
                    jump(crumb)
                    event.consume()
                }
            }
        }

    private fun label(
        text: String,
        styleClass: String,
    ) = Label(text).apply { this.styleClass += styleClass }

    override fun close() = handle.close()
}
