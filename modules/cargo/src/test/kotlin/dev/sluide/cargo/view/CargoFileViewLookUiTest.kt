package dev.sluide.cargo.view

import dev.sluide.cargo.versions.IndexResponse
import dev.sluide.editors.core.CodeEditor
import dev.sluide.editors.core.CodeEditors
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.SplitMode
import javafx.event.ActionEvent
import javafx.geometry.Insets
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.control.SplitPane
import javafx.scene.control.TextField
import javafx.scene.layout.Region
import javafx.scene.text.Font
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * How the Cargo view is laid out and looks, the source it embeds (text, highlighting, focus, lines) and its life in
 * window parts with and without the Cargo services. Needs a display.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class CargoFileViewLookUiTest : CargoFileViewUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    /** The editors of the views opened with [ownEditor], in order. */
    private val editors = mutableListOf<CodeEditor>()

    private val ownEditor: (Path) -> CodeEditor = { file ->
        CodeEditors.open(file, CoreHighlighters.toml, "#", null).also { editors += it }
    }

    private fun Node.isIn(parent: Node) = generateSequence(this) { it.parent }.any { it === parent }

    @Test
    fun `the packages show above the runs, half each, below the toolbar, in the UI font, not the tab's`(
        robot: FxRobot,
    ) {
        workspace()
        val view = open(robot)
        awaitPackages(robot, view)

        fun fonts() = listOf(view.refresh.font, cell(robot, view, "wsapp").font)
        lateinit var before: List<Font>
        robot.interact {
            before = fonts()
            assertEquals(Font.getDefault().family, before.last().family)
            assertEquals(Font.getDefault().size, before.last().size)
            // The tab gives its content the editor font.
            view.node.style = "-fx-font-family: \"Monospaced\"; -fx-font-size: 23px;"
            (view.node as Parent).applyCss()
            (view.node as Parent).layout()
        }

        robot.interact {
            val packages = view.packages.node.localToScene(view.packages.node.layoutBounds)
            val runs = view.runPane.node.localToScene(view.runPane.node.layoutBounds)
            assertTrue(packages.maxY <= runs.minY + 1 && packages.minX == runs.minX, "$packages above $runs")
            assertEquals(packages.height, runs.height, 20.0, "half each")

            val toolbar = view.toolbar.localToScene(view.toolbar.layoutBounds)
            val split = view.split.node.localToScene(view.split.node.layoutBounds)
            assertTrue(toolbar.height > 0 && toolbar.maxY <= split.minY + 1, "$toolbar above $split")
            assertEquals(Insets(2.0, 6.0, 2.0, 6.0), view.toolbar.padding)
            val buttons = listOf(view.refresh) + view.actions.values + view.split.modeButtons
            assertTrue(buttons.all { it.isIn(view.toolbar) }, "the toolbar holds Refresh, the actions and the modes")
            val cargoSplit = generateSequence(view.packages.node.parent) { it.parent }.first { it is SplitPane }
            assertEquals(Insets.EMPTY, (cargoSplit as SplitPane).padding, "the Cargo side's split has no frame")
            assertEquals(Insets.EMPTY, outerSplit(view).padding, "the split of source and Cargo side has none")

            assertEquals(before, fonts(), "the toolbar and the tree keep their fonts")

            assertEquals("Load the packages again", view.refresh.tooltip.text)
            assertEquals(
                view.actions.keys.map { "cargo ${it.name.lowercase()} of the selected package" },
                view.actions.values.map { it.tooltip.text },
            )
        }
    }

    /** The split of the source and the Cargo side. */
    private fun outerSplit(view: CargoFileView): SplitPane =
        generateSequence(view.packages.node.parent) { it.parent }.filterIsInstance<SplitPane>().drop(1).first()

    @Test
    fun `in Split the source side shrinks to nothing when its divider is dragged to the edge`(robot: FxRobot) {
        workspace()
        val view = open(robot, editor = ownEditor)
        val source = editors.single().node as Region

        robot.interact {
            assertEquals(SplitMode.SPLIT, view.split.mode.get())
            outerSplit(view).setDividerPositions(0.0)
        }

        robot.interact { assertTrue(source.width < 5.0, "source width ${source.width}") }
    }

    @Test
    fun `Soft Wrap shows with the source, Refresh and the actions with the Cargo side, hidden buttons take no room`(
        robot: FxRobot,
    ) {
        workspace()
        val view = open(robot, editor = ownEditor)
        val softWrap = editors.single().softWrapButton
        val cargoButtons = listOf(view.refresh, view.checkVersions) + view.actions.values

        for ((mode, source, cargo) in listOf(
            Triple(SplitMode.SOURCE, true, false),
            Triple(SplitMode.SPLIT, true, true),
            Triple(SplitMode.OTHER, false, true),
        )) {
            robot.interact {
                view.split.mode.set(mode)
                assertEquals(source, softWrap.isVisible && softWrap.isManaged, "Soft Wrap in $mode")
                assertFalse(softWrap.isVisible != softWrap.isManaged, "Soft Wrap in $mode")
                for (button in cargoButtons) {
                    assertEquals(cargo, button.isVisible, "${button.text} in $mode")
                    assertEquals(cargo, button.isManaged, "${button.text} in $mode")
                }
            }
        }
    }

    @Test
    fun `Check Crate Versions asks the index for the crates of the editor's unsaved text and is not focusable`(
        robot: FxRobot,
    ) {
        workspace()
        val view = open(robot)
        robot.interact {
            assertFalse(view.checkVersions.isFocusTraversable)
            assertEquals("Check Crate Versions", view.checkVersions.text)
            assertEquals(emptyList(), indexRequests.toList(), "opening the file fetches nothing")
            assertTrue(view.replaceText("[dependencies]\nitoa = \"0.4\"\n"), "unsaved: the file holds [package]")
            view.checkVersions.fire()
        }

        eventually(
            robot,
        ) { assertEquals(listOf("https://index.crates.io/it/oa/itoa"), indexRequests.map { it.toString() }) }
        assertEquals(1, indexRequests.size)
    }

    @Test
    fun `Check Crate Versions is disabled while a check runs, so a click then starts none`(robot: FxRobot) {
        workspace()
        val release = CountDownLatch(1)
        indexAnswer = {
            release.await(20, TimeUnit.SECONDS)
            IndexResponse(404, ByteArrayInputStream(ByteArray(0)))
        }
        val view = open(robot)
        robot.interact {
            view.replaceText("[dependencies]\nitoa = \"0.4\"\n")
            view.checkVersions.fire()
        }
        try {
            eventually(robot) { assertTrue(view.checkVersions.isDisable, "disabled while the check runs") }
            robot.interact { view.checkVersions.fire() }
            assertEquals(1, indexRequests.size, "the click on the disabled button started no second check")
        } finally {
            release.countDown()
        }

        eventually(robot) { assertFalse(view.checkVersions.isDisable, "enabled again after the check") }
    }

    @Test
    fun `the alert of a check that reaches no crate shows in the view's window`(robot: FxRobot) {
        workspace()
        indexAnswer = { throw IOException("down") }
        val view = open(robot)
        robot.interact {
            view.replaceText("[dependencies]\nitoa = \"0.4\"\n")
            view.checkVersions.fire()
        }

        eventually(robot) { assertEquals(listOf<Window?>(view.node.scene.window), alertOwners.toList()) }
    }

    @Test
    fun `Check Crate Versions of a view that left its scene still checks, without an owner window`(robot: FxRobot) {
        workspace()
        val view = open(robot)
        robot.interact {
            view.replaceText("[dependencies]\nitoa = \"0.4\"\n")
            root.children.clear()
            assertNull(view.node.scene)
            view.checkVersions.fire()
        }

        eventually(
            robot,
        ) { assertEquals(listOf("https://index.crates.io/it/oa/itoa"), indexRequests.map { it.toString() }) }
    }

    @Test
    fun `a disposed view's button no longer follows the window's checks`(robot: FxRobot) {
        workspace()
        val release = CountDownLatch(1)
        indexAnswer = {
            release.await(20, TimeUnit.SECONDS)
            IndexResponse(404, ByteArrayInputStream(ByteArray(0)))
        }
        val view = open(robot)
        robot.interact { view.dispose() }

        robot.interact { crateChecks.start(folder.resolve("app/Cargo.toml"), "[dependencies]\nitoa = \"0.4\"\n") }
        try {
            eventually(robot) { assertTrue(crateChecks.running.get()) }
            robot.interact { assertFalse(view.checkVersions.isDisable, "no longer bound to running") }
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `the text tools get and replace the source's text, highlighted as TOML`(robot: FxRobot) {
        workspace()
        val view = open(robot)

        eventually(robot) {
            check(
                robot
                    .from(view.node)
                    .lookup(".type")
                    .tryQuery<Node>()
                    .isPresent,
            ) { "[package] not highlighted" }
        }
        robot.interact {
            assertEquals("[package]\n", view.text)
            assertTrue(view.canReplaceText)
            assertTrue(view.replaceText("[package]\nname = \"app\"\n"))
            assertEquals("[package]\nname = \"app\"\n", view.text)
        }
    }

    @Test
    fun `in a part of the window without the Cargo services the view only edits, and nothing it offers fails`(
        robot: FxRobot,
    ) {
        workspace()
        val view = open(robot, viewHost = bareHost)
        WaitForAsyncUtils.waitForFxEvents()

        robot.interact {
            assertTrue(view.actions.values.all { it.isDisable }, "no package to act on")
            assertTrue(view.checkVersions.isDisable, "no window to check in")
            assertFalse(view.packages.stale.isVisible)
            view.refresh.fire()
            // A disabled button never fires; its action alone must still do nothing without the window's services.
            view.checkVersions.onAction.handle(ActionEvent())
            assertNull(view.runner)
            assertNull(view.workspaceRoot)
            assertNull(view.closeWarning)
            view.focus()
            assertFalse(view.moved(Path.of("/")), "a path without a file name")
            assertTrue(view.moved(folder.resolve("lib/Cargo.toml")))
            assertEquals(folder.resolve("lib/Cargo.toml"), view.file)
            view.host = null
            view.dispose()
        }
        assertEquals(0, loadCount())
    }

    @Test
    fun `the view takes the window's services from its first host only, and none once disposed`(robot: FxRobot) {
        workspace()
        val view = open(robot)
        val runner = view.runner
        val windowHost = host

        lateinit var closed: CargoFileView
        robot.interact {
            view.host = windowHost
            closed = CargoFileViewer().open(folder.resolve("lib/Cargo.toml")) as CargoFileView
            closed.dispose()
            closed.host = windowHost
        }

        assertTrue(runner != null)
        assertSame(runner, view.runner)
        assertNull(closed.runner)
    }

    @Test
    fun `focusing focuses the source while it shows, the tree while it shows alone, also once it is in a scene`(
        robot: FxRobot,
    ) {
        workspace()
        val view = open(robot, editor = ownEditor)
        val source = editors.single().node
        val other = TextField()
        robot.interact { root.children.add(0, other) }

        fun owner() = view.node.scene.focusOwner

        robot.interact {
            other.requestFocus()
            view.focus()
        }
        eventually(robot) { assertTrue(owner().isIn(source), "focus: ${owner()}") }
        robot.interact {
            other.requestFocus()
            view.focusText()
        }
        robot.interact { assertTrue(owner().isIn(source), "focusText: ${owner()}") }

        robot.interact { view.split.mode.set(SplitMode.OTHER) }
        robot.interact {
            other.requestFocus()
            view.focus()
            assertSame(view.packages.tree, owner(), "at once")
        }
        robot.interact {
            other.requestFocus()
            root.children.remove(view.node)
            view.focus()
            root.children.add(view.node)
        }
        eventually(robot) { assertSame(view.packages.tree, owner(), "once in a scene") }

        robot.interact {
            other.requestFocus()
            root.children.remove(view.node)
            view.focus()
            root.children.add(view.node)
            view.dispose()
        }
        WaitForAsyncUtils.waitForFxEvents()
        robot.interact { assertSame(other, owner(), "a view disposed meanwhile") }
    }

    @Test
    fun `a disposed view's source takes no focus`(robot: FxRobot) {
        workspace()
        val view = open(robot)
        val other = TextField()
        robot.interact { root.children.add(0, other) }

        robot.interact {
            other.requestFocus()
            view.dispose()
            view.focus()
        }
        WaitForAsyncUtils.waitForFxEvents()
        robot.interact { assertSame(other, view.node.scene.focusOwner) }
    }

    @Test
    fun `going to a line shows the source beside the packages only if they show alone`(robot: FxRobot) {
        workspace()
        folder
            .resolve(
                "app/Cargo.toml",
            ).writeText("[package]\nname = \"app\"\nversion = \"0.1.0\"\nedition = \"2024\"\n")
        val view = open(robot, editor = ownEditor)
        val editor = editors.single()

        robot.interact { view.split.mode.set(SplitMode.OTHER) }
        robot.interact { view.showLine(3) }
        eventually(robot) {
            assertEquals(SplitMode.SPLIT, view.split.mode.get())
            assertEquals(3, editor.caretLine)
        }

        robot.interact {
            view.split.mode.set(SplitMode.SOURCE)
            view.showPosition(1, 2)
        }
        eventually(robot) {
            assertEquals(SplitMode.SOURCE, view.split.mode.get())
            assertEquals(1, editor.caretLine)
        }
    }
}
