package dev.sluide.resourcemonitor.ui

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.resourcemonitor.processes.ProcessRow
import dev.sluide.resourcemonitor.processes.ProcessStopper
import dev.sluide.resourcemonitor.sampling.ResourceRecorder
import javafx.application.Platform
import javafx.geometry.Dimension2D
import javafx.geometry.Orientation
import javafx.geometry.Rectangle2D
import javafx.scene.Scene
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.scene.control.SplitPane
import javafx.scene.control.ToggleButton
import javafx.scene.control.ToggleGroup
import javafx.scene.control.ToolBar
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import javafx.scene.layout.ColumnConstraints
import javafx.scene.layout.GridPane
import javafx.scene.layout.Priority
import javafx.scene.layout.RowConstraints
import javafx.scene.layout.VBox
import javafx.stage.Screen
import javafx.stage.Stage
import javafx.stage.Window
import java.time.Instant
import java.util.Optional
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val log = System.getLogger(ResourceMonitorWindow::class.java.name)

/**
 * The Resource Monitor window (ADR 0202): an own stage without owner with the charts of [recorder]'s samples over a
 * span and the tree of Thoreau's child processes. While it shows, each new sample redraws the charts and the table
 * takes a [snapshot] every [refreshInterval] on its own thread; closing it ends both. Used on the FX thread.
 */
internal class ResourceMonitorWindow(
    private val recorder: ResourceRecorder,
    /** Thoreau's child processes now; one function per window, as its CPU % compare with its previous call. */
    private val snapshot: (Instant) -> List<ProcessRow>,
    private val stopProcess: (pid: Long, start: Instant?) -> Unit = ProcessStopper()::stop,
    private val refreshInterval: Duration = 2.seconds,
    private val executor: () -> ScheduledExecutorService = { NamedThreads.scheduled("sluide-resource-monitor") },
    private val clock: () -> Instant = Instant::now,
) {
    /** Asks whether to stop a process with its descendants; tests replace it, since a real dialog blocks. */
    internal var confirmStop: (row: ProcessRow, childCount: Int) -> Boolean = { row, childCount ->
        stopConfirmed(stopAlert(stage, row, childCount).showAndWait())
    }

    /** Called once the window has closed. */
    var onClosed: () -> Unit = {}

    private var span = Span.TEN_MINUTES
    private var listener: AutoCloseable? = null
    private var refresher: ScheduledExecutorService? = null

    internal val cpu = ResourceChart("CPU (% of all cores)")
    internal val memory = ResourceChart("Memory (MiB)")
    internal val threads = ResourceChart("Threads")
    internal val gc = ResourceChart("GC time (% of interval)")

    internal val processes = ProcessTable(::stop)

    internal val spanToggles =
        Span.entries.map { each ->
            ToggleButton(each.label).apply {
                userData = each
                isFocusTraversable = false
            }
        }

    internal val stage: Stage = createStage()

    fun show() = stage.show()

    /** Brings the open window to the front, out of the dock or taskbar if it is iconified. */
    fun toFront() {
        stage.isIconified = false
        stage.toFront()
    }

    fun close() = stage.close()

    private fun createStage(): Stage {
        val toggles = ToggleGroup()
        spanToggles.forEach { it.toggleGroup = toggles }
        toggles.selectToggle(spanToggles.first { it.userData == span })
        toggles.selectedToggleProperty().subscribe { old, new ->
            // A span is always selected: clicking the selected button keeps it.
            if (new == null) {
                toggles.selectToggle(old)
            } else {
                span = new.userData as Span
                redraw()
            }
        }
        val grid =
            GridPane().apply {
                add(cpu.chart, 0, 0)
                add(memory.chart, 1, 0)
                add(threads.chart, 0, 1)
                add(gc.chart, 1, 1)
                repeat(2) {
                    columnConstraints += ColumnConstraints().apply { percentWidth = 50.0 }
                    rowConstraints += RowConstraints().apply { percentHeight = 50.0 }
                }
            }
        val split =
            SplitPane(grid, processes.view).apply {
                orientation = Orientation.VERTICAL
                setDividerPositions(CHARTS_SHARE)
            }
        VBox.setVgrow(split, Priority.ALWAYS)
        val content =
            VBox(ToolBar(*spanToggles.toTypedArray()), split).apply {
                styleClass += "resource-monitor"
                stylesheets += RESOURCE_MONITOR_CSS
            }
        return Stage().apply {
            title = "Resource Monitor"
            // Centred on the screen by the first show, as no position is set.
            val size = defaultSize(Screen.getPrimary().visualBounds)
            scene = Scene(content, size.width, size.height)
            scene.accelerators[CLOSE] = Runnable { close() }
            setOnShown { started() }
            setOnHidden {
                stopped()
                onClosed()
            }
        }
    }

    private fun started() {
        redraw()
        listener = recorder.addListener { Platform.runLater(::redraw) }
        refresher =
            executor().apply {
                scheduleWithFixedDelay(::refresh, 0, refreshInterval.inWholeMilliseconds, TimeUnit.MILLISECONDS)
            }
        // No focus request needed: the table is the only focus-traversable node (the toggles are not), so the scene
        // focuses it once the window has the focus.
    }

    private fun stopped() {
        listener?.close()
        listener = null
        refresher?.shutdown()
        refresher = null
    }

    private fun redraw() {
        val now = clock()
        // The whole history: whether it is older than the span decides where the time axis starts.
        val charts = chartsOf(recorder.history.window(Span.THREE_HOURS.duration, now), span.duration, now)
        cpu.show(charts.cpu, charts.time)
        memory.show(charts.memory, charts.time)
        threads.show(charts.threads, charts.time)
        gc.show(charts.gc, charts.time)
    }

    private fun refresh() {
        // A periodic task that throws is not run again, so nothing may escape.
        val rows =
            try {
                snapshot(clock())
            } catch (e: Exception) {
                log.log(System.Logger.Level.WARNING, "Listing the child processes failed", e)
                return
            }
        // After close, a snapshot still running posts one last apply to the closed window's table, which nobody sees.
        Platform.runLater { processes.apply(rows) }
    }

    private fun stop(
        row: ProcessRow,
        childCount: Int,
    ) {
        if (!confirmStop(row, childCount)) return
        // Blocks up to the stopper's grace; the row vanishes with the next refresh.
        NamedThreads.virtual("sluide-resource-monitor-stop") { stopProcess(row.pid, row.start) }
    }

    private companion object {
        const val CHARTS_SHARE = 0.6
        val CLOSE = KeyCodeCombination(KeyCode.W, KeyCombination.SHORTCUT_DOWN)
    }
}

/** Whether the answer to the stop question is Stop; a dismissed dialog counts as Cancel. */
internal fun stopConfirmed(answer: Optional<ButtonType>): Boolean =
    answer.orElse(ButtonType.CANCEL).buttonData == ButtonBar.ButtonData.OK_DONE

/** The window's size on opening: 1100×800, but at most 90 % of the [screen]'s visible width and height. */
internal fun defaultSize(screen: Rectangle2D): Dimension2D =
    Dimension2D(min(WIDTH, screen.width * SCREEN_SHARE), min(HEIGHT, screen.height * SCREEN_SHARE))

private const val WIDTH = 1100.0
private const val HEIGHT = 800.0
private const val SCREEN_SHARE = 0.9

/**
 * The question of Stop Process… for [row] with [childCount] descendants, owned by [owner]: Stop and Cancel, Cancel the
 * default button with the focus, since stopping loses unsaved work in the processes.
 */
internal fun stopAlert(
    owner: Window,
    row: ProcessRow,
    childCount: Int,
): Alert {
    val stop = ButtonType("Stop", ButtonBar.ButtonData.OK_DONE)
    val alert =
        Alert(Alert.AlertType.CONFIRMATION, stopQuestion(row, childCount), stop, ButtonType.CANCEL).apply {
            initOwner(owner)
            title = "Stop Process"
            headerText = null
        }
    (alert.dialogPane.lookupButton(stop) as Button).isDefaultButton = false
    // No focus request: ButtonBarSkin focuses the default button when it lays the buttons out (JavaFX 27), on every OS.
    (alert.dialogPane.lookupButton(ButtonType.CANCEL) as Button).isDefaultButton = true
    return alert
}

internal val RESOURCE_MONITOR_CSS: String =
    checkNotNull(ResourceMonitorWindow::class.java.getResource("/dev/sluide/resourcemonitor/resource-monitor.css"))
        .toExternalForm()
