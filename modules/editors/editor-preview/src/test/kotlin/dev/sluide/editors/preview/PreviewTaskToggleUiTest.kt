package dev.sluide.editors.preview

import com.sun.javafx.scene.SceneHelper
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import javafx.scene.Scene
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Clicking a task box in the preview flips it in the source (`PreviewTaskToggle`, ADR 0214), and the page contract it
 * relies on (`sluide.taskBoxAt`, `sluide.sourceAt` on a box). Needs a display: the boxes are found by WebKit's hit
 * testing, the clicks are JavaFX mouse events at the web view, and the pointer is the page's computed style.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewTaskToggleUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    /** Released after each test, so that a held build never blocks the shared build thread for the next one. */
    private val release = CountDownLatch(1)

    @AfterEach
    fun releaseBuilds() = release.countDown()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 700.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    /** A fake preview whose page has the boxes of [TASKS] below the text, finding the task items of any text. */
    private fun taskPreview(togglesTasks: Boolean = true) =
        FakeLivePreview(togglesTasks = togglesTasks).apply {
            appendix = BOXES
            taskBoxOf = ::taskBoxIn
        }

    /** A live view of a file holding [text] with [preview] in [mode], its page loaded. */
    private fun open(
        robot: FxRobot,
        preview: FakeLivePreview = taskPreview(),
        text: String = TASKS,
        mode: PreviewMode = PreviewMode.SPLIT,
        live: Boolean = true,
        floor: Duration = Duration.ofMillis(50),
    ): PreviewFileView {
        val file = dir.resolve("a.prv").apply { writeText(text) }
        val view = fx { PreviewFileView(file, CoreHighlighters.json, preview, liveFloor = floor) }
        robot.interact {
            container.children.setAll(view.node)
            view.mode.set(mode)
            view.liveEnabled.set(live)
        }
        awaitPage(view, text)
        return view
    }

    private fun PreviewFileView.script(code: String): Any? = fx { webView.engine.executeScript(code) }

    /** The text the page shows (the fake's `<pre>` title), null while none. */
    private fun PreviewFileView.page(): Any? = script("(document.getElementById('text') || { title: null }).title")

    private fun awaitPage(
        view: PreviewFileView,
        text: String,
    ) = WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.page() == text && fx { view.pageIsCurrent() } }

    /** The centre of the element [id] in CSS pixels of the viewport. */
    private fun PreviewFileView.centre(id: String): Pair<Double, Double> {
        val answer =
            script(
                "(function () { var r = document.getElementById('$id').getBoundingClientRect();" +
                    " return (r.left + r.width / 2) + ',' + (r.top + r.height / 2); })()",
            ) as String
        val (x, y) = answer.split(',').map { it.toDouble() }
        return x to y
    }

    /** The web view's point of the element [id]'s centre, at its zoom. */
    private fun PreviewFileView.point(id: String): Pair<Double, Double> {
        val (x, y) = centre(id)
        val zoom = fx { webView.zoom }
        return x * zoom to y * zoom
    }

    /** Clicks the element [id] [clickCount] times with [button], at the web view's zoom. */
    private fun FxRobot.click(
        view: PreviewFileView,
        id: String,
        clickCount: Int = 1,
        button: MouseButton = MouseButton.PRIMARY,
        stillSincePress: Boolean = true,
    ) {
        val (x, y) = view.point(id)
        interact { view.clickAt(x, y, button, clickCount, stillSincePress) }
    }

    /** The clicks that go on from the web view to its parent, i.e. that nothing on the way consumed. */
    private fun FxRobot.passedOn(view: PreviewFileView): List<MouseEvent> {
        val passed = CopyOnWriteArrayList<MouseEvent>()
        interact { view.webView.parent.addEventHandler(MouseEvent.MOUSE_CLICKED) { passed += it } }
        return passed
    }

    private fun PreviewFileView.taskBoxAt(id: String): Any? {
        val (x, y) = centre(id)
        return script("sluide.taskBoxAt($x, $y)")
    }

    /** [taskBoxAt] of the element [id] after scrolling it into the viewport, where a point finds it. */
    private fun PreviewFileView.shownTaskBoxAt(id: String): Any? {
        script("document.getElementById('$id').scrollIntoView()")
        return taskBoxAt(id)
    }

    private fun PreviewFileView.sourceAt(id: String): Any? {
        val (x, y) = centre(id)
        return script("sluide.sourceAt($x, $y)")
    }

    @Test
    fun `the page names the line of the item whose box is under a point, the inner one when nested`(robot: FxRobot) {
        val view = open(robot)

        assertEquals(0, view.taskBoxAt("one"))
        assertEquals(1, view.taskBoxAt("two"))
        assertEquals(2, view.taskBoxAt("inner"))
        assertEquals(-1, view.taskBoxAt("loose"), "a checkbox outside a list item")
        assertEquals(-1, view.taskBoxAt("label"), "beside the box")
        assertEquals(-1, view.taskBoxAt("unnumbered"), "an item whose line is no number")
    }

    @Test
    fun `only the disabled box that starts its item counts as its task box`(robot: FxRobot) {
        val preview =
            taskPreview().apply {
                appendix = MIXED_BOXES
            }
        val view = open(robot, preview)

        assertEquals(-1, view.shownTaskBoxAt("enabled"), "an enabled box is raw HTML")
        assertEquals(-1, view.shownTaskBoxAt("late"), "a box after text")
        assertEquals(2, view.shownTaskBoxAt("first"))
        assertEquals(-1, view.shownTaskBoxAt("second"), "a box after another element's content")
        assertEquals(3, view.shownTaskBoxAt("loose"), "in the item's first paragraph")
        assertEquals(-1, view.shownTaskBoxAt("later"), "in a later paragraph")
        assertEquals(-1, view.shownTaskBoxAt("quoted"), "in a paragraph that is not the item's own")
        assertEquals(-1, view.shownTaskBoxAt("wrapped"), "in an element that is neither the item nor its paragraph")
        assertEquals(-1, view.shownTaskBoxAt("afterTag"), "after an element")
        assertEquals(-1, view.shownTaskBoxAt("afterText"), "in a paragraph that text precedes")
        assertEquals(-1, view.shownTaskBoxAt("afterTagInParagraph"), "after an element in the first paragraph")
        assertEquals(-1, view.shownTaskBoxAt("enabledInParagraph"), "an enabled box in the first paragraph")
        assertEquals(10, view.shownTaskBoxAt("outer"))
        assertEquals(
            -1,
            view.shownTaskBoxAt("rawInner"),
            "an item without its own line is no task item of the outer one",
        )
        view.script("document.getElementById('enabled').scrollIntoView()")
        val raw = view.sourceAt("enabled") as String?
        assertTrue(raw != null && raw.contains("\"line\":0"), "a raw box is no task box for the double-click: $raw")
    }

    @Test
    fun `the page knows no source place on a task box, so a double-click there jumps nowhere`(robot: FxRobot) {
        val view = open(robot)

        assertNull(view.sourceAt("one"))
        assertNotEquals(null, view.sourceAt("label"), "beside the box")
    }

    @Test
    fun `a click on a task box flips it in the source as one undo step, without saving`(robot: FxRobot) {
        val view = open(robot)
        val bubbled = robot.passedOn(view)

        robot.click(view, "two", button = MouseButton.SECONDARY)
        robot.click(view, "two", button = MouseButton.MIDDLE)
        assertEquals(TASKS, fx { view.source.text }, "only the primary button")

        robot.click(view, "two")
        assertEquals(TASKS.replace("[x] two", "[ ] two"), fx { view.source.text })
        awaitPage(view, TASKS.replace("[x] two", "[ ] two"))
        robot.click(view, "label")
        robot.click(view, "one")
        assertEquals(TASKS.replace("[x] two", "[ ] two").replace("[ ] one", "[x] one"), fx { view.source.text })

        assertEquals(
            listOf(MouseButton.SECONDARY, MouseButton.MIDDLE, MouseButton.PRIMARY),
            bubbled.map {
                it.button
            },
            "the click beside the box goes on",
        )
        assertTrue(fx { view.dirty.get() })
        assertEquals(TASKS, dir.resolve("a.prv").readText())
        robot.interact { view.sourceArea.undo() }
        assertEquals(TASKS.replace("[x] two", "[ ] two"), fx { view.source.text })
    }

    @Test
    fun `a click whose pointer moved since the press, a drag, flips nothing and goes on`(robot: FxRobot) {
        val view = open(robot)
        val passed = robot.passedOn(view)

        robot.click(view, "one", stillSincePress = false)

        assertEquals(TASKS, fx { view.source.text })
        assertEquals(1, passed.size)
    }

    @Test
    fun `the click of a press that opens the context menu flips nothing, the next plain one does`(robot: FxRobot) {
        val view = open(robot)
        val (x, y) = view.point("one")

        robot.interact {
            view.pressAt(x, y, popupTrigger = true)
            view.clickAt(x, y, clickCount = 1)
        }
        assertEquals(TASKS, fx { view.source.text })

        robot.interact {
            view.pressAt(x, y)
            view.clickAt(x, y, clickCount = 1)
        }
        assertEquals(TASKS.replace("[ ] one", "[x] one"), fx { view.source.text })
    }

    @Test
    fun `pressing, releasing and clicking a box flips it and leaves the focus in the source`(robot: FxRobot) {
        val view = open(robot)
        val (x, y) = view.point("one")
        robot.interact { view.sourceArea.requestFocus() }

        robot.interact {
            view.pressAt(x, y)
            view.releaseAt(x, y)
            view.clickAt(x, y, clickCount = 1)
        }

        assertEquals(TASKS.replace("[ ] one", "[x] one"), fx { view.source.text })
        assertSame(view.sourceArea, fx { container.scene.focusOwner })
    }

    @Test
    fun `the scene still makes the click of a box's press and release, and the focus stays`(robot: FxRobot) {
        val view = open(robot)
        val (x, y) = view.point("one")
        robot.interact { view.sourceArea.requestFocus() }

        robot.interact {
            // Not the robot: this is the one way through Scene.ClickGenerator without OS input (Event.fireEvent skips it).
            // Through the scene, as the toolkit hands it a real press and release: the scene, not the test, makes the
            // click (Scene.ClickGenerator), also of a press and release that a filter consumed.
            for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED)) {
                val scene = view.webView.localToScene(x, y)
                val screen = view.webView.localToScreen(x, y)
                SceneHelper.processMouseEvent(
                    container.scene,
                    MouseEvent(
                        type,
                        scene.x,
                        scene.y,
                        screen.x,
                        screen.y,
                        MouseButton.PRIMARY,
                        1,
                        false,
                        false,
                        false,
                        false,
                        type == MouseEvent.MOUSE_PRESSED,
                        false,
                        false,
                        false,
                        false,
                        true,
                        null,
                    ),
                )
            }
        }

        assertEquals(TASKS.replace("[ ] one", "[x] one"), fx { view.source.text })
        assertSame(view.sourceArea, fx { container.scene.focusOwner })
    }

    @Test
    fun `a press on the page's text, or on a box with another button or opening the menu, focuses the page`(
        robot: FxRobot,
    ) {
        val view = open(robot)

        fun focusAfter(press: () -> Unit): Any? {
            robot.interact { view.sourceArea.requestFocus() }
            robot.interact(press)
            return fx { container.scene.focusOwner }
        }
        val (textX, textY) = view.point("label")
        val (x, y) = view.point("one")

        assertSame(view.webView, focusAfter { view.pressAt(textX, textY) }, "the text")
        assertSame(view.webView, focusAfter { view.pressAt(x, y, MouseButton.SECONDARY) }, "another button")
        assertSame(view.webView, focusAfter { view.pressAt(x, y, popupTrigger = true) }, "the menu's gesture")
    }

    @Test
    fun `a press on a box of a preview that does not toggle tasks focuses the page`(robot: FxRobot) {
        val view = open(robot, taskPreview(togglesTasks = false))
        val (x, y) = view.point("one")
        robot.interact { view.sourceArea.requestFocus() }

        robot.interact { view.pressAt(x, y) }

        assertSame(view.webView, fx { container.scene.focusOwner })
    }

    @Test
    fun `a preview that does not toggle tasks leaves clicks on its boxes alone`(robot: FxRobot) {
        val view = open(robot, taskPreview(togglesTasks = false))
        val passed = robot.passedOn(view)

        robot.click(view, "one")

        assertEquals(TASKS, fx { view.source.text })
        assertEquals(1, passed.size)
    }

    @Test
    fun `a click on a locked source flips nothing`(robot: FxRobot) {
        val view = open(robot)
        val editors = mutableListOf<ExtensibleCodeEditor>()
        robot.interact {
            view.host = extending(editors)
            editors.single().lock()
        }

        robot.click(view, "one")

        assertEquals(TASKS, fx { view.source.text })
        assertFalse(fx { view.dirty.get() })
    }

    @Test
    fun `a click a locked source refuses updates nothing at once`(robot: FxRobot) {
        val preview = taskPreview()
        val view = open(robot, preview, floor = Duration.ofSeconds(30))
        val editors = mutableListOf<ExtensibleCodeEditor>()
        robot.interact { view.host = extending(editors) }
        val held = CountDownLatch(1)
        preview.beforeBuild = {
            if (it == "$TASKS!") {
                held.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        robot.interact {
            view.sourceArea.insertText(TASKS.length, "!")
            // Shows the text at once: its build is held, so the view rendered a text other than the page's.
            view.mode.set(PreviewMode.PREVIEW)
        }
        assertTrue(held.await(10, TimeUnit.SECONDS))
        robot.interact {
            view.sourceArea.undo()
            editors.single().lock()
        }
        assertTrue(fx { view.pageIsCurrent() }, "the page shows the text again, its debounce pending")

        robot.click(view, "one")
        release.countDown()
        val done = CountDownLatch(1)
        previewBuildThread.execute { done.countDown() }

        assertTrue(done.await(10, TimeUnit.SECONDS), "the builds requested before are done")
        assertEquals(listOf(TASKS, "$TASKS!"), preview.built.toList(), "nothing rendered for the refused click")
    }

    /** A host whose window has code editor extensions that collect the editors they extend into [editors]. */
    private fun extending(editors: MutableList<ExtensibleCodeEditor>): FileViewHost {
        val services =
            WindowServices().apply {
                register(
                    CodeEditorExtensions::class.java,
                    CodeEditorExtensions().apply {
                        add {
                            editors += it
                            null
                        }
                    },
                )
            }
        return object : FileViewHost {
            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }
    }

    @Test
    fun `a click on a zoomed page flips the box under the pointer`(robot: FxRobot) {
        val view = open(robot)
        robot.interact { view.webView.zoom = 2.0 }

        robot.click(view, "one")

        assertEquals(TASKS.replace("[ ] one", "[x] one"), fx { view.source.text })
    }

    @Test
    fun `a click on a page that does not show the editor's text flips nothing`(robot: FxRobot) {
        val view = open(robot, live = false)
        robot.interact { view.source.replaceText("$TASKS!") }

        robot.click(view, "one")

        assertEquals("$TASKS!", fx { view.source.text })
    }

    @Test
    fun `the page shows the flipped box at once, without waiting for typing to pause`(robot: FxRobot) {
        val view = open(robot, floor = Duration.ofSeconds(30))

        robot.click(view, "one")

        awaitPage(view, TASKS.replace("[ ] one", "[x] one"))
    }

    @Test
    fun `a double-click on a box flips it twice and moves neither caret, focus nor mode`(robot: FxRobot) {
        val view = open(robot, mode = PreviewMode.PREVIEW)
        robot.interact {
            view.sourceArea.moveTo(5)
            view.webView.requestFocus()
        }

        robot.click(view, "one", clickCount = 1)
        awaitPage(view, TASKS.replace("[ ] one", "[x] one"))
        robot.click(view, "one", clickCount = 2)

        assertEquals(TASKS, fx { view.source.text })
        assertEquals(PreviewMode.PREVIEW, fx { view.mode.get() })
        assertEquals(5, fx { view.sourceArea.caretPosition })
        assertSame(view.webView, fx { container.scene.focusOwner })
    }

    @Test
    fun `a click keeps the source's scroll position, caret and selection with the caret out of view`(robot: FxRobot) {
        val text = TASKS + (1..200).joinToString("\n") { "filler $it" }
        val view = open(robot, text = text)
        robot.interact {
            view.sourceArea.selectRange(6, 2)
            view.sourceArea.showParagraphAtTop(150)
        }
        view.script("window.scrollTo(0, document.body.scrollHeight)")
        val top = fx { view.source.topLine }
        val pageY = view.script("window.scrollY")

        robot.click(view, "two")
        awaitPage(view, text.replace("[x] two", "[ ] two"))
        // The source follows its caret when laid out.
        robot.interact { container.layout() }

        assertTrue(top >= 140, "scrolled away first: $top")
        assertEquals(top, fx { view.source.topLine })
        assertEquals(6 to 2, fx { view.sourceArea.anchor to view.sourceArea.caretPosition })
        assertEquals(pageY, view.script("window.scrollY"))
    }

    @Test
    fun `task boxes show a pointer only on the pages of a preview that toggles tasks`(robot: FxRobot) {
        val cursor = "getComputedStyle(document.getElementById('one')).cursor"
        val toggling = open(robot)
        assertEquals("pointer", toggling.script(cursor))
        assertEquals("auto", toggling.script("getComputedStyle(document.getElementById('loose')).cursor"))

        val other = open(robot, taskPreview(togglesTasks = false))
        assertEquals("auto", other.script(cursor))

        val mixed = open(robot, taskPreview().apply { appendix = MIXED_BOXES })

        fun cursorOf(id: String) = mixed.script("getComputedStyle(document.getElementById('$id')).cursor")
        assertEquals("pointer", cursorOf("first"), "an item's own box")
        assertEquals("pointer", cursorOf("loose"), "an item's own box in its first paragraph")
        assertEquals("auto", cursorOf("enabled"), "an enabled box is raw HTML")
        assertEquals("auto", cursorOf("second"), "a box after another one")
        assertEquals("auto", cursorOf("afterTag"), "a box after another element")
        assertEquals("auto", cursorOf("later"), "a box in a later paragraph")
        assertEquals("auto", cursorOf("afterTagInParagraph"), "a box after another element in the first paragraph")
        assertEquals("auto", cursorOf("enabledInParagraph"), "an enabled box in the first paragraph")
        assertEquals("auto", cursorOf("rawInner"), "a box in an item without a line")
        // CSS cannot see text: a box after text in its item looks clickable without being a task box (previews.md).
        assertEquals("pointer", cursorOf("late"), "a box after text")
    }

    private companion object {
        const val TASKS = "- [ ] one\n- [x] two\n  - [ ] inner\nloose\n"

        /** The page's boxes of [TASKS] as a renderer makes them: disabled checkboxes in list items with lines. */
        const val BOXES =
            "<ul><li data-line=\"0\"><input type=\"checkbox\" id=\"one\" disabled> <span id=\"label\">one</span></li>" +
                "<li data-line=\"1\"><input type=\"checkbox\" id=\"two\" checked disabled> two" +
                "<ul><li data-line=\"2\"><input type=\"checkbox\" id=\"inner\" disabled> inner</li></ul></li></ul>" +
                "<p data-line=\"3\"><input type=\"checkbox\" id=\"loose\" disabled> loose</p>" +
                "<ul><li data-line=\"none\"><input type=\"checkbox\" id=\"unnumbered\" disabled> no line</li></ul>"

        /** Checkboxes where a renderer puts a task item's box and where only the file's own HTML can put one. */
        const val MIXED_BOXES =
            "<ul><li data-line=\"0\"><input type=\"checkbox\" id=\"enabled\"> a</li>" +
                "<li data-line=\"1\">text <input type=\"checkbox\" id=\"late\" disabled></li>" +
                "<li data-line=\"2\"><input type=\"checkbox\" id=\"first\" disabled> a " +
                "<input type=\"checkbox\" id=\"second\" disabled></li>" +
                "<li data-line=\"3\">\n<p data-line=\"3\">\n" +
                "<input type=\"checkbox\" id=\"loose\" disabled> a</p></li>" +
                "<li data-line=\"4\"><p data-line=\"4\">a</p><p data-line=\"5\">" +
                "<input type=\"checkbox\" id=\"later\" disabled></p></li>" +
                "<li data-line=\"6\"><blockquote><p><input type=\"checkbox\" id=\"quoted\" disabled></p>" +
                "</blockquote></li>" +
                "<li data-line=\"7\"><span><input type=\"checkbox\" id=\"wrapped\" disabled></span> a</li>" +
                "<li data-line=\"8\"><b>x</b><input type=\"checkbox\" id=\"afterTag\" disabled></li>" +
                "<li data-line=\"9\">text<p><input type=\"checkbox\" id=\"afterText\" disabled></p></li>" +
                "<li data-line=\"10\"><input type=\"checkbox\" id=\"outer\" disabled> a<ul>" +
                "<li><input type=\"checkbox\" id=\"rawInner\" disabled> x</li></ul></li>" +
                "<li data-line=\"11\"><p><b>x</b>" +
                "<input type=\"checkbox\" id=\"afterTagInParagraph\" disabled></p></li>" +
                "<li data-line=\"12\"><p><input type=\"checkbox\" id=\"enabledInParagraph\"> a</p></li></ul>"

        private val ITEM = Regex("""^ *- (\[.])""")

        /** The box of the task item `- [ ]` that starts on [line] of [text]. */
        fun taskBoxIn(
            text: String,
            line: Int,
        ): TaskBox? {
            val lines = text.split('\n')
            val start = lines.take(line).sumOf { it.length + 1 }
            val box =
                lines
                    .getOrNull(line)
                    ?.let { ITEM.find(it) }
                    ?.groups
                    ?.get(1)
                    ?.range ?: return null
            return TaskBox(start + box.first, start + box.last + 1, text[start + box.first + 1] != ' ')
        }
    }
}
