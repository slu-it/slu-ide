package dev.sluide.testruns.editor

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import javafx.scene.control.MenuItem
import javafx.util.Subscription
import java.nio.file.Path

/** An [ExtensibleCodeEditor] without a view: it records gutter columns, their refreshes and the stylesheets. */
internal class FakeGutterEditor(
    file: Path = Path.of("/project/sample.txt"),
) : ExtensibleCodeEditor {
    val fileProperty = SimpleObjectProperty(file)
    override val file: ObservableValue<Path> = fileProperty
    override val lineCount: Int = 100

    override fun lineText(line: Int): String = ""

    override var shownLines: IntRange = 0..20

    override fun onShownLinesChanged(action: () -> Unit) = Subscription {}

    override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {}

    /** The gutter columns added (they cannot be removed), and their widths. */
    val gutterColumns = mutableListOf<(Int) -> Node?>()
    val columnWidths = mutableListOf<Double>()

    var gutterRefreshes = 0
        private set

    override fun addGutterColumn(
        width: Double,
        column: (paragraph: Int) -> Node?,
    ) {
        columnWidths += width
        gutterColumns += column
    }

    override fun refreshGutter() {
        gutterRefreshes++
    }

    /** The stylesheets added and not yet removed. */
    val stylesheets = mutableListOf<String>()

    override fun addStylesheet(url: String): AutoCloseable {
        stylesheets += url
        return AutoCloseable { stylesheets -= url }
    }
}
