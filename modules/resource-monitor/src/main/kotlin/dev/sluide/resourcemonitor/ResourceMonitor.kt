package dev.sluide.resourcemonitor

import dev.sluide.resourcemonitor.processes.ProcessSnapshotter
import dev.sluide.resourcemonitor.processes.registeredLabelOf
import dev.sluide.resourcemonitor.sampling.ResourceRecorder
import dev.sluide.resourcemonitor.ui.ResourceMonitorWindow
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component

/**
 * The Resource Monitor of the Help menu (ADR 0202): it owns the recorder of the JVM's CPU, memory, threads and GC time,
 * which runs from the app's start to its stop and keeps the last 3 hours in memory, and the one window that shows it
 * with Thoreau's child processes.
 */
@Component
class ResourceMonitor internal constructor(
    internal val recorder: ResourceRecorder,
) {
    @Autowired
    constructor() : this(ResourceRecorder())

    /** The open window, `null` while none is open. */
    internal var window: ResourceMonitorWindow? = null
        private set

    /** Starts recording; called once the app has started. */
    fun startRecorder() = recorder.start()

    /** Opens the Resource Monitor window, or brings the open one to the front. FX thread only. */
    fun show() {
        val open = window
        if (open != null) {
            open.toFront()
            return
        }
        // A snapshotter per window: its CPU % compare each snapshot with the window's previous one.
        val snapshotter = ProcessSnapshotter(labelOf = ::registeredLabelOf)
        window =
            ResourceMonitorWindow(recorder, snapshotter::snapshot).also { created ->
                created.onClosed = { if (window === created) window = null }
                created.show()
            }
    }

    /** Closes the window and stops recording; called on the FX thread when the app stops. */
    fun stop() {
        window?.close()
        recorder.stop()
    }
}
