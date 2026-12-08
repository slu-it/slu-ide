package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.core.PasteHandler
import dev.sluide.editors.core.ToolbarGroup
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.control.IndexRange
import javafx.scene.control.MenuItem
import javafx.scene.input.KeyCombination
import javafx.util.Subscription
import java.nio.file.Path

/** An [ExtensibleCodeEditor] that records what an extension adds to it and what it applies, and can refuse edits. */
internal class RecordingEditor(
    path: Path = Path.of("/w/README.md"),
    override var canApplyEdits: Boolean = true,
    /** Whether [applyEdits] takes the edits, independent of [canApplyEdits]. */
    var takesEdits: Boolean = true,
    override val popupOwner: Node? = null,
) : ExtensibleCodeEditor {
    class Registration<T>(
        val item: T,
    ) {
        var closed = false
        val handle = AutoCloseable { closed = true }
    }

    override val file = SimpleObjectProperty(path)
    override var text: String = ""
    override var selection: IndexRange = IndexRange(0, 0)

    val toolbars = mutableListOf<Registration<List<Node>>>()
    val keys = mutableListOf<Registration<Triple<KeyCombination, Boolean, () -> Boolean>>>()
    val pastes = mutableListOf<Registration<PasteHandler>>()
    val drops = mutableListOf<Registration<(List<Path>, Int) -> Boolean>>()
    val menus = mutableListOf<(EditorMenuTarget) -> List<MenuItem>>()
    val applied = mutableListOf<Pair<List<OffsetEdit>, IndexRange>>()

    override val lineCount: Int get() = text.split("\n").size

    override fun lineText(line: Int) = text.split("\n")[line]

    override val shownLines: IntRange get() = IntRange.EMPTY

    override fun onShownLinesChanged(action: () -> Unit) = Subscription.EMPTY

    override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {
        menus += items
    }

    override fun addToolbarItems(nodes: List<Node>): AutoCloseable = Registration(nodes).also(toolbars::add).handle

    override fun addKeyBinding(
        keys: KeyCombination,
        first: Boolean,
        action: () -> Boolean,
    ): AutoCloseable = Registration(Triple(keys, first, action)).also(this.keys::add).handle

    override fun addPasteHandler(handler: PasteHandler): AutoCloseable = Registration(handler).also(pastes::add).handle

    override fun addFileDropHandler(handler: (files: List<Path>, offset: Int) -> Boolean): AutoCloseable =
        Registration(handler).also(drops::add).handle

    override fun applyEdits(
        edits: List<OffsetEdit>,
        selection: IndexRange,
    ): Boolean {
        applied += edits to selection
        return takesEdits
    }

    override fun addGutterColumn(
        width: Double,
        column: (paragraph: Int) -> Node?,
    ) {}

    override fun refreshGutter() {}
}

/** The full and the compact nodes of a group, found by the style classes of its two inner containers. */
internal val ToolbarGroup.fullNodes: List<Node> get() = formNodes("toolbar-group-full")

internal val ToolbarGroup.compactNodes: List<Node> get() = formNodes("toolbar-group-compact")

private fun ToolbarGroup.formNodes(styleClass: String): List<Node> =
    childrenUnmodifiable.single { styleClass in it.styleClass }.let { (it as Parent).childrenUnmodifiable }
