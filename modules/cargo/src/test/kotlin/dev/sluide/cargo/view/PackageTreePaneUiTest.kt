package dev.sluide.cargo.view

import javafx.event.Event
import javafx.geometry.Insets
import javafx.geometry.Orientation
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.SplitPane
import javafx.scene.control.TreeCell
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.HBox
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox
import javafx.scene.paint.Color
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The package pane on its own, with the Cargo view's stylesheet: its rows, keys, mouse and menus, its notes and how
 * they look. The rows are PackageTreeTest's (single.json), the runs CargoRunsTest's. Needs a display.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PackageTreePaneUiTest {
    private lateinit var pane: PackageTreePane
    private lateinit var holder: StackPane
    private val started = mutableListOf<CargoRun?>()
    private val followed = mutableListOf<NoteLink>()

    /** The recorded package with a lib, two bins, an example that needs a feature, a test and a bench. */
    private val rows = packageTree(recorded("single.json"), Path.of("/work/Cargo.toml"))

    @Start
    fun start(stage: Stage) {
        pane =
            PackageTreePane().apply {
                onRun = { started += it }
                onLink = { followed += it }
            }
        holder = StackPane(pane.node)
        stage.scene =
            // Taller than a TreeView's preferred 400 px.
            Scene(holder, 400.0, 700.0).apply {
                stylesheets +=
                    checkNotNull(javaClass.getResource("/dev/sluide/cargo/view/cargo-view.css")).toExternalForm()
            }
        stage.show()
    }

    private fun cells(robot: FxRobot): List<TreeCell<*>> =
        robot
            .from(pane.tree)
            .lookup(".tree-cell")
            .queryAllAs(TreeCell::class.java)
            .toList()

    private fun cell(
        robot: FxRobot,
        name: String,
    ): TreeCell<*> = cells(robot).first { (it.item as? TreeTarget)?.target?.name == name }

    private fun packageCell(robot: FxRobot): TreeCell<*> = cells(robot).first { it.item is TreePackage }

    private fun labels(cell: TreeCell<*>) = (cell.graphic as HBox).children.map { it as Label }

    @Test
    fun `a package row shows its label, a target row its kind, name and the features it needs, an empty row nothing`(
        robot: FxRobot,
    ) {
        robot.interact { pane.showPackages(rows) }

        robot.interact {
            val pkg = packageCell(robot)
            assertEquals("single 0.3.1", pkg.text)
            assertNull(pkg.graphic)
            val (kind, name, features) = labels(cell(robot, "demo"))
            assertEquals(listOf("example", "demo", "(features: extra)"), listOf(kind.text, name.text, features.text))
            assertTrue(features.isVisible && features.isManaged)
            val (_, _, none) = labels(cell(robot, "tool"))
            assertFalse(none.isVisible, "a target that needs no feature shows none")
            assertFalse(none.isManaged, "and keeps no room for them")
            assertNull(cell(robot, "tool").text)
        }

        robot.interact { pane.showPackages(emptyList()) }
        robot.interact {
            assertTrue(cells(robot).all { it.text == null && it.graphic == null }, "the emptied rows show nothing")
        }
    }

    @Test
    fun `a row's context menu lists its runs, an empty row has none`(robot: FxRobot) {
        robot.interact { pane.showPackages(rows) }

        robot.interact {
            for (cell in listOf(packageCell(robot), cell(robot, "demo"))) {
                val expected = menuEntries(cell.item).map { it?.label }
                val items = cell.contextMenu.items.map { if (it is SeparatorMenuItem) null else it.text }
                assertEquals(expected, items)
            }
            assertTrue(cells(robot).filter { it.isEmpty }.all { it.contextMenu == null }, "empty rows")
            assertTrue(cells(robot).any { it.isEmpty }, "the pane is taller than its rows")
        }
    }

    @Test
    fun `Enter on a target runs its own run and goes no further, on a package or another key nothing runs`(
        robot: FxRobot,
    ) {
        val passed = mutableListOf<KeyCode>()
        robot.interact {
            pane.showPackages(rows)
            pane.node.addEventHandler(KeyEvent.KEY_PRESSED) { passed += it.code }
        }
        val tool = rows.single().targets.single { it.target.name == "tool" }

        robot.interact {
            pane.tree.selectionModel.select(
                pane.tree.root.children
                    .single()
                    .children
                    .single { it.value == tool },
            )
            press(KeyCode.ENTER)
            press(KeyCode.F9)
        }
        assertEquals(listOf(defaultRun(tool)), started)
        assertEquals(listOf(KeyCode.F9), passed, "Enter ends at the tree")

        robot.interact {
            pane.tree.selectionModel.select(
                pane.tree.root.children
                    .single(),
            )
            press(KeyCode.ENTER)
        }
        assertEquals(listOf(defaultRun(tool)), started, "a package has no run of its own")
    }

    private fun press(code: KeyCode) =
        Event.fireEvent(pane.tree, KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false))

    @ParameterizedTest
    @CsvSource(
        "tool, PRIMARY, 2, true",
        "tool, PRIMARY, 1, false",
        "tool, SECONDARY, 2, false",
        ", PRIMARY, 2, false",
    )
    fun `only a double-click with the primary button on a target runs it`(
        target: String?,
        button: MouseButton,
        clicks: Int,
        runsIt: Boolean,
        robot: FxRobot,
    ) {
        robot.interact {
            pane.showPackages(rows)
        }

        robot.interact {
            val cell = if (target == null) packageCell(robot) else cell(robot, target)
            click(cell, button, clicks)
        }

        val expected =
            if (runsIt) {
                listOf(
                    defaultRun(
                        rows.single().targets.single {
                            it.target.name == "tool"
                        },
                    ),
                )
            } else {
                emptyList()
            }
        assertEquals(expected, started)
    }

    private fun click(
        cell: TreeCell<*>,
        button: MouseButton,
        clicks: Int,
    ) {
        val bounds = cell.localToScene(cell.boundsInLocal)
        val (x, y) = bounds.minX + 2 to bounds.minY + 2
        Event.fireEvent(
            cell,
            MouseEvent(
                MouseEvent.MOUSE_CLICKED,
                x,
                y,
                x,
                y,
                button,
                clicks,
                false,
                false,
                false,
                false,
                button == MouseButton.PRIMARY,
                false,
                button == MouseButton.SECONDARY,
                false,
                false,
                true,
                null,
            ),
        )
    }

    @Test
    fun `a note shows its text wrapped, its details only when it has them, and its links`(robot: FxRobot) {
        val long = "This Cargo project is outside what the trust check covers, so nothing of it is loaded here."
        robot.interact {
            pane.showNote(
                CargoNote(long, listOf(NoteLink.INSTALL, NoteLink.RETRY), details = "error: x"),
            )
        }

        robot.interact {
            val text = noteBox(robot).children.first() as Label
            assertEquals(long, text.text)
            assertTrue(text.height > 2 * text.font.size, "the note wraps in the narrow pane")
            assertTrue(pane.details.isVisible && pane.details.isManaged)
            assertEquals("error: x", pane.details.text)
            assertEquals(listOf("Install Rust…", "Retry"), pane.links.children.map { (it as Button).text })
            (pane.links.children.last() as Button).fire()
        }
        assertEquals(listOf(NoteLink.RETRY), followed)

        robot.interact { pane.showNote(CargoNote("Loading…")) }
        robot.interact {
            assertFalse(pane.details.isVisible, "no details")
            assertFalse(pane.details.isManaged, "and no room for them")
            assertEquals("", pane.details.text)
            assertTrue(pane.links.children.isEmpty())
        }
    }

    private fun noteBox(robot: FxRobot): VBox = robot.from(pane.node).lookup(".cargo-note").query()

    @Test
    fun `the stale mark shows only when asked, wrapped, and takes no room while hidden`(robot: FxRobot) {
        robot.interact { pane.showPackages(rows) }
        robot.interact {
            assertFalse(pane.stale.isVisible, "a new pane")
            assertFalse(pane.stale.isManaged)
            pane.node.maxWidth = 120.0
            pane.showStale(true)
        }
        robot.interact {
            assertTrue(pane.stale.isVisible && pane.stale.isManaged)
            assertTrue(pane.stale.height > 2 * pane.stale.font.size, "the mark wraps in a narrow pane")
            assertTrue(pane.stale.layoutBounds.width <= 120.0)
            pane.showStale(false)
        }
        robot.interact { assertFalse(pane.stale.isVisible || pane.stale.isManaged) }
    }

    @Test
    fun `the tree fills the pane, which a split pane can shrink to nothing, also with a note's details`(
        robot: FxRobot,
    ) {
        robot.interact { pane.showPackages(rows) }
        robot.interact { assertEquals(pane.node.height, pane.tree.height, 1.0) }

        robot.interact {
            holder.children.setAll(
                SplitPane(pane.node, StackPane()).apply {
                    orientation = Orientation.VERTICAL
                    setDividerPositions(0.0)
                },
            )
        }
        robot.interact { assertTrue(pane.node.height < 5.0, "height ${pane.node.height}") }

        robot.interact { pane.showNote(CargoNote(FAILED_NOTE, details = "error: x\n".repeat(20))) }
        robot.interact { assertTrue(pane.node.height < 5.0, "height with details ${pane.node.height}") }
    }

    @Test
    fun `the details can be selected but not typed into`(robot: FxRobot) {
        robot.interact { pane.showNote(CargoNote(FAILED_NOTE, details = "error: x")) }

        robot.interact {
            pane.details.requestFocus()
            pane.details.positionCaret(0)
            Event.fireEvent(
                pane.details,
                KeyEvent(KeyEvent.KEY_TYPED, "y", "y", KeyCode.UNDEFINED, false, false, false, false),
            )
        }

        robot.interact {
            assertSame(pane.details, pane.node.scene.focusOwner)
            assertEquals("error: x", pane.details.text)
        }
    }

    @Test
    fun `notes, rows and the stale mark take the stylesheet's look`(robot: FxRobot) {
        robot.interact {
            pane.showPackages(rows)
            pane.showStale(true)
        }
        robot.interact {
            val (kind, _, features) = labels(cell(robot, "demo"))
            assertEquals(0.65, kind.opacity, 1e-9)
            assertEquals(0.65, features.opacity, 1e-9)
            assertEquals(8.0, (cell(robot, "demo").graphic as HBox).spacing)
            assertEquals(Color.web("#b26a00"), pane.stale.textFill)
            pane.showNote(CargoNote("No cargo found.", listOf(NoteLink.INSTALL, NoteLink.RETRY)))
        }
        robot.interact {
            assertEquals(Insets(8.0), noteBox(robot).padding)
            assertEquals(6.0, noteBox(robot).spacing)
            assertEquals(6.0, pane.links.spacing)
        }
    }
}
