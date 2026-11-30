package dev.sluide.resourcemonitor

import dev.sluide.resourcemonitor.sampling.ResourceRecorder
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component

/**
 * The Resource Monitor of the Help menu: it owns the recorder of the JVM's CPU, memory, threads and GC time, which runs
 * from the app's start to its stop and keeps the last 3 hours in memory.
 */
@Component
class ResourceMonitor internal constructor(
    internal val recorder: ResourceRecorder,
) {
    @Autowired
    constructor() : this(ResourceRecorder())

    /** Starts recording; called once the app has started. */
    fun startRecorder() = recorder.start()

    /** Stops recording; called when the app stops. */
    fun stop() = recorder.stop()
}
