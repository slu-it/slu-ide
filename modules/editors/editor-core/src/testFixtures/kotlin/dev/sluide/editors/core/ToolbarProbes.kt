package dev.sluide.editors.core

import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.control.Labeled
import javafx.scene.text.Text
import kotlin.test.assertTrue

/**
 * The full-form nodes of each entry of the toolbar, leading entries then trailing ones (ADR 0207): a [ToolbarGroup]'s
 * full nodes in order, a plain node as a list of itself. FX thread.
 */
fun WrappingToolbar.groupNodes(): List<List<Node>> =
    (leading + trailing).map { entry ->
        if (entry is ToolbarGroup) {
            val full = entry.childrenUnmodifiable.first { "toolbar-group-full" in it.styleClass } as Parent
            full.childrenUnmodifiable.toList()
        } else {
            listOf(entry)
        }
    }

/**
 * Which of the [styleClasses] each entry of the toolbar holds (looked up at any depth), leading entries then trailing
 * ones; every entry must be a [ToolbarGroup]. FX thread.
 */
fun WrappingToolbar.groupContents(vararg styleClasses: String): List<List<String>> =
    (leading + trailing).map { group ->
        assertTrue(group is ToolbarGroup, "$group is no ToolbarGroup")
        styleClasses.filter { group.lookup(".$it") != null }
    }

/** The nearest [WrappingToolbar] holding the node. FX thread. */
fun Node.toolbar(): WrappingToolbar =
    generateSequence(parent) { it.parent }.filterIsInstance<WrappingToolbar>().firstOrNull()
        ?: throw AssertionError("$this is in no WrappingToolbar")

/**
 * The text the control's skin draws, after CSS and layout of its scene: its own text, or that text cut with an
 * ellipsis, without the underscore of a parsed mnemonic. FX thread, with the control in a scene.
 */
fun Labeled.drawnText(): String {
    val root = scene.root
    root.applyCss()
    root.layout()
    return (lookup(".text") as Text).text
}

/** The toolbar's preferred width with each of [texts] in [label]. FX thread. */
fun WrappingToolbar.widthsWith(
    label: Labeled,
    texts: List<String>,
): List<Double> =
    texts.map { text ->
        label.text = text
        applyCss()
        prefWidth(-1.0)
    }
