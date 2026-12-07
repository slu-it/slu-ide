package dev.sluide.editors.markdown.editing.images

import dev.sluide.backgroundtasks.BackgroundTasks
import javafx.application.Platform
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The [Background] of a window: each run is a [BackgroundTasks] task (logged, shown after 0.5 s with a cancel button
 * when [Background.run] says cancellable, ADR 0060, 0061) on [executor], whose result goes to the FX thread. A failure
 * ends the task as failed and gives no result.
 */
internal class TaskBackground(
    private val tasks: BackgroundTasks,
    private val executor: ExecutorService,
) : Background {
    override fun <T> run(
        name: String,
        cancellable: Boolean,
        work: (cancelled: () -> Boolean) -> T,
        finished: () -> Unit,
        done: (T) -> Unit,
    ) {
        val cancelled = AtomicBoolean()
        val task = tasks.start(name, if (cancellable) ({ cancelled.set(true) }) else null)
        executor.execute {
            val result =
                try {
                    work { cancelled.get() }
                } catch (t: Throwable) {
                    task.failed(t)
                    Platform.runLater(finished)
                    return@execute
                }
            task.close()
            Platform.runLater {
                if (!cancelled.get()) done(result)
                finished()
            }
        }
    }
}
