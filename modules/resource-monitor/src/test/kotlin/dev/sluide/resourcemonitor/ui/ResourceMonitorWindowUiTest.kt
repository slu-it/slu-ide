package dev.sluide.resourcemonitor.ui

import dev.sluide.childprocesses.ChildProcessLabels
import dev.sluide.resourcemonitor.ResourceMonitor
import dev.sluide.resourcemonitor.processes.ProcessRow
import dev.sluide.resourcemonitor.processes.ProcessSnapshotter
import dev.sluide.resourcemonitor.processes.ProcessStopper
import dev.sluide.resourcemonitor.processes.registeredLabelOf
import dev.sluide.resourcemonitor.sampling.ResourceRecorder
import dev.sluide.resourcemonitor.sampling.sampleAt
import dev.sluide.testsupport.LogCapture
import javafx.application.Platform
import javafx.event.Event
import javafx.geometry.Orientation
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.chart.NumberAxis
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.scene.control.DialogPane
import javafx.scene.control.Label
import javafx.scene.control.SplitPane
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeTableCell
import javafx.scene.control.TreeTableColumn
import javafx.scene.control.TreeTableRow
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.layout.Region
import javafx.scene.shape.Path
import javafx.stage.Screen
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.logging.Level
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

private val NOW: Instant = Instant.parse("2026-11-30T12:00:00Z")

/**
 * What needs a scene: the window's stage, focus, toggles, key and context menu wired to the charts, the recorder and
 * the process snapshots. The charts' values, the tree's reconciliation and the texts have their unit tests.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class ResourceMonitorWindowUiTest {
    private val windows = CopyOnWriteArrayList<ResourceMonitorWindow>()
    private val sleeps = CopyOnWriteArrayList<Process>()
    private val registrations = CopyOnWriteArrayList<AutoCloseable>()
    private val recorder = ResourceRecorder(interval = 1.hours, sample = { sampleAt(Instant.now()) })
    private var monitor: ResourceMonitor? = null

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(Region(), 200.0, 100.0)
        stage.show()
    }

    @AfterEach
    fun cleanUp(robot: FxRobot) {
        robot.interact {
            windows.forEach(ResourceMonitorWindow::close)
            monitor?.stop()
        }
        recorder.stop()
        registrations.forEach(AutoCloseable::close)
        sleeps.forEach { it.destroyForcibly() }
    }

    private fun window(
        robot: FxRobot,
        snapshot: (Instant) -> List<ProcessRow> = { emptyList() },
        stopProcess: (Long, Instant?) -> Unit = ProcessStopper()::stop,
        executor: () -> ScheduledExecutorService = { Executors.newSingleThreadScheduledExecutor() },
        clock: () -> Instant = { NOW },
    ): ResourceMonitorWindow {
        lateinit var window: ResourceMonitorWindow
        robot.interact {
            window =
                ResourceMonitorWindow(recorder, snapshot, stopProcess, 50.milliseconds, executor, clock).also {
                    windows += it
                    it.show()
                }
        }
        return window
    }

    private fun <T> fx(read: () -> T): T = WaitForAsyncUtils.asyncFx<T>(read).get()

    private fun eventually(assertion: () -> Unit) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (true) {
            WaitForAsyncUtils.waitForFxEvents()
            val failure = runCatching(assertion).exceptionOrNull() ?: return
            if (System.nanoTime() > deadline) throw failure
            Thread.sleep(50) // polling for the refresh thread's or the process's result
        }
    }

    private fun startSleep(): Process = ProcessBuilder("sleep", "600").start().also { sleeps += it }

    private fun ResourceMonitorWindow.items(): List<TreeItem<ProcessRow>> =
        fx {
            val all = mutableListOf<TreeItem<ProcessRow>>()

            fun collect(item: TreeItem<ProcessRow>) {
                item.children.forEach {
                    all += it
                    collect(it)
                }
            }
            collect(processes.view.root)
            all
        }

    private fun ResourceMonitorWindow.item(pid: Long): TreeItem<ProcessRow>? =
        items().firstOrNull { it.value.pid == pid }

    /** The table's cells in the row of [pid], in column order. */
    private fun cells(
        robot: FxRobot,
        pid: Long,
    ): List<TreeTableCell<*, *>> =
        fx {
            robot
                .lookup(".tree-table-row-cell")
                .queryAllAs(TreeTableRow::class.java)
                .single { (it.item as ProcessRow?)?.pid == pid }
                .childrenUnmodifiable
                .filterIsInstance<TreeTableCell<*, *>>()
        }

    /** The texts the table's cells paint in the row of [pid]. */
    private fun cellTexts(
        robot: FxRobot,
        pid: Long,
    ): List<String?> = fx { cells(robot, pid).map { it.text } }

    private fun row(
        pid: Long,
        parentPid: Long = 1,
        cpuPercent: Double? = null,
    ) = processRow(pid, parentPid).copy(cpuPercent = cpuPercent)

    private fun xAxis(chart: ResourceChart) = chart.chart.xAxis as NumberAxis

    private fun mac() = System.getProperty("os.name").contains("Mac", ignoreCase = true)

    @Test
    fun `show opens the window without owner, with its title and size, and the table focused`(robot: FxRobot) {
        val monitor = ResourceMonitor(recorder).also { monitor = it }

        robot.interact { monitor.show() }

        val stage = fx { checkNotNull(monitor.window).stage }
        robot.interact {
            assertTrue(stage.isShowing)
            assertEquals("Resource Monitor", stage.title)
            assertNull(stage.owner)
            assertFalse(stage.isAlwaysOnTop)
            val size = defaultSize(Screen.getPrimary().visualBounds)
            assertEquals(size.width, stage.scene.width, 1.0)
            assertEquals(size.height, stage.scene.height, 1.0)
        }
        eventually {
            assertTrue(
                fx { checkNotNull(monitor.window).processes.view.isFocused },
                "the table has the focus",
            )
        }
    }

    @Test
    fun `a second show keeps the one window, closing it forgets it`(robot: FxRobot) {
        val monitor = ResourceMonitor(recorder).also { monitor = it }
        robot.interact { monitor.show() }
        val first = fx { checkNotNull(monitor.window) }

        // Not asserted: that it leaves the iconified state; Xvfb has no window manager, which keeps it iconified.
        robot.interact { monitor.show() }

        robot.interact {
            assertSame(first, monitor.window)
            assertEquals(1, Window.getWindows().count { (it as? Stage)?.title == "Resource Monitor" })
        }
        robot.interact { first.close() }
        robot.interact { assertNull(monitor.window) }
    }

    @Test
    fun `stopping the monitor closes its window`(robot: FxRobot) {
        val monitor = ResourceMonitor(recorder).also { monitor = it }
        robot.interact { monitor.show() }
        val stage = fx { checkNotNull(monitor.window).stage }

        robot.interact { monitor.stop() }

        robot.interact { assertFalse(stage.isShowing) }
    }

    @Test
    fun `the span toggles set the charts' time range, 10 m first, and a click on the selected one keeps it`(
        robot: FxRobot,
    ) {
        recorder.history.add(sampleAt(NOW.minus(2.hours.toJavaDuration())))
        recorder.history.add(sampleAt(NOW))
        val window = window(robot)
        val (tenMinutes, _, oneHour) = window.spanToggles
        val line = fx { window.cpu.chart.data[0] }

        robot.interact {
            assertEquals(listOf("10 m", "30 m", "1 h", "3 h"), window.spanToggles.map { it.text })
            assertTrue(tenMinutes.isSelected)
            assertTrue(window.spanToggles.none { it.isFocusTraversable })
            assertEquals(NOW.minusSeconds(600).toEpochMilli().toDouble(), xAxis(window.cpu).lowerBound)
            assertEquals(NOW.toEpochMilli().toDouble(), xAxis(window.cpu).upperBound)
        }

        robot.interact { oneHour.fire() }

        robot.interact {
            assertEquals(NOW.minusSeconds(3600).toEpochMilli().toDouble(), xAxis(window.cpu).lowerBound)
            assertEquals(NOW.minusSeconds(3600).toEpochMilli().toDouble(), xAxis(window.gc).lowerBound)
            assertSame(line, window.cpu.chart.data[0], "a redraw keeps the lines")
        }

        robot.interact { oneHour.fire() }

        robot.interact {
            assertTrue(oneHour.isSelected)
            assertEquals(NOW.minusSeconds(3600).toEpochMilli().toDouble(), xAxis(window.cpu).lowerBound)
        }
    }

    @Test
    fun `every chart shows its legend at the window's default size`(robot: FxRobot) {
        val window = window(robot)

        eventually {
            val legends =
                fx {
                    listOf(window.cpu, window.memory, window.threads, window.gc).map { chart ->
                        chart.chart.lookup(".chart-legend")?.let { it.isVisible && it.layoutBounds.height > 0 }
                    }
                }
            assertEquals(List(4) { true }, legends, "legend shown with a height, per chart")
        }
    }

    @Test
    fun `the charts show their titles, named lines with the samples, and their axes`(robot: FxRobot) {
        recorder.history.add(sampleAt(NOW.minusSeconds(400)))
        recorder.history.add(sampleAt(NOW, processCpu = 12.0))
        val window = window(robot)
        val charts = listOf(window.cpu, window.memory, window.threads, window.gc)

        robot.interact {
            assertEquals(
                listOf("CPU (% of all cores)", "Memory (MiB)", "Threads", "GC time (% of interval)"),
                charts.map { it.chart.title },
            )
            for (chart in charts.map { it.chart }) {
                assertFalse(chart.animated || chart.createSymbols || chart.xAxis.animated || chart.yAxis.animated)
                assertTrue(chart.isLegendVisible && (chart.yAxis as NumberAxis).isForceZeroInRange)
            }
            assertEquals(
                listOf("Thoreau", "Child processes", "Machine"),
                window.cpu.chart.data
                    .map { it.name },
            )
            val thoreau =
                window.cpu.chart.data[0]
                    .data
            assertEquals(
                listOf(NOW.minusSeconds(400).toEpochMilli(), NOW.toEpochMilli()),
                thoreau.map { it.xValue.toLong() },
            )
            assertEquals(listOf(1.0, 12.0), thoreau.map { it.yValue.toDouble() })
            val time = xAxis(window.cpu)
            assertEquals(80_000.0, time.tickUnit, "a fifth of the 400 s range")
            assertEquals(timeLabel(NOW, ZoneId.systemDefault()), time.tickLabelFormatter.toString(NOW.toEpochMilli()))
            val cpu = window.cpu.chart.yAxis as NumberAxis
            assertEquals(
                listOf(false, 0.0, 100.0, 20.0),
                listOf(cpu.isAutoRanging, cpu.lowerBound, cpu.upperBound, cpu.tickUnit),
            )
            assertTrue(window.memory.chart.yAxis.isAutoRanging)
            val gc = window.gc.chart.yAxis as NumberAxis
            assertEquals(
                listOf(false, 0.0, 5.0, 1.0),
                listOf(gc.isAutoRanging, gc.lowerBound, gc.upperBound, gc.tickUnit),
            )
        }
    }

    @Test
    fun `the charts fill a 2x2 grid above the table, which takes the lower 40 percent`(robot: FxRobot) {
        val window = window(robot)

        robot.interact {
            fun bounds(node: Node) = node.localToScene(node.layoutBounds)
            val (cpu, memory, threads, gc) =
                listOf(
                    window.cpu,
                    window.memory,
                    window.threads,
                    window.gc,
                ).map { bounds(it.chart) }
            val grid = bounds(window.cpu.chart.parent)
            val table = bounds(window.processes.view)
            val split = window.processes.view.parent.parent as SplitPane
            assertEquals(cpu.minY, memory.minY, 1.0)
            assertEquals(threads.minY, gc.minY, 1.0)
            assertEquals(cpu.minX, threads.minX, 1.0)
            assertEquals(memory.minX, gc.minX, 1.0)
            assertTrue(cpu.maxX <= memory.minX + 1 && cpu.maxY <= threads.minY + 1, "cpu top left: $cpu")
            assertEquals(grid.width, cpu.width + memory.width, 2.0)
            assertEquals(grid.height, cpu.height + threads.height, 2.0)
            assertEquals(cpu.width, memory.width, 2.0)
            assertEquals(cpu.height, threads.height, 2.0)
            assertEquals(Orientation.VERTICAL, split.orientation)
            assertEquals(0.6, split.dividerPositions.single(), 0.01)
            assertTrue(table.minY >= grid.maxY, "the table is below the charts")
            assertEquals(window.stage.scene.height, bounds(split).maxY, 1.0)
        }
    }

    @Test
    fun `the real stop question stops nothing on Cancel and the process on Stop`(robot: FxRobot) {
        val sleep = startSleep()
        lateinit var window: ResourceMonitorWindow
        robot.interact {
            window =
                ResourceMonitorWindow(recorder, ProcessSnapshotter(labelOf = ::registeredLabelOf)::snapshot).also {
                    windows += it
                    it.show()
                }
        }
        eventually { assertTrue(window.item(sleep.pid()) != null, "the sleep is listed") }
        robot.interact {
            window.processes.view.selectionModel
                .select(window.item(sleep.pid()))
        }

        answerStopQuestion(robot, window) { it == ButtonType.CANCEL }
        // Nothing to wait for: a stop would start on its thread right after the answer.
        Thread.sleep(200)
        assertTrue(sleep.isAlive, "Cancel keeps the process")

        answerStopQuestion(robot, window) { it.buttonData == ButtonBar.ButtonData.OK_DONE }
        eventually { assertFalse(sleep.isAlive, "Stop ends the process") }
    }

    /** Opens the real stop question from the context menu and presses the button that [choose] picks. */
    private fun answerStopQuestion(
        robot: FxRobot,
        window: ResourceMonitorWindow,
        choose: (ButtonType) -> Boolean,
    ) {
        // Not interact: the question blocks the FX thread's action in a nested event loop until it is answered.
        Platform.runLater { window.processes.stopItem.fire() }
        lateinit var pane: DialogPane
        eventually {
            pane =
                fx {
                    Window
                        .getWindows()
                        .filterIsInstance<Stage>()
                        .single { it.isShowing && it.title == "Stop Process" }
                        .scene.root
                        .lookup(".dialog-pane") as DialogPane
                }
        }
        robot.interact { (pane.lookupButton(pane.buttonTypes.single(choose)) as Button).fire() }
        eventually {
            assertTrue(fx { Window.getWindows().none { (it as? Stage)?.title == "Stop Process" } }, "answered")
        }
    }

    @Test
    fun `new recorder samples reach the charts while the window shows`(robot: FxRobot) {
        val fast = ResourceRecorder(interval = 20.milliseconds, sample = { sampleAt(Instant.now()) })
        lateinit var window: ResourceMonitorWindow
        robot.interact {
            window =
                ResourceMonitorWindow(fast, { emptyList() }).also {
                    windows += it
                    it.show()
                }
        }
        robot.interact {
            assertTrue(
                window.threads.chart.data
                    .single()
                    .data
                    .isEmpty(),
                "nothing recorded yet",
            )
        }

        try {
            fast.start()
            eventually {
                assertTrue(
                    fx {
                        window.threads.chart.data
                            .single()
                            .data.size >= 2
                    },
                    "samples drawn",
                )
            }
        } finally {
            fast.stop()
        }
    }

    @Test
    fun `the heap max line is dashed, the others are solid`(robot: FxRobot) {
        recorder.history.add(sampleAt(NOW))
        val window = window(robot)

        robot.interact {
            val dashes =
                window.memory.chart.data
                    .map { (it.node as Path).strokeDashArray.toList() }
            assertEquals(listOf(emptyList(), emptyList(), listOf(6.0, 4.0), emptyList(), emptyList()), dashes)
        }
    }

    @Test
    fun `a running child process shows with its label, folder, pid and executable and goes once it ended`(
        robot: FxRobot,
    ) {
        val sleep = startSleep()
        registrations += ChildProcessLabels.register(sleep.toHandle(), "Terminal 1", "app")
        val monitor = ResourceMonitor(recorder).also { monitor = it }

        robot.interact { monitor.show() }

        val window = fx { checkNotNull(monitor.window) }
        eventually { assertTrue(window.item(sleep.pid()) != null, "the sleep is listed") }
        eventually {
            assertEquals(
                listOf("Terminal 1", "sleep", "app", sleep.pid().toString()),
                cellTexts(robot, sleep.pid()).take(4),
            )
        }

        sleep.destroyForcibly()

        eventually { assertNull(window.item(sleep.pid()), "the ended sleep is gone") }
    }

    @Test
    fun `a selected row stays selected when a refresh adds and updates rows`(robot: FxRobot) {
        val rows = AtomicReference(listOf(row(10), row(11, parentPid = 10)))
        val window = window(robot, snapshot = { rows.get() })
        eventually { assertEquals(listOf(10L, 11L), window.items().map { it.value.pid }) }
        val eleven = checkNotNull(window.item(11))
        robot.interact {
            window.processes.view.selectionModel
                .select(eleven)
        }

        rows.set(listOf(row(9), row(10), row(11, parentPid = 10, cpuPercent = 50.0)))

        eventually { assertEquals(listOf(9L, 10L, 11L), window.items().map { it.value.pid }.sorted()) }
        robot.interact {
            assertSame(eleven, window.processes.view.selectionModel.selectedItem)
            assertEquals(50.0, eleven.value.cpuPercent)
        }
    }

    @Test
    fun `Stop Process asks with the row and its descendants, and Stop ends the process`(robot: FxRobot) {
        val sleep = startSleep()
        val asked = CopyOnWriteArrayList<Pair<Long, Int>>()
        val window = window(robot, snapshot = ProcessSnapshotter(labelOf = ::registeredLabelOf)::snapshot)
        window.confirmStop = { row, childCount ->
            asked += row.pid to childCount
            true
        }
        robot.interact { assertTrue(window.processes.stopItem.isDisable, "nothing selected") }
        eventually { assertTrue(window.item(sleep.pid()) != null, "the sleep is listed") }
        robot.interact {
            window.processes.view.selectionModel
                .select(window.item(sleep.pid()))
        }

        robot.interact {
            assertFalse(window.processes.stopItem.isDisable)
            assertSame(
                window.processes.stopItem,
                window.processes.view.contextMenu.items
                    .single(),
            )
            window.processes.stopItem.fire()
        }

        assertEquals(listOf(sleep.pid() to 0), asked.toList())
        eventually { assertFalse(sleep.isAlive, "the sleep ended") }
    }

    @Test
    fun `Stop Process answered with Cancel stops nothing`(robot: FxRobot) {
        val sleep = startSleep()
        val stopped = CopyOnWriteArrayList<Long>()
        val window =
            window(
                robot,
                snapshot = ProcessSnapshotter(labelOf = ::registeredLabelOf)::snapshot,
                stopProcess = { pid, _ -> stopped += pid },
            )
        window.confirmStop = { _, _ -> false }
        eventually { assertTrue(window.item(sleep.pid()) != null, "the sleep is listed") }
        robot.interact {
            window.processes.view.selectionModel
                .select(window.item(sleep.pid()))
        }

        robot.interact { window.processes.stopItem.fire() }

        // The stop would be handed to its thread within the menu action, which interact has waited for.
        assertTrue(stopped.isEmpty())
        assertTrue(sleep.isAlive)
    }

    @Test
    fun `Stop answered with Stop hands the process to the stopper, asked with its child count`(robot: FxRobot) {
        val stopped = CopyOnWriteArrayList<Pair<Long, Instant?>>()
        val childCounts = CopyOnWriteArrayList<Int>()
        val window =
            window(robot, snapshot = { listOf(row(10), row(11, parentPid = 10)) }, stopProcess = {
                pid,
                start,
                ->
                stopped += pid to start
            })
        window.confirmStop = { _, childCount ->
            childCounts += childCount
            true
        }
        eventually { assertTrue(window.item(11) != null) }
        robot.interact {
            window.processes.view.selectionModel
                .select(window.item(10))
        }

        robot.interact { window.processes.stopItem.fire() }

        eventually { assertEquals(listOf(10L to row(10).start), stopped.toList()) }
        assertEquals(listOf(1), childCounts.toList())
    }

    @Test
    fun `a failing snapshot is logged and the refresh goes on`(robot: FxRobot) {
        LogCapture(ResourceMonitorWindow::class.java.name).use { log ->
            val calls = AtomicInteger()
            val window =
                window(robot, snapshot = {
                    if (calls.getAndIncrement() == 0) throw IllegalStateException("no ps")
                    listOf(row(10))
                })

            eventually { assertTrue(window.item(10) != null, "listed after the failure") }
            assertTrue(
                log.lines.any { it.first == Level.WARNING && it.second == "Listing the child processes failed" },
                "logged: ${log.lines}",
            )
        }
    }

    @Test
    fun `columns show formatted values, numbers sort numerically and align right, empty shows the placeholder`(
        robot: FxRobot,
    ) {
        val mib = 1024L * 1024
        val ten =
            processRow(10, executable = "sleep")
                .copy(uptime = 25.hours, cpuTime = 5.seconds, cpuPercent = null, rss = (12.3 * mib).toLong())
        val nine =
            processRow(9, label = "Terminal 1").copy(
                project = "app",
                uptime = 1.hours + 1.minutes + 5.seconds,
                cpuTime = 2.minutes + 3.seconds,
                cpuPercent = 12.34,
                rss = 9 * mib,
            )
        val rows = AtomicReference(listOf(ten, nine))
        val window = window(robot, snapshot = { rows.get() })
        val table = window.processes.view
        eventually { assertEquals(2, window.items().size) }

        robot.interact {
            assertEquals(
                listOf("Process", "Executable", "Folder", "PID", "Uptime", "CPU %", "CPU time", "Memory"),
                table.columns.map { it.text },
            )
            assertEquals(listOf(200.0, 120.0, 140.0, 80.0, 90.0, 70.0, 90.0, 100.0), table.columns.map { it.prefWidth })
        }
        eventually {
            assertEquals(
                listOf("Terminal 1", "bash", "app", "9", "1:01:05", "12.3", "0:02:03", "9.0 MiB"),
                cellTexts(robot, 9),
            )
            assertEquals(
                listOf("sleep", "sleep", "", "10", "1 1:00:00", "", "0:00:05", "12.3 MiB"),
                cellTexts(robot, 10),
            )
        }
        robot.interact {
            assertEquals(9L, cells(robot, 9)[3].item, "the cell holds its value")
            val alignments = cells(robot, 9).map { it.alignment }
            assertEquals(List(3) { false } + List(5) { true }, alignments.map { it == Pos.CENTER_RIGHT })
        }

        // As text, "12.3 MiB" would come before "9.0 MiB" ascending, and "9" before "10" descending.
        robot.interact { table.sortOrder.setAll(table.columns[7]) }
        robot.interact { assertEquals(listOf(9L, 10L), (0..1).map { table.getTreeItem(it).value.pid }) }
        robot.interact {
            table.columns[3].sortType = TreeTableColumn.SortType.DESCENDING
            table.sortOrder.setAll(table.columns[3])
        }
        robot.interact { assertEquals(listOf(10L, 9L), (0..1).map { table.getTreeItem(it).value.pid }) }

        rows.set(emptyList())

        eventually { assertTrue(window.items().isEmpty()) }
        eventually {
            val placeholder = fx { table.placeholder as? Label }
            assertEquals("No child processes running", fx { placeholder?.text })
            assertTrue(fx { placeholder?.scene != null && placeholder.parent.isVisible }, "the placeholder shows")
        }
    }

    @Test
    fun `Shortcut+W closes the window and ends its refresh and its recorder listener`(robot: FxRobot) {
        val executors = CopyOnWriteArrayList<ScheduledExecutorService>()
        val snapshots = AtomicInteger()
        val window =
            window(
                robot,
                snapshot = {
                    snapshots.incrementAndGet()
                    emptyList()
                },
                executor = { Executors.newSingleThreadScheduledExecutor().also { executors += it } },
            )
        eventually { assertTrue(snapshots.get() >= 2, "refreshing") }
        assertEquals(1, recorder.listenerCount)

        robot.interact {
            Event.fireEvent(
                window.stage.scene.root,
                KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.W, false, !mac(), false, mac()),
            )
        }

        robot.interact { assertFalse(window.stage.isShowing) }
        assertTrue(executors.single().isShutdown, "the refresh stopped")
        assertEquals(0, recorder.listenerCount)
    }

    @Test
    fun `the stop dialog is owned by the window, asks the stop question, and Cancel is default with the focus`(
        robot: FxRobot,
    ) {
        val window = window(robot)
        val row = processRow(42, label = "Terminal 1")
        lateinit var cancel: Button
        lateinit var stop: Button
        val alert =
            fx {
                stopAlert(window.stage, row, 2).also {
                    cancel = it.dialogPane.lookupButton(ButtonType.CANCEL) as Button
                    stop =
                        it.dialogPane.lookupButton(
                            it.dialogPane.buttonTypes.first { type ->
                                type != ButtonType.CANCEL
                            },
                        ) as Button
                    it.show()
                }
            }
        try {
            robot.interact {
                assertEquals("Stop Process", alert.title)
                assertNull(alert.headerText)
                assertSame(window.stage, alert.owner)
                assertEquals(stopQuestion(row, 2), alert.contentText)
                assertEquals("Stop", stop.text)
                assertTrue(cancel.isDefaultButton)
                assertFalse(stop.isDefaultButton)
            }
            eventually { assertTrue(fx { cancel.isFocused }, "Cancel has the focus") }
        } finally {
            robot.interact { alert.close() }
        }
    }
}
