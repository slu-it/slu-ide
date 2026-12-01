package dev.sluide.editors.core.code

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.StyledRange
import javafx.scene.Scene
import javafx.scene.control.Label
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
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Very long lines in a real [CodeView] (ADR 0199): the span budget per line and soft wrap held off while a line is
 * too long. The time limits keep a margin of 10x over the times measured in the sandbox (`docs/testing.md`,
 * "Portability"). Needs a display, see the `uiTest` Gradle task.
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
                    view =
                        CodeView(file, CoreHighlighters.json, highlightPause = Duration.ofMillis(1)) { results += it }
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

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get(5, TimeUnit.SECONDS)

    private fun longLineMessage(robot: FxRobot): String? =
        robot
            .lookup(".long-line-banner .label")
            .queryAllAs(Label::class.java)
            .singleOrNull()
            ?.text

    @Test
    fun `soft wrap is off while a line has more than 20,000 characters, with a banner naming the first while on`(
        robot: FxRobot,
    ) {
        val text = "short\n" + "x".repeat(30_000) + "\nend\n" + "y".repeat(25_000) + "\n"
        val file = dir.resolve("long.txt").apply { writeText(text) }
        lateinit var view: CodeView
        robot.interact {
            view = CodeView(file, null)
            view.softWrap.wrapping.set(true)
            container.children.setAll(view.node)
        }

        assertFalse(view.area.isWrapText)
        assertTrue(view.softWrap.wrapping.get(), "the switch stays on")
        assertEquals("Soft wrap is off in this file: line 2 has 30,000 characters.", longLineMessage(robot))

        robot.interact { view.softWrap.wrapping.set(false) }
        assertNull(longLineMessage(robot))
        robot.interact { view.softWrap.wrapping.set(true) }
        assertEquals("Soft wrap is off in this file: line 2 has 30,000 characters.", longLineMessage(robot))

        // An edit of the second long line, before edits pause: the banner keeps naming the first.
        var message: String? = null
        robot.interact {
            view.area.insertText(text.indexOf('y'), "z")
            message = longLineMessage(robot)
        }
        assertEquals("Soft wrap is off in this file: line 2 has 30,000 characters.", message)

        robot.interact { view.area.deleteText(6, 6 + 10_001) }
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) {
            fx { longLineMessage(robot) } == "Soft wrap is off in this file: line 4 has 25,001 characters."
        }
        assertFalse(view.area.isWrapText)

        robot.interact {
            val start = view.area.text.indexOf('z')
            view.area.deleteText(start, start + 5_002)
        }
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) { fx { view.area.isWrapText } }
        assertNull(longLineMessage(robot))
    }

    @Test
    fun `pasting a line of more than 20,000 characters into a wrapped view unwraps it before it is laid out`(
        robot: FxRobot,
    ) {
        val file = dir.resolve("short.txt").apply { writeText("a\nb\n") }
        lateinit var view: CodeView
        robot.interact {
            view = CodeView(file, null)
            view.softWrap.wrapping.set(true)
            container.children.setAll(view.node)
        }
        assertTrue(view.area.isWrapText)

        var wrapped = true
        robot.interact {
            view.area.insertText(2, "y".repeat(25_000))
            wrapped = view.area.isWrapText
        }

        assertFalse(wrapped)
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) {
            fx { longLineMessage(robot) } == "Soft wrap is off in this file: line 2 has 25,001 characters."
        }
    }

    /** A view of [text] in the scene, with the soft-wrap switch on. */
    private fun wrappedView(
        robot: FxRobot,
        text: String,
    ): CodeView {
        val file = dir.resolve("view${text.length}.txt").apply { writeText(text) }
        lateinit var view: CodeView
        robot.interact {
            view = CodeView(file, null)
            view.softWrap.wrapping.set(true)
            container.children.setAll(view.node)
        }
        return view
    }

    @Test
    fun `a disposed view no longer follows the text, nor its banner the switch`(robot: FxRobot) {
        val short = wrappedView(robot, "a\nb\n")
        var wrapped = false
        robot.interact {
            short.dispose()
            short.area.insertText(2, "y".repeat(25_000))
            wrapped = short.area.isWrapText
        }
        assertTrue(wrapped, "a line made after dispose holds nothing off")

        val long = wrappedView(robot, "x".repeat(25_000) + "\nb\n")
        assertEquals("Soft wrap is off in this file: line 1 has 25,000 characters.", longLineMessage(robot))
        robot.interact {
            long.dispose()
            long.softWrap.wrapping.set(false)
        }
        assertEquals("Soft wrap is off in this file: line 1 has 25,000 characters.", longLineMessage(robot))
    }

    private companion object {
        /** Opening the 2 MiB line took about 1 s in the sandbox. */
        const val OPEN_LIMIT = 10_000L

        /** Each step on the 2 MiB line took at most about 340 ms in the sandbox (typing), the overlay about 280 ms. */
        const val STEP_LIMIT = 3_500L
    }
}
