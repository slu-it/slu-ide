package dev.sluide.ide

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.CodeEditorExtensions
import javafx.event.Event
import javafx.geometry.Point2D
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.input.ContextMenuEvent
import javafx.scene.layout.HBox
import javafx.scene.layout.Pane
import javafx.scene.layout.Region
import javafx.stage.Popup
import javafx.stage.Stage
import javafx.stage.Window
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The window routes an explorer drag that left the tree to the shown editor (`WindowExplorer`, ADR 0206). Needs a scene:
 * the shown tab's node and its screen bounds decide the target, and the code area maps the screen point to an offset.
 * The explorer's own side of the drag is tested in `FileExplorerViewDragOutsideUiTest`. Needs a display.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowExplorerDropUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    /** What the drop handlers took: the file name of the editor, the files and the offset. */
    private val dropped = mutableListOf<Triple<String, List<Path>, Int>>()

    /** Makes every code editor opened from now on take file drops, recording them in [dropped]. */
    private fun registerDropHandler() {
        checkNotNull(editorArea.windowServices.get(CodeEditorExtensions::class.java)).add(
            CodeEditorExtension { editor ->
                editor.addFileDropHandler { files, offset ->
                    dropped +=
                        Triple(
                            editor.file.value.fileName
                                .toString(),
                            files,
                            offset,
                        )
                    true
                }
            },
        )
    }

    private fun <T> fx(action: () -> T): T = WaitForAsyncUtils.asyncFx(action).get()

    @Test
    fun `an explorer drag over the shown editor's text drops there with the offset, over the explorer it drops nowhere`(
        robot: FxRobot,
    ) {
        val notes = project.resolve("notes.txt").apply { writeText("hello world") }
        val dragged = project.resolve("other.txt").apply { writeText("x") }
        robot.interact { registerDropHandler() }
        robot.interact { projectService.open(project) }
        robot.interact { fileExplorer.onOpenFile(notes) }
        val area = robot.lookup(".editor-content .code-area").queryAs(CodeArea::class.java)
        val outside = assertNotNull(fileExplorer.dragOutside, "the window installs the routing")
        val onText =
            WaitForAsyncUtils
                .asyncFx<Point2D> {
                    val bounds = area.getCharacterBoundsOnScreen(6, 7).orElseThrow()
                    Point2D(bounds.minX + 1, bounds.centerY)
                }.get()
        val onExplorer =
            WaitForAsyncUtils
                .asyncFx<Point2D> { fileExplorer.localToScreen(fileExplorer.width / 2, fileExplorer.height / 2) }
                .get()

        assertFalse(
            WaitForAsyncUtils.asyncFx<Boolean> { outside.over(listOf(dragged), onExplorer.x, onExplorer.y) }.get(),
        )
        assertFalse(
            WaitForAsyncUtils.asyncFx<Boolean> { outside.drop(listOf(dragged), onExplorer.x, onExplorer.y) }.get(),
        )
        assertEquals(emptyList(), dropped)

        assertTrue(WaitForAsyncUtils.asyncFx<Boolean> { outside.over(listOf(dragged), onText.x, onText.y) }.get())
        assertTrue(WaitForAsyncUtils.asyncFx<Boolean> { outside.drop(listOf(dragged), onText.x, onText.y) }.get())
        assertEquals(listOf(Triple("notes.txt", listOf(dragged), 6)), dropped)
    }

    @Test
    fun `with a narrow left side the right editor's text takes the drag, not the left view running past its edge`(
        robot: FxRobot,
    ) {
        val left = project.resolve("left.txt").apply { writeText("left text") }
        val right = project.resolve("right.txt").apply { writeText("right text") }
        val dragged = project.resolve("other.txt").apply { writeText("x") }
        robot.interact { registerDropHandler() }
        robot.interact { projectService.open(project) }
        robot.interact { fileExplorer.onOpenFile(left) }
        robot.interact { fileExplorer.onOpenFile(right) }
        // Like a view with a wide toolbar: wider than its side once the area is split, so it runs past the right edge.
        robot.interact { (editorArea.viewOf(left)?.node as Region).minWidth = 3000.0 }
        moveToRightSide(robot, "right.txt")
        val outside = assertNotNull(fileExplorer.dragOutside)
        val rightArea =
            fx { robot.lookup(".code-area").queryAllAs(CodeArea::class.java).single { it.text == "right text" } }
        val onRightText =
            fx {
                val bounds = rightArea.getCharacterBoundsOnScreen(0, 1).orElseThrow()
                Point2D(bounds.minX + 1, bounds.centerY)
            }

        assertTrue(fx { outside.over(listOf(dragged), onRightText.x, onRightText.y) })
        assertTrue(fx { outside.drop(listOf(dragged), onRightText.x, onRightText.y) })

        assertEquals(listOf(Triple("right.txt", listOf(dragged), 0)), dropped)
    }

    /** The windows [coverAt] showed, closed after the test even if it fails. */
    private val covers = mutableListOf<Stage>()

    @AfterEach
    fun closeCovers() {
        WaitForAsyncUtils
            .asyncFx {
                covers.forEach { it.close() }
                stage.isAlwaysOnTop = false
            }.get()
    }

    /** Shows a small window of ours around [point], [owner]ed by the main window if null and [owned], or [onTop] of all. */
    private fun coverAt(
        point: Point2D,
        owned: Boolean = false,
        onTop: Boolean = false,
        owner: Stage? = null,
    ): Stage =
        fx {
            Stage().apply {
                if (owner != null) {
                    initOwner(owner)
                } else if (owned) {
                    initOwner(stage)
                }
                isAlwaysOnTop = onTop
                scene = Scene(Pane(), 100.0, 100.0)
                x = point.x - 50
                y = point.y - 50
                show()
                covers += this
            }
        }

    @Test
    fun `an owned or an always-on-top window over the text takes no drag, unowned and minimized ones do not`(
        robot: FxRobot,
    ) {
        val notes = project.resolve("notes.txt").apply { writeText("hello world") }
        val dragged = project.resolve("other.txt").apply { writeText("x") }
        robot.interact { registerDropHandler() }
        robot.interact { projectService.open(project) }
        robot.interact { fileExplorer.onOpenFile(notes) }
        val area = robot.lookup(".editor-content .code-area").queryAs(CodeArea::class.java)
        val outside = assertNotNull(fileExplorer.dragOutside)
        val onText =
            fx {
                val bounds = area.getCharacterBoundsOnScreen(6, 7).orElseThrow()
                // Whole pixels: the toolkit places a window at whole pixels, and the edge cases need an exact point.
                Point2D(floor(bounds.minX) + 1, floor(bounds.centerY))
            }

        fun takesDrag() = fx { outside.over(listOf(dragged), onText.x, onText.y) }

        // The explorer's drag image follows the pointer in a popup of its own, which is no window that covers.
        val image =
            fx {
                Popup().apply {
                    content +=
                        HBox(Label("x")).apply {
                            styleClass += "explorer-drag-image"
                            setPrefSize(100.0, 100.0)
                        }
                    show(stage, onText.x - 20, onText.y - 20)
                }
            }
        assertTrue(takesDrag())
        robot.interact { image.hide() }

        // An unowned window of ours (another project's, the review window) lying over the point may be behind the main
        // window, which has the focus during a drag: it does not count, nor does a window it owns.
        val behind = coverAt(onText)
        assertTrue(takesDrag())
        val ownedByBehind = coverAt(onText, owner = behind)
        assertTrue(takesDrag())
        robot.interact {
            ownedByBehind.close()
            behind.close()
        }

        // A popup the main window owns (a menu) over the point lies above it, a popup of an unowned window does not.
        fun popupAt(owner: Stage) =
            fx {
                Popup().apply {
                    content += HBox(Label("menu")).apply { setPrefSize(100.0, 100.0) }
                    show(owner, onText.x - 50, onText.y - 50)
                }
            }
        val behindForPopup = coverAt(onText)
        val popupOfBehind = popupAt(behindForPopup)
        assertTrue(takesDrag())
        robot.interact {
            popupOfBehind.hide()
            behindForPopup.close()
        }
        val menu = popupAt(stage)
        assertFalse(takesDrag())
        robot.interact { menu.hide() }
        assertTrue(takesDrag())

        // A window the main window owns (a dialog) right over the point lies above it.
        val cover = coverAt(onText, owned = true)
        assertFalse(takesDrag())
        assertFalse(fx { outside.drop(listOf(dragged), onText.x, onText.y) })
        assertEquals(emptyList(), dropped)

        // The window's edges: the left and top edges belong to it, the right and bottom ones do not; windows beside or
        // below the point do not cover it.
        fun place(
            dx: Double,
            dy: Double,
        ) = robot.interact {
            cover.x = onText.x + dx
            cover.y = onText.y + dy
        }
        val (w, h) = fx { cover.width to cover.height }
        place(0.0, -10.0)
        assertFalse(takesDrag(), "the left edge is at the point")
        place(-w, -10.0)
        assertTrue(takesDrag(), "the right edge is at the point")
        place(-10.0, 0.0)
        assertFalse(takesDrag(), "the top edge is at the point")
        place(-10.0, -h)
        assertTrue(takesDrag(), "the bottom edge is at the point")
        place(1.0, -10.0)
        assertTrue(takesDrag(), "right of the point")
        place(-10.0, 1.0)
        assertTrue(takesDrag(), "below the point")
        robot.interact { cover.close() }
        assertTrue(takesDrag())

        // An always-on-top window lies above whatever has the focus, owned or not, unless it is minimized.
        val top = coverAt(onText, onTop = true)
        assertFalse(takesDrag())
        robot.interact { top.isIconified = true }
        assertTrue(takesDrag())
        robot.interact { top.close() }
        assertTrue(takesDrag())

        // The main window does not cover itself, also when it is always on top.
        robot.interact { stage.isAlwaysOnTop = true }
        assertTrue(takesDrag())
    }

    @Test
    fun `a point in the side beyond a view that is narrower than its side takes no drag`(robot: FxRobot) {
        val notes = project.resolve("notes.txt").apply { writeText("hello world") }
        val dragged = project.resolve("other.txt").apply { writeText("x") }
        robot.interact { registerDropHandler() }
        robot.interact { projectService.open(project) }
        robot.interact { fileExplorer.onOpenFile(notes) }
        val node = checkNotNull(editorArea.viewOf(notes)).node as Region
        robot.interact { node.maxWidth = 100.0 }
        val outside = assertNotNull(fileExplorer.dragOutside)
        val (inside, beside) =
            fx {
                val bounds = node.localToScreen(node.boundsInLocal)
                Point2D(bounds.minX + 5, bounds.centerY) to Point2D(bounds.maxX + 100, bounds.centerY)
            }

        assertTrue(fx { outside.over(listOf(dragged), inside.x, inside.y) })
        assertFalse(fx { outside.over(listOf(dragged), beside.x, beside.y) })
    }

    /** Moves the tab named [name] to the right side with its context menu's item. */
    private fun moveToRightSide(
        robot: FxRobot,
        name: String,
    ) {
        val header =
            robot.lookup(".editor-tab").queryAllAs(Node::class.java).single { tab ->
                tab.lookupAll(".label").filterIsInstance<Label>().any { it.text == name }
            }
        robot.interact {
            Event.fireEvent(
                header,
                ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 1.0, 1.0, 1.0, 1.0, false, null),
            )
        }
        val item =
            fx {
                Window
                    .getWindows()
                    .filterIsInstance<ContextMenu>()
                    .flatMap { it.items }
                    .single { it.text == "Move to Right Side" }
            }
        robot.interact { item.fire() }
    }
}
