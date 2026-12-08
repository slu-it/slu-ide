package dev.sluide.games.common.ui

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.control.Control
import javafx.scene.control.Label
import javafx.scene.text.Text

/** The nodes of a group's full form, in order. */
internal fun groupNodes(group: ToolbarGroup): List<Node> =
    (group.childrenUnmodifiable.first() as Parent).childrenUnmodifiable

/** The toolbar of [styleClass] in [root]. Call it on the FX thread. */
internal fun toolbarIn(
    root: Node,
    styleClass: String,
): WrappingToolbar = root.lookup(".$styleClass") as WrappingToolbar

/** The label of [id] in [root]. Call it on the FX thread. */
internal fun labelIn(
    root: Node,
    id: String,
): Label = root.lookup("#$id") as Label

/**
 * The text a laid-out [label] paints for [text]: the label's own `.text` node, which an overrun cuts to an ellipsis.
 * Call it on the FX thread, with the label in a shown scene.
 */
internal fun renderedText(
    label: Label,
    text: String,
): String {
    label.text = text
    val root = label.scene.root
    root.applyCss()
    root.layout()
    return (label.lookup(".text") as Text).text
}

/**
 * The structure of [toolbar] as text: its leading groups, then " || " and its trailing ones; groups are divided by
 * " | ", their nodes by ", ". A node is the zoom group ("zoom"), its id with a "#", its tooltip's text up to " (" or
 * its class's name.
 * A node of a side that is no [ToolbarGroup] is shown as "!" and its class. Call it on the FX thread.
 */
internal fun toolbarShape(toolbar: WrappingToolbar): String {
    fun describe(node: Node): String =
        when {
            node.id != null -> "#" + node.id
            node is Control && node.tooltip?.text != null -> node.tooltip.text.substringBefore(" (")
            else -> node.javaClass.simpleName
        }

    fun side(nodes: List<Node>) =
        nodes.joinToString(" | ") { node ->
            when {
                node !is ToolbarGroup -> "!" + node.javaClass.simpleName
                "game-zoom" in node.styleClass -> "zoom"
                else -> groupNodes(node).joinToString(", ", transform = ::describe)
            }
        }
    return side(toolbar.leading) + " || " + side(toolbar.trailing)
}

/**
 * The toolbar's preferred width with each of [texts] in [label] (a status of the toolbar). Call it on the FX thread.
 */
internal fun widthsWith(
    toolbar: WrappingToolbar,
    label: Label,
    texts: List<String>,
): List<Double> =
    texts.map { text ->
        label.text = text
        toolbar.applyCss()
        toolbar.prefWidth(-1.0)
    }
