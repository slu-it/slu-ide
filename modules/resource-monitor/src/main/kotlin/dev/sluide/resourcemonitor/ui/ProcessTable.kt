package dev.sluide.resourcemonitor.ui

import dev.sluide.resourcemonitor.processes.ProcessRow
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.MenuItem
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeTableCell
import javafx.scene.control.TreeTableColumn
import javafx.scene.control.TreeTableView
import kotlin.time.Duration

/**
 * The tree of Thoreau's child processes: direct children at the top level, descendants nested and expanded. Each
 * [apply] reconciles a snapshot by pid and start, so the selection and expansion survive. FX thread only.
 */
internal class ProcessTable(
    /** Stop Process… on [ProcessRow] with its number of descendants. */
    private val onStop: (row: ProcessRow, childCount: Int) -> Unit,
) {
    private val root = TreeItem<ProcessRow>()

    private val model =
        ProcessTreeModel(
            object : ProcessTree<TreeItem<ProcessRow>> {
                override fun create(row: ProcessRow) = TreeItem(row).apply { isExpanded = true }

                override fun update(
                    node: TreeItem<ProcessRow>,
                    row: ProcessRow,
                ) {
                    node.value = row
                }

                override fun children(parent: TreeItem<ProcessRow>?) = (parent ?: root).children
            },
        )

    val view =
        TreeTableView(root).apply {
            isShowRoot = false
            placeholder = Label("No child processes running")
            columns.setAll(
                column("Process", 200.0, ::processName) { it },
                column("Executable", 120.0, ProcessRow::executable) { it },
                column("Folder", 140.0, { it.project.orEmpty() }) { it },
                column("PID", 80.0, ProcessRow::pid, numeric = true) { it.toString() },
                column<Duration?>("Uptime", 90.0, ProcessRow::uptime, numeric = true, format = ::formatDuration),
                column("CPU %", 70.0, ProcessRow::cpuPercent, numeric = true, format = ::formatPercent),
                column<Duration?>("CPU time", 90.0, ProcessRow::cpuTime, numeric = true, format = ::formatDuration),
                column("Memory", 100.0, ProcessRow::rss, numeric = true, format = ::formatMib),
            )
        }

    /** Stop Process… of the context menu; disabled without a selection. */
    val stopItem =
        MenuItem("Stop Process…").apply {
            disableProperty().bind(view.selectionModel.selectedItemProperty().isNull)
            setOnAction {
                val row = view.selectionModel.selectedItem?.value ?: return@setOnAction
                onStop(row, model.descendantCount(row))
            }
        }

    init {
        view.contextMenu = ContextMenu(stopItem)
    }

    /** Shows [rows], a snapshot that lists parents before their children. */
    fun apply(rows: List<ProcessRow>) = model.apply(rows)

    /**
     * A column of [value]s shown by [format]; it sorts by the values themselves, so the numeric ones sort as numbers.
     */
    private fun <T> column(
        title: String,
        width: Double,
        value: (ProcessRow) -> T,
        numeric: Boolean = false,
        format: (T) -> String,
    ) = TreeTableColumn<ProcessRow, T>(title).apply {
        prefWidth = width
        setCellValueFactory { ReadOnlyObjectWrapper(value(it.value.value)) }
        setCellFactory { FormattedCell(format, numeric) }
    }

    private class FormattedCell<T>(
        private val format: (T) -> String,
        numeric: Boolean,
    ) : TreeTableCell<ProcessRow, T>() {
        init {
            if (numeric) style = "-fx-alignment: CENTER-RIGHT;"
        }

        override fun updateItem(
            item: T?,
            empty: Boolean,
        ) {
            super.updateItem(item, empty)
            // A non-empty cell holds its column's value, which is null only where the type allows it.
            @Suppress("UNCHECKED_CAST")
            text = if (empty) null else format(item as T)
        }
    }
}
