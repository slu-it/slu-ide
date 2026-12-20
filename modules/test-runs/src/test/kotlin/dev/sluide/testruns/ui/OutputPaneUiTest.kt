package dev.sluide.testruns.ui

import javafx.beans.property.SimpleStringProperty
import javafx.collections.FXCollections
import javafx.event.Event
import javafx.event.EventType
import javafx.geometry.Orientation
import javafx.geometry.Point2D
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.ScrollBar
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.ScrollEvent
import javafx.scene.layout.StackPane
import javafx.scene.text.Text
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration.Companion.seconds

// UI tests: the pane is a RichTextFX area; what it shows, its link styles, clicks, keys and scrolling need a scene.
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class OutputPaneUiTest {
    private val opened = mutableListOf<String>()
    private val files = mapOf("src/lib.rs" to Path.of("/work/demo/src/lib.rs"))
    private lateinit var pane: OutputPane
    private val log = FXCollections.observableArrayList<String>()

    @Start
    fun start(stage: Stage) {
        pane = OutputPane({ files[it] }) { file, line -> opened += "$file:$line" }
        stage.scene = Scene(StackPane(pane.node), 600.0, 200.0)
        stage.show()
    }

    private fun <T> onFx(read: () -> T): T = WaitForAsyncUtils.asyncFx<T> { read() }.get()

    private fun shown(): String = onFx { pane.area.text }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (!onFx(condition)) {
            if (System.nanoTime() > deadline) fail("timed out")
            Thread.sleep(20)
        }
    }

    /** The style classes of the text at [offset] of the area. */
    private fun stylesAt(offset: Int): Collection<String> =
        onFx {
            assertTrue(offset < pane.area.length, "$offset beyond the text \"${pane.area.text}\"")
            pane.area.getStyleOfChar(offset)
        }

    /** The text node of the area's cells that shows the scene point, which a pointer there would hit. */
    private fun textAt(
        sceneX: Double,
        sceneY: Double,
    ): Node =
        pane.area
            .lookupAll(".text")
            .filterIsInstance<Text>()
            .firstOrNull { it.localToScene(it.boundsInLocal).contains(sceneX, sceneY) } ?: fail("no text there")

    /**
     * A press, release and click with [button] at the middle of the character at [offset], fired at the text a pointer
     * would hit; one not [still] moved between the press and the release.
     */
    private fun clickAt(
        robot: FxRobot,
        offset: Int,
        shift: Boolean = false,
        button: MouseButton = MouseButton.PRIMARY,
        still: Boolean = true,
    ) = robot.interact { clickAt(offset, shift, button, still) }

    /** [clickAt] on the FX thread, to fire with other events in one step. */
    private fun clickAt(
        offset: Int,
        shift: Boolean = false,
        button: MouseButton = MouseButton.PRIMARY,
        still: Boolean = true,
    ) {
        assertTrue(offset < pane.area.length, "$offset beyond the text \"${pane.area.text}\"")
        val (scene, screen) = middleOf(offset)
        val target = textAt(scene.x, scene.y)
        for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            Event.fireEvent(target, mouse(type, scene, screen, shift, button, still))
        }
    }

    /** The pointer moves over the middle of the character at [offset]. */
    private fun moveTo(
        robot: FxRobot,
        offset: Int,
    ) = robot.interact {
        val (scene, screen) = middleOf(offset)
        Event.fireEvent(textAt(scene.x, scene.y), mouse(MouseEvent.MOUSE_MOVED, scene, screen))
    }

    /** A click right of the end of [line], where no character is, fired at the deepest node a pointer there would hit. */
    private fun clickRightOf(
        robot: FxRobot,
        line: Int,
    ) = robot.interact {
        val lineEnd = pane.area.getAbsolutePosition(line, pane.area.getParagraphLength(line))
        val (last, _) = middleOf(lineEnd - 1)
        val scene = Point2D(pane.area.localToScene(pane.area.boundsInLocal).maxX - 30, last.y)
        val screen = pane.area.localToScreen(pane.area.sceneToLocal(scene))
        val target =
            pane.area
                .lookupAll("*")
                .last { it.isVisible && it.localToScene(it.boundsInLocal).contains(scene) }
        for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            Event.fireEvent(target, mouse(type, scene, screen))
        }
    }

    /** The scene and screen points at the middle of the character at [offset]. */
    private fun middleOf(offset: Int): Pair<Point2D, Point2D> {
        val screen = pane.area.getCharacterBoundsOnScreen(offset, offset + 1).get()
        val center = Point2D(screen.centerX, screen.centerY)
        return pane.area.localToScene(pane.area.screenToLocal(center)) to center
    }

    private fun mouse(
        type: EventType<MouseEvent>,
        scene: Point2D,
        screen: Point2D,
        shift: Boolean = false,
        button: MouseButton = MouseButton.PRIMARY,
        still: Boolean = true,
    ) = MouseEvent(
        type,
        scene.x,
        scene.y,
        screen.x,
        screen.y,
        if (type == MouseEvent.MOUSE_MOVED) MouseButton.NONE else button,
        if (type == MouseEvent.MOUSE_MOVED) 0 else 1,
        shift,
        false,
        false,
        false,
        type == MouseEvent.MOUSE_PRESSED && button == MouseButton.PRIMARY,
        false,
        type == MouseEvent.MOUSE_PRESSED && button == MouseButton.SECONDARY,
        false,
        false,
        still,
        null,
    )

    @Test
    fun `the log's lines are the paragraphs as lines come at the end, in between and leave at the start`(
        robot: FxRobot,
    ) {
        robot.interact {
            log.setAll("a", "b")
            pane.showLog(log)
        }
        assertEquals("a\nb", shown())

        robot.interact { log.addAll("c", "d") }
        assertEquals("a\nb\nc\nd", shown())

        robot.interact { log.add(0, "… dropped") }
        robot.interact { log.remove(1, 3) }
        assertEquals("… dropped\nc\nd", shown())

        robot.interact { log.add(2, "") }
        assertEquals("… dropped\nc\n\nd", shown())

        robot.interact { log.clear() }
        assertEquals("", shown())
        robot.interact { log.add("e") }
        assertEquals("e", shown())
    }

    @Test
    fun `a test's output is shown as it changes, and an empty one says No output`(robot: FxRobot) {
        assertFalse(onFx { pane.noOutput.isVisible }, "nothing shown yet")
        val output = SimpleStringProperty("")
        robot.interact { pane.showText(output) }
        assertTrue(onFx { pane.noOutput.isVisible })

        robot.interact { output.set("printed\npanicked") }

        assertEquals("printed\npanicked", shown())
        assertFalse(onFx { pane.noOutput.isVisible })

        robot.interact { log.setAll("log line") }
        robot.interact { pane.showLog(log) }
        robot.interact { output.set("later") }
        assertEquals("log line", shown(), "the log, no longer the test's output")
        assertFalse(onFx { pane.noOutput.isVisible })
    }

    @Test
    fun `places whose path resolves are underlined links, also in lines added later, other places plain text`(
        robot: FxRobot,
    ) {
        robot.interact {
            log.setAll("  --> src/lib.rs:38:9", "at other.rs:3")
            pane.showLog(log)
        }
        robot.interact { log.add("panicked at src/lib.rs:4:5:") }

        assertEquals(listOf("tests-link"), stylesAt(6).toList())
        assertEquals(listOf("tests-link"), stylesAt(20).toList())
        assertTrue(stylesAt(22).isEmpty(), "the next line")
        assertTrue(stylesAt(29).isEmpty(), "an unresolved path")
        val added = shown().indexOf("src/lib.rs:4:5")
        assertEquals(listOf("tests-link"), stylesAt(added).toList())
        assertTrue(stylesAt(shown().length - 1).isEmpty(), "the colon after the place")

        robot.interact { log.add("src/lib.rs:1 and src/lib.rs:2") }
        val second = shown().lastIndexOf("src/lib.rs:2")
        assertEquals(listOf("tests-link"), stylesAt(second).toList())
        assertTrue(stylesAt(second - 1).isEmpty(), "the space before the second place")
        assertEquals(listOf("tests-link"), stylesAt(shown().lastIndexOf("src/lib.rs:1")).toList())
    }

    @Test
    fun `the pointer is a hand over a link and a text cursor elsewhere`(robot: FxRobot) {
        robot.interact {
            log.setAll("  --> src/lib.rs:38:9 and other.rs:3")
            pane.showLog(log)
        }

        moveTo(robot, 10)
        assertEquals(Cursor.HAND, onFx { pane.area.cursor })
        moveTo(robot, 30)
        assertEquals(Cursor.TEXT, onFx { pane.area.cursor })
    }

    @Test
    fun `a click on a link opens its file at its line, not beside it, with another button, after a drag or a selection`(
        robot: FxRobot,
    ) {
        robot.interact {
            log.setAll("plain first line", "  --> src/lib.rs:38:9 and other.rs:3")
            pane.showLog(log)
        }
        // The link is on the second line, from its 7th character to the space after it.
        val start = "plain first line\n  --> ".length
        val end = start + "src/lib.rs:38:9".length

        clickAt(robot, start - 2)
        clickAt(robot, end)
        clickAt(robot, start + 24)
        clickRightOf(robot, 1)
        clickAt(robot, start + 4, button = MouseButton.SECONDARY)
        clickAt(robot, start + 4, still = false)
        assertEquals(emptyList(), opened)
        // Shift+click extends a selection up to the link, which selects rather than opens.
        robot.interact { pane.area.selectRange(0, 2) }
        clickAt(robot, start + 4, shift = true)
        assertTrue(onFx { pane.area.selection.length } > 0)
        assertEquals(emptyList(), opened)

        clickAt(robot, start)
        assertEquals(listOf("/work/demo/src/lib.rs:38"), opened)
    }

    @Test
    fun `Shortcut+C copies the selected text`(robot: FxRobot) {
        robot.interact {
            log.setAll("first line", "second line")
            pane.showLog(log)
            Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString("sentinel") })
            if (pane.area.length >= 17) pane.area.selectRange(6, 17)
        }

        robot.interact {
            Event.fireEvent(
                pane.area,
                KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.C, false, !isMac, false, isMac),
            )
        }

        assertEquals("line\nsecond", onFx { Clipboard.getSystemClipboard().string })
    }

    @Test
    fun `the log follows its end while scrolled there, stops as the user scrolls up and follows again at the end`(
        robot: FxRobot,
    ) {
        showLongLog(robot)
        robot.interact { log.addAll((101..120).map { "line $it" }) }
        waitUntil { pane.area.lastVisibleParToAllParIndex() == 119 }

        // Lines that come with the scroll, before the scroll is laid out, do not take the view back to the end.
        robot.interact {
            fireAtText(notch(400.0))
            log.addAll((121..130).map { "line $it" })
        }
        val scrolledTo = onFx { pane.area.lastVisibleParToAllParIndex() }
        assertTrue(scrolledTo < 119, "scrolled up to $scrolledTo")
        robot.interact { log.addAll((131..140).map { "line $it" }) }
        assertEquals(scrolledTo, onFx { pane.area.lastVisibleParToAllParIndex() })

        robot.interact { fireAtText(notch(-100_000.0)) }
        waitUntil { pane.area.lastVisibleParToAllParIndex() == 139 }
        robot.interact { log.addAll((141..150).map { "line $it" }) }
        waitUntil { pane.area.lastVisibleParToAllParIndex() == 149 }
    }

    @Test
    fun `the selection and the caret stay on their text as lines come at the end and leave at the start`(
        robot: FxRobot,
    ) {
        robot.interact {
            log.setAll("one", "two", "three")
            pane.showLog(log)
            pane.area.selectRange(4, 7)
        }

        robot.interact {
            log.addAll("four")
            log.removeAt(0)
        }

        assertEquals("two", onFx { pane.area.selectedText })
        assertEquals(3, onFx { pane.area.caretPosition })
    }

    @Test
    fun `showing the shown log again keeps where it is scrolled to, after a test's output it shows the log anew`(
        robot: FxRobot,
    ) {
        showLongLog(robot)
        robot.interact { fireAtText(notch(400.0)) }
        val scrolledTo = onFx { pane.area.lastVisibleParToAllParIndex() }
        assertTrue(scrolledTo < 99, "scrolled up to $scrolledTo")

        robot.interact { pane.showLog(log) }
        assertEquals(scrolledTo, onFx { pane.area.lastVisibleParToAllParIndex() })

        robot.interact {
            pane.showText(SimpleStringProperty("own output"))
            pane.showLog(log)
        }
        waitUntil { pane.area.lastVisibleParToAllParIndex() == 99 }
        assertEquals("line 1", onFx { pane.area.getParagraph(0).text })
    }

    @Test
    fun `a scroll down or sideways and a click in the text keep following`(robot: FxRobot) {
        showLongLog(robot)

        // Each with a line that comes before the deferred check of the scroll.
        robot.interact {
            fireAtText(notch(-40.0))
            log.add("line 101")
        }
        robot.interact {
            fireAtText(notch(0.0))
            log.add("line 102")
        }
        robot.interact {
            clickAt(pane.area.getAbsolutePosition(95, 2))
            log.add("line 103")
        }

        waitUntil { pane.area.lastVisibleParToAllParIndex() == 102 }
    }

    @Test
    fun `a test's output is shown from its start, also after the log was shown at its end`(robot: FxRobot) {
        showLongLog(robot)

        robot.interact { pane.showText(SimpleStringProperty((1..100).joinToString("\n") { "output $it" })) }

        assertEquals(0, onFx { pane.area.firstVisibleParToAllParIndex() })
    }

    @Test
    fun `typing and undo change nothing in the read-only output`(robot: FxRobot) {
        robot.interact {
            log.setAll("first line")
            pane.showLog(log)
        }

        robot.interact {
            Event.fireEvent(
                pane.area,
                KeyEvent(KeyEvent.KEY_TYPED, "x", "x", KeyCode.UNDEFINED, false, false, false, false),
            )
            Event.fireEvent(pane.area, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.Z, false, !isMac, false, isMac))
        }

        assertEquals("first line", shown())
    }

    @Test
    fun `a disposed pane no longer follows its log`(robot: FxRobot) {
        robot.interact {
            log.setAll("first line")
            pane.showLog(log)
        }

        robot.interact {
            pane.dispose()
            log.add("second line")
        }

        assertEquals("first line", shown())
    }

    @ParameterizedTest
    @ValueSource(strings = ["mouse release", "Shortcut+C"])
    fun `a mouse release or any key with the end shown follows again`(
        input: String,
        robot: FxRobot,
    ) {
        showLongLog(robot)
        robot.interact { fireAtText(notch(400.0)) }
        // What a drag selection's auto-scroll does: it shows the end without a scroll event.
        robot.interact { pane.area.showParagraphAtBottom(99) }

        robot.interact {
            if (input == "mouse release") {
                val (scene, screen) = middleOf(pane.area.getAbsolutePosition(98, 2))
                Event.fireEvent(textAt(scene.x, scene.y), mouse(MouseEvent.MOUSE_RELEASED, scene, screen))
            } else {
                Event.fireEvent(
                    pane.area,
                    KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.C, false, !isMac, false, isMac),
                )
            }
        }
        robot.interact { log.addAll((101..110).map { "line $it" }) }

        waitUntil { pane.area.lastVisibleParToAllParIndex() == 109 }
    }

    @ParameterizedTest
    @EnumSource(names = ["UP", "PAGE_UP", "HOME"])
    fun `a key that scrolls up stops following at once`(
        key: KeyCode,
        robot: FxRobot,
    ) {
        showLongLog(robot)

        robot.interact {
            Event.fireEvent(pane.area, keyPressed(key))
            log.addAll((101..110).map { "line $it" })
        }

        assertTrue(onFx { pane.area.lastVisibleParToAllParIndex() } < 109, "still at the end")
    }

    @ParameterizedTest
    @EnumSource(names = ["DOWN", "PAGE_DOWN", "END"])
    fun `a key that scrolls down follows again once it shows the end`(
        key: KeyCode,
        robot: FxRobot,
    ) {
        showLongLog(robot)
        robot.interact { fireAtText(notch(400.0)) }

        robot.interact {
            // What the key would do: the test does not depend on the area's own key handling.
            pane.area.showParagraphAtBottom(99)
            Event.fireEvent(pane.area, keyPressed(key))
        }
        robot.interact { log.addAll((101..110).map { "line $it" }) }

        waitUntil { pane.area.lastVisibleParToAllParIndex() == 109 }
    }

    @Test
    fun `dragging the scroll bar stops following, releasing it at the end follows again`(robot: FxRobot) {
        showLongLog(robot)
        val bar =
            onFx {
                pane.node
                    .lookupAll(".scroll-bar")
                    .filterIsInstance<ScrollBar>()
                    .single { it.orientation == Orientation.VERTICAL }
            }

        robot.interact {
            fireAtThumb(bar, MouseEvent.MOUSE_PRESSED)
            bar.value = 0.0
            log.addAll((101..110).map { "line $it" })
        }
        assertEquals(0, onFx { pane.area.firstVisibleParToAllParIndex() })

        robot.interact {
            bar.value = bar.max
            fireAtThumb(bar, MouseEvent.MOUSE_RELEASED)
        }
        robot.interact { log.addAll((111..120).map { "line $it" }) }
        waitUntil { pane.area.lastVisibleParToAllParIndex() == 119 }
    }

    /** Shows a log of 100 lines, scrolled to its end. */
    private fun showLongLog(robot: FxRobot) {
        robot.interact {
            log.setAll((1..100).map { "line $it" })
            pane.showLog(log)
        }
        waitUntil { pane.area.lastVisibleParToAllParIndex() == 99 }
    }

    /** Fires [event] at the text a pointer at the area's left middle would hit. */
    private fun fireAtText(event: Event) {
        val bounds = pane.area.localToScene(pane.area.boundsInLocal)
        Event.fireEvent(textAt(bounds.minX + 10, bounds.centerY), event)
    }

    private fun fireAtThumb(
        bar: ScrollBar,
        type: EventType<MouseEvent>,
    ) {
        val thumb = bar.lookup(".thumb") ?: fail("no thumb")
        val scene = thumb.localToScene(thumb.boundsInLocal)
        val screen = thumb.localToScreen(thumb.boundsInLocal)
        Event.fireEvent(
            thumb,
            mouse(type, Point2D(scene.centerX, scene.centerY), Point2D(screen.centerX, screen.centerY)),
        )
    }

    private fun keyPressed(key: KeyCode) = KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false)

    /** A wheel scroll of [deltaY] pixels, up for a positive one. */
    private fun notch(deltaY: Double): ScrollEvent =
        ScrollEvent(
            ScrollEvent.SCROLL,
            100.0,
            100.0,
            100.0,
            100.0,
            false,
            false,
            false,
            false,
            false,
            false,
            0.0,
            deltaY,
            0.0,
            deltaY,
            ScrollEvent.HorizontalTextScrollUnits.NONE,
            0.0,
            ScrollEvent.VerticalTextScrollUnits.LINES,
            deltaY / 40,
            0,
            null,
        )

    private val isMac = System.getProperty("os.name").lowercase().startsWith("mac")
}
