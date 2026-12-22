package dev.sluide.testruns.ui

import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestNode
import dev.sluide.testruns.TestNodeKind
import dev.sluide.testruns.TestNodeStatus
import dev.sluide.testruns.TestRunState
import javafx.collections.ListChangeListener
import javafx.collections.ObservableList
import javafx.scene.control.Label
import javafx.scene.control.TreeCell
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeView
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.layout.HBox
import javafx.util.Subscription
import org.kordamp.ikonli.javafx.FontIcon

/**
 * The results tree of the Tests tab: the run row (its label and status) › suites › modules › tests. Built from a
 * [TestRunState] as it grows (its lists only grow, its nodes' properties change; ADR 0217), never rebuilt within a run;
 * [hidePassed] hides passed tests and what holds nothing else. Failed rows and the rows above them expand as they fail,
 * the run row and the only suite at once. Enter or a double-click on a test calls [navigate]; the tree keeps Enter
 * whatever row is selected. FX thread.
 */
internal class ResultsTree(
    private val navigate: (TestId) -> Unit,
) {
    val tree =
        TreeView<Any>().apply {
            setCellFactory { ResultCell() }
            // TreeView's behavior maps Enter and consumes it after this handler, so Enter does not reach the window.
            addEventHandler(KeyEvent.KEY_PRESSED) { event ->
                if (event.code == KeyCode.ENTER) testOf(selectionModel.selectedItem?.value)?.let(navigate)
            }
        }

    /** Whether passed tests, and suites and modules that hold nothing else, are hidden. */
    var hidePassed: Boolean = false
        set(value) {
            field = value
            run?.refilter()
        }

    /** The run row of the shown state. */
    private var run: Row? = null

    /** Shows [state] as a new tree, with its run row selected. */
    fun show(state: TestRunState) {
        run?.detach()
        val shown = Row(null, TreeItem(state), null)
        run = shown
        shown.item.isExpanded = true
        tree.root = shown.item
        shown.attach(state.suites)
        tree.selectionModel.select(shown.item)
    }

    /** Stops following the shown state. */
    fun dispose() {
        run?.detach()
    }

    /**
     * A row of the tree: its [node] (`null` for the run row), its [item] and the rows of all its node's children, of
     * which only those [shown] are the item's children.
     */
    private inner class Row(
        val node: TestNode?,
        val item: TreeItem<Any>,
        val parent: Row?,
    ) {
        val all = ArrayList<Row>()
        var shown = false

        /** Whether this node or one below it failed or crashed. */
        var holdsFailure = false
        private var shownChildren = 0
        private val subscriptions = mutableListOf<Subscription>()

        /** Adds the rows of [children] and those that come later. */
        fun attach(children: ObservableList<TestNode>) {
            children.forEachIndexed(::add)
            val listener =
                ListChangeListener<TestNode> { change ->
                    while (change.next()) {
                        change.addedSubList.forEachIndexed { offset, child -> add(change.from + offset, child) }
                    }
                }
            children.addListener(listener)
            subscriptions += Subscription { children.removeListener(listener) }
        }

        private fun add(
            index: Int,
            child: TestNode,
        ) {
            val row = Row(child, TreeItem(child), this)
            all.add(index, row)
            if (child.kind == TestNodeKind.SUITE) {
                row.item.isExpanded = suiteExpanded(all.size, holdsFailure = false)
                if (all.size == 2) all[0].item.isExpanded = suiteExpanded(2, all[0].holdsFailure)
            }
            row.attach(child.children)
            row.subscriptions += child.status.subscribe(row::statusChanged)
        }

        fun status(): TestNodeStatus = checkNotNull(node).status.get()

        private fun statusChanged(status: TestNodeStatus) {
            if (expandsOn(status)) {
                generateSequence(this) { it.parent }.forEach {
                    it.item.isExpanded = true
                    it.holdsFailure = true
                }
            }
            update()
        }

        /** Shows or hides this row by the filter, and its parent with it. */
        fun update() {
            val above = parent ?: return
            val now = !hidePassed || shownWhilePassedHidden(checkNotNull(node).kind, status(), shownChildren)
            if (now == shown) return
            shown = now
            if (now) {
                above.shownChildren++
                above.item.children.add(above.shownBefore(this), item)
            } else {
                above.shownChildren--
                above.item.children.remove(item)
            }
            above.update()
        }

        /** How many rows before [child] are shown: its index among the item's children. */
        private fun shownBefore(child: Row): Int =
            if (all.last() === child) item.children.size else all.takeWhile { it !== child }.count { it.shown }

        /** Applies the filter anew to the rows below, then to this one. */
        fun refilter() {
            all.forEach(Row::refilter)
            update()
        }

        fun detach() {
            all.forEach(Row::detach)
            subscriptions.forEach(Subscription::unsubscribe)
        }
    }

    /** The run row by its label and the run's status, a node by its label, status, duration and detail (both dimmed). */
    private inner class ResultCell : TreeCell<Any>() {
        private val icon = FontIcon()
        private val name = Label()
        private val duration = Label().apply { styleClass += "tests-duration" }
        private val detail = Label().apply { styleClass += "tests-detail" }
        private val box = HBox(icon, name, duration, detail).apply { styleClass += "tests-row" }
        private var watching: Subscription = Subscription.EMPTY

        init {
            // Unconsumed: nothing above the tree uses a double-click.
            setOnMouseClicked { event ->
                if (event.button == MouseButton.PRIMARY && event.clickCount == 2) testOf(item)?.let(navigate)
            }
        }

        override fun updateItem(
            item: Any?,
            empty: Boolean,
        ) {
            super.updateItem(item, empty)
            watching.unsubscribe()
            graphic = null
            when (item) {
                is TestRunState -> {
                    name.text = item.label
                    show(duration, null)
                    show(detail, null)
                    watching = item.status.subscribe { status -> showStatus(runNodeStatus(status)) }
                    graphic = box
                }

                is TestNode -> {
                    name.text = item.label
                    watching =
                        item.status
                            .subscribe(::showStatus)
                            .and(item.duration.subscribe { took -> show(duration, took?.let(::durationText)) })
                            .and(item.detail.subscribe { text -> show(detail, text) })
                    graphic = box
                }

                else -> {
                    watching = Subscription.EMPTY
                }
            }
        }

        private fun showStatus(status: TestNodeStatus?) {
            icon.styleClass.removeAll(STATUS_STYLES)
            icon.isVisible = status != null
            icon.isManaged = status != null
            if (status == null) return
            icon.iconLiteral = statusIcon(status)
            icon.styleClass += statusStyle(status)
        }

        /** Shows [text] in [label], which takes no room without one. */
        private fun show(
            label: Label,
            text: String?,
        ) {
            label.text = text
            label.isVisible = text != null
            label.isManaged = text != null
        }
    }

    private companion object {
        val STATUS_STYLES = TestNodeStatus.entries.map(::statusStyle)

        /** The id of the test [value] stands for, `null` for any other row. */
        fun testOf(value: Any?): TestId? = (value as? TestNode)?.id
    }
}
