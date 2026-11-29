package dev.sluide.fileviewers.code

import dev.sluide.fileviewers.Highlighters
import dev.sluide.fileviewers.StyledRange
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Very long lines in a real [CodeView] (ADR 0199): the span budget per line. The time limits keep a margin of 10x over
 * the times measured in the sandbox (`docs/testing.md`, "Portability"). Needs a display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class CodeViewLongLinesUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 1000.0, 600.0)
        stage.show()
    }

    /** How long [action] and laying out the view after it take on the FX thread, in milliseconds. */
    private fun timed(
        robot: FxRobot,
        action: () -> Unit,
    ): Long {
        val start = System.nanoTime()
        robot.interact {
            action()
            container.applyCss()
            container.layout()
        }
        return (System.nanoTime() - start) / 1_000_000
    }

    private fun spansOfFirstLine(view: CodeView): Int =
        view.area
            .getParagraph(0)
            .styleSpans.spanCount

    @Test
    fun `a 2 MiB line of minified JSON opens, takes the caret, a selection, typing and its highlighting in time`(
        robot: FxRobot,
    ) {
        val file = dir.resolve("minified.json").apply { writeText(minifiedJson(2 shl 20)) }
        val results = ConcurrentLinkedQueue<Runnable>()
        // Preemptively: without the budget, laying out the line does not end, and the test fails instead of hanging.
        assertTimeoutPreemptively(Duration.ofSeconds(120)) {
            lateinit var view: CodeView
            val open =
                timed(robot) {
                    view = CodeView(file, Highlighters.json, highlightPause = Duration.ofMillis(1)) { results += it }
                    container.children.setAll(view.node)
                }
            val area = view.area
            val middle = area.length / 2
            val caret = timed(robot) { area.moveTo(middle) }
            val select = timed(robot) { area.selectRange(middle, middle + 1000) }
            val type = timed(robot) { area.insertText(middle, "x") }
            WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS) { results.isNotEmpty() }
            val restyle = timed(robot) { results.poll().run() }

            val times = "open $open ms, caret $caret ms, select $select ms, type $type ms, restyle $restyle ms"
            assertEquals(MAX_SPANS_PER_LINE + 1, spansOfFirstLine(view), times)
            assertTrue(area.getStyleSpans(0, 3).any { it.style.isNotEmpty() }, "the start stays highlighted")
            assertTrue(
                area.getStyleSpans(area.length - 100, area.length).all { it.style.isEmpty() },
                "the end is plain",
            )
            assertTrue(open < OPEN_LIMIT && caret < STEP_LIMIT && select < STEP_LIMIT, times)
            assertTrue(type < STEP_LIMIT && restyle < STEP_LIMIT, times)
        }
    }

    @Test
    fun `an overlay past the 2000th span of a line adds no spans there, in time`(robot: FxRobot) {
        val file = dir.resolve("long.txt").apply { writeText("x".repeat(100_000)) }
        lateinit var view: CodeView
        robot.interact {
            view = CodeView(file, null)
            container.children.setAll(view.node)
        }
        // 3000 ranges of one character with a gap after each: 6001 spans without the budget.
        val ranges = List(3000) { StyledRange(1000 + 2 * it, 1001 + 2 * it, "layer-word") }

        val time = timed(robot) { view.extensible.overlay("word", ranges) }

        assertEquals(MAX_SPANS_PER_LINE + 1, spansOfFirstLine(view), "$time ms")
        assertEquals(
            listOf("layer-word"),
            view.area
                .getStyleSpans(2996, 2997)
                .single()
                .style,
        )
        assertTrue(
            view.area
                .getStyleSpans(4000, 4001)
                .single()
                .style
                .isEmpty(),
        )
        assertTrue(time < STEP_LIMIT, "$time ms")
    }

    private companion object {
        /** Opening the 2 MiB line took about 1 s in the sandbox. */
        const val OPEN_LIMIT = 10_000L

        /** Each step on the 2 MiB line took at most about 340 ms in the sandbox (typing), the overlay about 280 ms. */
        const val STEP_LIMIT = 3_500L
    }
}
