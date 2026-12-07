package dev.sluide.editors.core

import dev.sluide.editors.core.code.CodeView
import dev.sluide.testsupport.LogCapture
import javafx.geometry.Bounds
import javafx.geometry.Point2D
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.TextField
import javafx.scene.layout.VBox
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Files dropped onto a code editor's text ([FileView.fileDrop], `ExtensibleCodeEditor.addFileDropHandler`). Needs a
 * display: the point maps to an offset only in a laid-out area, the insertion caret is painted in it, and the focus
 * exists only in a shown window.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class FileDropUiTest {
    @TempDir
    lateinit var dir: Path

    /** Holds the focus before a drop; made in [start], as a control needs the toolkit. */
    private lateinit var field: TextField
    private val container = VBox()

    @Start
    fun start(stage: Stage) {
        field = TextField()
        container.children.setAll(field)
        stage.scene = Scene(container, 500.0, 300.0)
        stage.show()
    }

    private val files = listOf(Path.of("/project/images/a b.png"))

    /** A host of a window whose code editors [extensions] extend. */
    private fun host(extensions: CodeEditorExtensions) =
        object : FileViewHost {
            private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }

    /** A plain-text code view of [text], shown below the field and extended; the editor its extension got. */
    private fun shown(
        robot: FxRobot,
        text: String = "hello world\nsecond line\n",
    ): Pair<CodeView, ExtensibleCodeEditor> {
        val file = dir.resolve("notes.txt").apply { writeText(text) }
        val view = WaitForAsyncUtils.asyncFx<CodeView> { DefaultTextFileViewer().open(file) as CodeView }.get()
        val editors = mutableListOf<ExtensibleCodeEditor>()
        val extensions =
            CodeEditorExtensions().apply {
                add { editor ->
                    editors += editor
                    null
                }
            }
        robot.interact {
            container.children.setAll(field, view.node)
            view.host = host(extensions)
            field.requestFocus()
        }
        return view to editors.single()
    }

    /** A point on screen just right of the left edge of the character at [offset], halfway down its line. */
    private fun pointAt(
        area: CodeArea,
        offset: Int,
    ): Point2D =
        WaitForAsyncUtils
            .asyncFx<Point2D> {
                val bounds = area.getCharacterBoundsOnScreen(offset, offset + 1).orElseThrow()
                Point2D(bounds.minX + 1, bounds.centerY)
            }.get()

    private fun characterBounds(
        area: CodeArea,
        offset: Int,
    ): Bounds =
        WaitForAsyncUtils
            .asyncFx<Bounds> {
                area.getCharacterBoundsOnScreen(offset, offset + 1).orElseThrow()
            }.get()

    /** The insertion caret shown in [area], if any. */
    private fun dropCaret(area: CodeArea): Node? = WaitForAsyncUtils.asyncFx<Node?> { area.lookup(".drop-caret") }.get()

    @Test
    fun `dragOver shows the insertion caret at the point without moving the caret, drop hands over the offset`(
        robot: FxRobot,
    ) {
        val (view, editor) = shown(robot)
        val area = view.area
        val dropped = mutableListOf<Pair<List<Path>, Int>>()
        robot.interact {
            area.moveTo(1)
            editor.addFileDropHandler { _, _ -> error("broken") }
            editor.addFileDropHandler { files, offset ->
                dropped += files to offset
                true
            }
            field.requestFocus()
        }
        assertTrue(WaitForAsyncUtils.asyncFx<Boolean> { field.isFocused }.get(), "the test needs the focus elsewhere")
        val target = checkNotNull(view.fileDrop)
        // The "c" of "second".
        val point = pointAt(area, 14)

        robot.interact { assertTrue(target.dragOver(files, point.x, point.y)) }

        val caret = assertNotNull(dropCaret(area), "the insertion caret")
        val character = characterBounds(area, 14)
        val painted = WaitForAsyncUtils.asyncFx<Bounds> { caret.localToScreen(caret.boundsInLocal) }.get()
        assertTrue(WaitForAsyncUtils.asyncFx<Boolean> { caret.isVisible }.get(), "painted")
        // It does not blink: sampled over more than two blink periods of the real caret (500 ms), it never hides.
        val sampleEnd = System.nanoTime() + 1_200_000_000
        while (System.nanoTime() < sampleEnd) {
            assertTrue(WaitForAsyncUtils.asyncFx<Boolean> { caret.isVisible }.get(), "never hidden")
            Thread.sleep(50)
        }
        assertEquals(character.minX, painted.centerX, 1.5, "at the character's left edge")
        assertTrue(painted.centerY in character.minY..character.maxY, "on its line: $painted vs $character")
        assertEquals(1, area.caretPosition, "the caret stays")
        assertEquals(0, area.selection.length)

        val other = pointAt(area, 3)
        robot.interact { assertTrue(target.dragOver(files, other.x, other.y)) }
        val moved =
            WaitForAsyncUtils
                .asyncFx<Bounds> {
                    dropCaret(
                        area,
                    )!!.let { it.localToScreen(it.boundsInLocal) }
                }.get()
        assertEquals(characterBounds(area, 3).minX, moved.centerX, 1.5, "follows the pointer")

        robot.interact { target.dragExit() }
        assertNull(dropCaret(area), "dragExit hides it")
        assertEquals(emptyList(), dropped)

        val logged =
            LogCapture("dev.sluide.editors.core.code.FileDrop").use { log ->
                robot.interact {
                    target.dragOver(files, point.x, point.y)
                    assertTrue(target.drop(files, point.x, point.y))
                }
                log.lines.map { (_, message) -> message }
            }
        assertEquals(listOf("A file drop handler of a code editor failed"), logged)
        assertEquals(listOf(files to 14), dropped, "after the failing handler")
        assertNull(dropCaret(area), "drop hides it")
        assertTrue(WaitForAsyncUtils.asyncFx<Boolean> { area.isFocused }.get(), "a taken drop focuses the editor")
    }

    @Test
    fun `no drop is taken without a handler, outside the text, while locked or when no handler takes it`(
        robot: FxRobot,
    ) {
        val (view, editor) = shown(robot)
        val area = view.area
        val target = checkNotNull(view.fileDrop)
        val point = pointAt(area, 14)
        robot.interact {
            assertFalse(target.dragOver(files, point.x, point.y), "no handler")
            assertFalse(target.drop(files, point.x, point.y))
        }
        assertNull(dropCaret(area))

        val asked = mutableListOf<String>()
        val declining =
            WaitForAsyncUtils
                .asyncFx<AutoCloseable> {
                    editor.addFileDropHandler { _, _ ->
                        asked += "declining"
                        false
                    }
                }.get()
        val above = WaitForAsyncUtils.asyncFx<Point2D> { area.localToScreen(5.0, -3.0) }.get()
        robot.interact { assertFalse(target.dragOver(files, above.x, above.y), "above the text") }
        assertNull(dropCaret(area))

        val lock = WaitForAsyncUtils.asyncFx<AutoCloseable> { editor.lock() }.get()
        robot.interact { assertFalse(target.dragOver(files, point.x, point.y), "locked") }
        assertNull(dropCaret(area))
        robot.interact { lock.close() }

        robot.interact { assertTrue(target.dragOver(files, point.x, point.y)) }
        assertNotNull(dropCaret(area))
        robot.interact { assertFalse(target.dragOver(files, above.x, above.y)) }
        assertNull(dropCaret(area), "leaving the text hides the caret")

        robot.interact { assertFalse(target.drop(files, point.x, point.y)) }
        assertEquals(listOf("declining"), asked)
        assertTrue(WaitForAsyncUtils.asyncFx<Boolean> { field.isFocused }.get(), "a drop not taken leaves the focus")

        robot.interact {
            editor.addFileDropHandler { _, _ ->
                asked += "taking"
                true
            }
            assertTrue(target.drop(files, point.x, point.y))
        }
        assertEquals(listOf("declining", "declining", "taking"), asked, "in the order added")

        robot.interact { declining.close() }
        robot.interact { assertTrue(target.drop(files, point.x, point.y)) }
        assertEquals(listOf("declining", "declining", "taking", "taking"), asked, "removed")
    }

    @Test
    fun `a hidden view or one out of the scene takes no drop, and disposing the view hides the insertion caret`(
        robot: FxRobot,
    ) {
        val (view, editor) = shown(robot)
        val area = view.area
        val target = checkNotNull(view.fileDrop)
        robot.interact { editor.addFileDropHandler { _, _ -> true } }
        val point = pointAt(area, 14)

        robot.interact { view.node.isVisible = false }
        robot.interact { assertFalse(target.dragOver(files, point.x, point.y), "hidden") }
        assertNull(dropCaret(area))
        robot.interact { view.node.isVisible = true }
        robot.interact { assertTrue(target.dragOver(files, point.x, point.y)) }
        assertNotNull(dropCaret(area))
        robot.interact {
            target.dragExit()
            container.children.remove(view.node)
        }
        robot.interact { assertFalse(target.dragOver(files, point.x, point.y), "not in a scene") }
        robot.interact { container.children.add(view.node) }
        robot.interact { assertTrue(target.dragOver(files, point.x, point.y)) }

        robot.interact { view.dispose() }

        assertNull(dropCaret(area), "disposed")
    }

    @Test
    fun `the plain code view and a CodeEditor give their editor's drop target`(robot: FxRobot) {
        val (view, _) = shown(robot)
        assertSame(view.extensible.fileDrop, view.fileDrop)

        val file = dir.resolve("other.py").apply { writeText("x = 1\n") }
        val extensions =
            CodeEditorExtensions().apply {
                add { editor -> editor.addFileDropHandler { _, _ -> true } }
            }
        val editor = WaitForAsyncUtils.asyncFx<CodeEditor> { CodeEditors.open(file, null) }.get()
        robot.interact {
            container.children.setAll(editor.node)
            editor.host = host(extensions)
        }
        val area = WaitForAsyncUtils.asyncFx<CodeArea> { editor.node.lookup(".code-area") as CodeArea }.get()
        val point = pointAt(area, 2)
        robot.interact { assertTrue(editor.fileDrop.dragOver(files, point.x, point.y)) }
        assertNotNull(dropCaret(area))
        robot.interact { editor.fileDrop.dragExit() }
    }
}
