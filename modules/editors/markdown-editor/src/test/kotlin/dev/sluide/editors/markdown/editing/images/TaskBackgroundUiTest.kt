package dev.sluide.editors.markdown.editing.images

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.backgroundtasks.NamedThreads
import javafx.application.Platform
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [TaskBackground] on the real [BackgroundTasks] and a worker thread: the result goes to the FX thread, a cancelled
 * run gives none, a failed one gives none and leaves the worker alive. Needs the toolkit (`Platform.runLater`).
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class TaskBackgroundUiTest {
    private val executor = NamedThreads.single("task-background-test")
    private val tasks = BackgroundTasks()
    private val background = TaskBackground(tasks, executor)

    @Start
    fun start(stage: Stage) {}

    @AfterEach
    fun close() {
        executor.shutdown()
    }

    /** A run after the others on the same worker: when its result is in, the earlier results had their turn. */
    private fun barrier() {
        val latch = CountDownLatch(1)
        background.run("barrier", false, { }) { latch.countDown() }
        assertTrue(latch.await(10, TimeUnit.SECONDS), "the barrier run ended")
    }

    @Test
    fun `the work runs off the FX thread and its result arrives on it`() {
        val seen = CopyOnWriteArrayList<String>()
        val latch = CountDownLatch(1)

        background.run(
            "work",
            false,
            {
                seen += "work fx=${Platform.isFxApplicationThread()}"
                42
            },
        ) {
            seen += "done fx=${Platform.isFxApplicationThread()} result=$it"
            latch.countDown()
        }

        assertTrue(latch.await(10, TimeUnit.SECONDS))
        assertEquals(listOf("work fx=false", "done fx=true result=42"), seen)
    }

    @Test
    fun `a run that is cancelled sees it and gives no result`() {
        val done = CopyOnWriteArrayList<Int>()
        val finished = CopyOnWriteArrayList<String>()
        val started = CountDownLatch(1)

        background.run(
            "slow",
            true,
            { cancelled ->
                started.countDown()
                while (!cancelled()) Thread.sleep(10)
                1
            },
            { finished += "finished" },
        ) { done += it }
        assertTrue(started.await(10, TimeUnit.SECONDS))
        // The task row shows after half a second; its cancel button is the task's cancel.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { tasks.shown.isNotEmpty() }.get()
        }
        WaitForAsyncUtils.asyncFx { tasks.shown.single().cancel() }.get()
        barrier()

        assertEquals(emptyList(), done)
        assertEquals(listOf("finished"), finished, "finished runs although the result does not")
    }

    @Test
    fun `a run that is not cancellable has no cancel to press`() {
        val release = CountDownLatch(1)
        val done = CountDownLatch(1)
        background.run("held", false, { release.await(10, TimeUnit.SECONDS) }) { done.countDown() }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { tasks.shown.isNotEmpty() }.get()
        }

        assertEquals(false, WaitForAsyncUtils.asyncFx<Boolean> { tasks.shown.single().cancellable }.get())
        release.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
    }

    @Test
    fun `a failing run gives no result and the worker goes on`() {
        val done = CopyOnWriteArrayList<Int>()
        val finished = CopyOnWriteArrayList<String>()
        // The failure is logged by the task (ERROR, ADR 0060); the worker must survive it.
        background.run(
            "fails",
            false,
            {
                check(false) { "boom" }
                1
            },
            { finished += "finished" },
        ) { done += it }
        barrier()

        assertEquals(emptyList(), done)
        assertEquals(listOf("finished"), finished, "finished runs although the work failed")
    }

    private fun shownEmpty() = WaitForAsyncUtils.asyncFx<Boolean> { tasks.shown.isEmpty() }.get()

    private fun awaitShown() =
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { tasks.shown.isNotEmpty() }.get()
        }

    @Test
    fun `the task row of a finished run goes away`() {
        val release = CountDownLatch(1)
        background.run("long", false, { release.await(10, TimeUnit.SECONDS) }) {}
        awaitShown()

        release.countDown()

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { shownEmpty() }
    }

    @Test
    fun `the task row of a failed run goes away`() {
        val release = CountDownLatch(1)
        background.run(
            "long failing",
            false,
            {
                release.await(10, TimeUnit.SECONDS)
                check(false) { "boom" }
                1
            },
        ) {}
        awaitShown()

        release.countDown()

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { shownEmpty() }
    }
}
