package dev.sluide.editors.preview

import javafx.scene.Node
import javafx.scene.control.SplitPane

/** The source and preview sides of a [PreviewFileView] in a split pane; it remembers the divider while one side is hidden. */
internal class SplitView {
    val node = SplitPane()

    /** Where the divider was when the view last showed both sides. */
    private var dividerPosition = 0.5

    fun show(
        mode: PreviewMode,
        source: Node,
        preview: Node,
    ) {
        if (node.items.size == 2) dividerPosition = node.dividerPositions[0]
        when (mode) {
            PreviewMode.SOURCE -> {
                node.items.setAll(source)
            }

            PreviewMode.SPLIT -> {
                node.items.setAll(source, preview)
                node.setDividerPositions(dividerPosition)
            }

            PreviewMode.PREVIEW -> {
                node.items.setAll(preview)
            }
        }
    }
}
