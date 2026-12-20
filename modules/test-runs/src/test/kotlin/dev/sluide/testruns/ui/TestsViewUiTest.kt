package dev.sluide.testruns.ui

import dev.sluide.editors.core.drawnText
import dev.sluide.testruns.TestNodeStatus
import dev.sluide.testruns.TestRunAction
import dev.sluide.testruns.TestRunStatus
import javafx.application.ColorScheme
import javafx.event.Event
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.TreeCell
import javafx.scene.effect.DropShadow
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.paint.Color
import javafx.stage.Stage
import org.fxmisc.richtext.TextExt
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.kordamp.ikonli.javafx.FontIcon
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

// UI tests: the tree's items as the state grows, cells, selection, keys and clicks, the toolbar's bindings and the
// notice need the toolkit; the rules behind them are unit-tested (TreeRulesTest, StatusTextsTest, StatusLooksTest).
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class TestsViewUiTest : TestsViewUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    /** The laid-out cells of the tree, filled and empty. */
    private fun cellsOf(): List<TreeCell<*>> =
        onFx {
            stage.scene.root.applyCss()
            stage.scene.root.layout()
            view.results.tree
                .lookupAll(".tree-cell")
                .filterIsInstance<TreeCell<*>>()
        }

    /** The laid-out cell that shows [labels]' item. */
    private fun cellOf(vararg labels: String): TreeCell<*> =
        onFx {
            val item = itemAt(*labels)
            stage.scene.root.applyCss()
            stage.scene.root.layout()
            view.results.tree
                .lookupAll(".tree-cell")
                .filterIsInstance<TreeCell<*>>()
                .first { it.treeItem === item }
        }

    @Test
    fun `an idle tab is titled Tests with a test tube and says that no test ran yet`() {
        assertEquals("Tests", tab.title.value)
        assertEquals("mdi2t-test-tube", (tab.icon() as FontIcon).iconLiteral)
        assertTrue(onFx { view.empty.isVisible })
        assertEquals("No test run yet.", onFx { view.empty.text })
        assertFalse(onFx { view.node.lookup(".tests-split").isVisible }, "no tree and output")
        assertEquals("", onFx { view.status.text })
    }

    @Test
    fun `the tree grows with the run's events without being rebuilt, under a row named by the run`(robot: FxRobot) {
        run(robot, request("cargo test -p demo"))
        print("suite lib unittests src/lib.rs", "ok lib a::b::one")
        val suite = itemAt("unittests src/lib.rs")
        val moduleA = itemAt("unittests src/lib.rs", "a")

        print("ok lib a::two", "fail lib top", "suite it tests/api.rs")

        assertFalse(onFx { view.empty.isVisible })
        assertEquals(
            listOf(
                "+cargo test -p demo",
                "  +unittests src/lib.rs",
                "    a",
                "      b",
                "        one",
                "      two",
                "    top",
                "  tests/api.rs",
            ),
            rows(),
        )
        assertSame(suite, itemAt("unittests src/lib.rs"))
        assertSame(moduleA, itemAt("unittests src/lib.rs", "a"))
    }

    @Test
    fun `a new run builds a new tree with its run row selected`(robot: FxRobot) {
        run(robot, request("first"))
        print("suite lib unittests src/lib.rs", "ok lib one")
        finish()
        val before = onFx { view.results.tree.root }

        run(robot, request("second"))

        assertNotSame(before, onFx { view.results.tree.root })
        assertEquals(listOf("second"), rows().map { it.trim().removePrefix("+") })
        assertSame(onFx { view.results.tree.root }, onFx { view.results.tree.selectionModel.selectedItem })
        assertTrue(onFx { view.node.lookup(".tests-split").isVisible && !view.empty.isVisible })
        val cells = cellsOf()
        assertTrue(cells.count { it.isEmpty } >= 2, "the first run's rows are empty cells now")
        assertTrue(cells.filter { it.isEmpty }.all { onFx { it.graphic } == null }, "empty cells show nothing")
    }

    @Test
    fun `a tree shown for a state that holds results already shows them`(robot: FxRobot) {
        run(robot)
        print("suite lib unittests src/lib.rs", "ok lib a::one")
        val tree = onFx { ResultsTree {} }

        robot.interact { tree.show(runs.state.get()) }

        assertEquals(
            listOf("cargo test", "unittests src/lib.rs", "a", "one"),
            onFx { generateSequence(tree.tree.root) { it.children.firstOrNull() }.map(::labelOf).toList() },
        )
    }

    @Test
    fun `failed tests and the rows above them expand as they fail, passed modules stay collapsed`(robot: FxRobot) {
        run(robot)
        print("suite lib unittests src/lib.rs", "suite it tests/api.rs", "ok it m::good", "ok lib n::fine")
        assertEquals(false, onFx { itemAt("tests/api.rs").isExpanded })

        print("fail it m::bad")

        assertEquals(true, onFx { itemAt("tests/api.rs").isExpanded })
        assertEquals(true, onFx { itemAt("tests/api.rs", "m").isExpanded })
        assertEquals(false, onFx { itemAt("unittests src/lib.rs", "n").isExpanded })
    }

    @Test
    fun `the only suite is expanded, and collapses when a second one comes unless it failed`(robot: FxRobot) {
        run(robot)
        print("suite lib unittests src/lib.rs")
        assertEquals(true, onFx { itemAt("unittests src/lib.rs").isExpanded })

        print("suite it tests/api.rs")
        assertEquals(false, onFx { itemAt("unittests src/lib.rs").isExpanded })
        assertEquals(false, onFx { itemAt("tests/api.rs").isExpanded })

        run(robot)
        print("suite lib unittests src/lib.rs", "fail lib bad", "suite it tests/api.rs")
        assertEquals(true, onFx { itemAt("unittests src/lib.rs").isExpanded })
    }

    @Test
    fun `Hide Passed hides passed tests and what holds nothing else, also as tests pass later, until it is off`(
        robot: FxRobot,
    ) {
        run(robot)
        print(
            "suite lib unittests src/lib.rs",
            "ok lib a::one",
            "fail lib a::two",
            "ok lib b::three",
            "ignore lib four",
        )
        print("suite it tests/api.rs", "ok it five")

        robot.interact { view.hidePassed.fire() }

        assertEquals(
            listOf("+cargo test", "  +unittests src/lib.rs", "    +a", "      two", "    four"),
            rows(),
        )

        print("ok lib a::six", "fail lib c::seven", "ok it eight")
        assertEquals(
            listOf(
                "+cargo test",
                "  +unittests src/lib.rs",
                "    +a",
                "      two",
                "    +c",
                "      seven",
                "    four",
            ),
            rows(),
        )

        robot.interact { view.hidePassed.fire() }
        assertEquals(
            listOf(
                "+cargo test",
                "  +unittests src/lib.rs",
                "    +a",
                "      one",
                "      two",
                "      six",
                "    b",
                "      three",
                "    +c",
                "      seven",
                "    four",
                "  tests/api.rs",
                "    five",
                "    eight",
            ),
            rows(),
        )
    }

    @Test
    fun `Hide Passed applies to the next run's tree too`(robot: FxRobot) {
        robot.interact { view.hidePassed.fire() }

        run(robot)
        print("suite lib unittests src/lib.rs", "ok lib one", "fail lib two")

        assertEquals(listOf("+cargo test", "  +unittests src/lib.rs", "    two"), rows())
    }

    @Test
    fun `a row shows its status icon and a test its detail after its name, and both follow the run`(robot: FxRobot) {
        run(robot)
        print("suite lib unittests src/lib.rs", "ignore lib slow not now")

        val cell = cellOf("unittests src/lib.rs", "slow")
        val icon = onFx { cell.lookup(".ikonli-font-icon") as FontIcon }
        assertEquals(statusIcon(TestNodeStatus.IGNORED), onFx { icon.iconLiteral })
        assertTrue(onFx { "tests-ignored" in icon.styleClass })
        assertEquals(
            listOf("slow", "not now"),
            onFx {
                cell
                    .lookupAll(".label")
                    .filterIsInstance<Label>()
                    .filter { it.isVisible }
                    .map { it.text }
            },
        )
        assertTrue(onFx { cell.lookup(".tests-detail").run { isVisible && isManaged } })
        val suiteIcon = onFx { cellOf("unittests src/lib.rs").lookup(".ikonli-font-icon") as FontIcon }
        assertEquals(statusIcon(TestNodeStatus.RUNNING), onFx { suiteIcon.iconLiteral })
        val runIcon = onFx { cellOf().lookup(".ikonli-font-icon") as FontIcon }
        assertEquals(statusIcon(TestNodeStatus.RUNNING), onFx { runIcon.iconLiteral })
        val runDetail = onFx { cellOf().lookup(".tests-detail") }
        assertFalse(onFx { runDetail.isVisible || runDetail.isManaged }, "the run row has no detail")
        assertEquals(
            listOf("cargo test"),
            onFx {
                cellOf()
                    .lookupAll(".label")
                    .filterIsInstance<Label>()
                    .filter { it.isVisible }
                    .map { it.text }
            },
        )

        print("fail lib slow", "end lib")
        finish(101)

        val failedIcon = onFx { cellOf("unittests src/lib.rs", "slow").lookup(".ikonli-font-icon") as FontIcon }
        assertEquals(statusIcon(TestNodeStatus.FAILED), onFx { failedIcon.iconLiteral })
        assertTrue(onFx { "tests-failed" in failedIcon.styleClass })
        assertFalse(onFx { "tests-ignored" in failedIcon.styleClass })
        assertFalse(
            onFx { cellOf("unittests src/lib.rs", "slow").lookup(".tests-detail").run { isVisible || isManaged } },
        )
        val endedRun = onFx { cellOf().lookup(".ikonli-font-icon") as FontIcon }
        assertEquals(statusIcon(TestNodeStatus.FAILED), onFx { endedRun.iconLiteral })
    }

    @Test
    fun `Enter and a double-click on a test open its source, nothing on another row, key or click`(robot: FxRobot) {
        run(robot)
        print("suite lib unittests src/lib.rs", "ok lib a::one")
        val key = { code: KeyCode -> KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false) }
        val reachingScene = mutableListOf<KeyCode>()
        robot.interact { stage.scene.addEventHandler(KeyEvent.KEY_PRESSED) { reachingScene += it.code } }

        for (labels in listOf(
            arrayOf<String>(),
            arrayOf("unittests src/lib.rs"),
            arrayOf("unittests src/lib.rs", "a"),
        )) {
            robot.interact {
                view.results.tree.selectionModel
                    .select(itemAt(*labels))
                Event.fireEvent(view.results.tree, key(KeyCode.ENTER))
            }
        }
        robot.interact {
            view.results.tree.selectionModel
                .clearSelection()
            Event.fireEvent(view.results.tree, key(KeyCode.ENTER))
        }
        doubleClick(robot, cellOf("unittests src/lib.rs", "a"))
        robot.interact {
            view.results.tree.selectionModel
                .select(itemAt("unittests src/lib.rs", "a", "one"))
            Event.fireEvent(view.results.tree, key(KeyCode.A))
        }
        doubleClick(robot, cellOf("unittests src/lib.rs", "a", "one"), clicks = 1)
        doubleClick(robot, cellOf("unittests src/lib.rs", "a", "one"), button = MouseButton.SECONDARY)
        assertEquals(emptyList(), calls.filter { it.startsWith("navigate") })

        robot.interact { Event.fireEvent(view.results.tree, key(KeyCode.ENTER)) }
        doubleClick(robot, cellOf("unittests src/lib.rs", "a", "one"))

        assertEquals(listOf("navigate lib a::one", "navigate lib a::one"), calls.filter { it.startsWith("navigate") })
        assertEquals(listOf(KeyCode.A), reachingScene, "the tree keeps Enter")
    }

    @Test
    fun `Enter on a test of a run that cannot open tests does nothing`(robot: FxRobot) {
        run(robot, request(navigates = false))
        print("suite lib unittests src/lib.rs", "ok lib one")

        robot.interact {
            view.results.tree.selectionModel
                .select(itemAt("unittests src/lib.rs", "one"))
            Event.fireEvent(
                view.results.tree,
                KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false),
            )
        }

        assertEquals(emptyList(), calls.filter { it.startsWith("navigate") })
    }

    private fun doubleClick(
        robot: FxRobot,
        cell: TreeCell<*>,
        clicks: Int = 2,
        button: MouseButton = MouseButton.PRIMARY,
    ) = robot.interact {
        val bounds = cell.localToScene(cell.boundsInLocal)
        val screen = cell.localToScreen(cell.boundsInLocal)
        Event.fireEvent(
            cell,
            MouseEvent(
                MouseEvent.MOUSE_CLICKED,
                bounds.centerX,
                bounds.centerY,
                screen.centerX,
                screen.centerY,
                button,
                clicks,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                true,
                null,
            ),
        )
    }

    @Test
    fun `a selected test shows its output, one without says No output, and the run row or a suite the log`(
        robot: FxRobot,
    ) {
        run(robot)
        print("suite lib unittests src/lib.rs", "out lib a::one printed\\npanicked", "fail lib a::one", "ok lib two")
        assertEquals(
            onFx {
                runs.state
                    .get()
                    .log
                    .joinToString("\n")
            },
            onFx { view.output.area.text },
        )

        robot.interact {
            view.results.tree.selectionModel
                .select(itemAt("unittests src/lib.rs", "a", "one"))
        }
        assertEquals("printed\npanicked", onFx { view.output.area.text })

        robot.interact {
            view.results.tree.selectionModel
                .select(itemAt("unittests src/lib.rs", "two"))
        }
        assertTrue(onFx { view.output.noOutput.isVisible })

        robot.interact {
            view.results.tree.selectionModel
                .select(itemAt("unittests src/lib.rs"))
        }
        print("more output")
        assertEquals(
            onFx {
                runs.state
                    .get()
                    .log
                    .joinToString("\n")
            },
            onFx { view.output.area.text },
        )
        assertFalse(onFx { view.output.noOutput.isVisible })
    }

    @Test
    fun `a link in the monospace output is underlined, resolves through the shown run and opens through the window`(
        robot: FxRobot,
    ) {
        run(robot, request("earlier", links = mapOf("src/lib.rs" to Path.of("/work/earlier/src/lib.rs"))))
        print("panicked at src/lib.rs:1:1:")
        finish(101)
        files["src/lib.rs"] = Path.of("/work/demo/src/lib.rs")
        // The window may set its callback after the tab was created.
        runs.openFile = { file, line -> calls += "window opens $file:$line" }
        resolved.clear()
        run(robot)
        print("panicked at src/lib.rs:38:9:", "  at src/lib.rs:40")

        val offset =
            onFx {
                view.output.area.text
                    .indexOf("src/lib.rs")
            }
        assertTrue(offset >= 0, "the place is shown")
        assertEquals(
            listOf("tests-link"),
            onFx {
                view.output.area
                    .getStyleOfChar(offset)
                    .toList()
            },
        )
        val segments =
            onFx {
                view.output.area
                    .lookupAll(".text")
                    .filterIsInstance<TextExt>()
            }
        val link = segments.single { onFx { it.text } == "src/lib.rs:38:9" }
        assertTrue(onFx { (link.underlineWidth?.toDouble() ?: 0.0) > 0.0 }, "the link is underlined")
        assertTrue(
            onFx {
                link.font.family
                    .lowercase()
                    .contains("mono")
            },
            "monospace: ${onFx { link.font.family }}",
        )
        val links = setOf("src/lib.rs:38:9", "src/lib.rs:40")
        assertTrue(segments.filter { onFx { it.text } !in links }.all { onFx { it.underlineWidth } == null })
        robot.interact {
            val screen =
                view.output.area
                    .getCharacterBoundsOnScreen(offset, offset + 1)
                    .get()
            val scene = view.output.area.localToScene(view.output.area.screenToLocal(screen.centerX, screen.centerY))
            val text =
                view.output.area
                    .lookupAll(".text")
                    .first { it.localToScene(it.boundsInLocal).contains(scene) }
            for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                Event.fireEvent(
                    text,
                    MouseEvent(
                        type,
                        scene.x,
                        scene.y,
                        screen.centerX,
                        screen.centerY,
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

        assertEquals(listOf("open tab null", "open tab null", "window opens /work/demo/src/lib.rs:38"), calls)
        assertEquals(listOf("src/lib.rs"), resolved.toList(), "asked once per path and run")
    }

    @Test
    fun `a notice shows its text and buttons in place of No test run yet, the next replaces it and a run removes it`(
        robot: FxRobot,
    ) {
        assertFalse(onFx { view.notice.isVisible })
        assertTrue(onFx { view.empty.isVisible })
        robot.interact {
            runs.showNotice(
                "Cargo is off until the folder is trusted.",
                listOf(TestRunAction("Review…") { calls += "review" }),
                null,
            )
        }
        assertTrue(onFx { view.notice.isVisible && view.notice.isManaged })
        assertFalse(onFx { view.empty.isVisible })
        assertEquals(listOf("Review…"), onFx { view.noticeActions.children.map { (it as Button).text } })
        assertTrue(onFx { view.notice.lookupAll(".label").any { (it as Label).text.startsWith("Cargo is off") } })

        robot.interact { (view.noticeActions.children.single() as Button).fire() }
        robot.interact {
            runs.showNotice(
                "No cargo found.",
                listOf(TestRunAction("Install Rust…") {}, TestRunAction("Retry") {}),
                null,
            )
        }
        assertEquals(listOf("Install Rust…", "Retry"), onFx { view.noticeActions.children.map { (it as Button).text } })
        assertTrue(onFx { view.notice.lookupAll(".label").any { (it as Label).text == "No cargo found." } })

        robot.interact { runs.clear() }
        assertTrue(onFx { view.empty.isVisible })
        robot.interact { runs.showNotice("No cargo found.", emptyList(), null) }

        run(robot)

        assertFalse(onFx { view.notice.isVisible || view.notice.isManaged })
        assertFalse(onFx { view.empty.isVisible }, "the run shows")
        assertTrue("review" in calls)
    }

    @Test
    fun `Rerun, Rerun Failed and Stop follow the runs and act on them, and take no focus`(robot: FxRobot) {
        assertTrue(onFx { view.rerun.isDisable && view.rerunFailed.isDisable && view.stop.isDisable })
        val failedOnly = request("failed only")
        run(robot, request(rerunFailed = { failedOnly }))
        assertTrue(onFx { !view.stop.isDisable && !view.rerun.isDisable && view.rerunFailed.isDisable })

        print("suite lib unittests src/lib.rs", "fail lib bad")
        assertFalse(onFx { view.rerunFailed.isDisable })
        robot.interact { view.stop.fire() }
        waitUntil { !runs.running.get() }
        assertEquals(1, processes.single().stops)
        assertTrue(onFx { view.stop.isDisable })

        robot.interact { view.rerunFailed.fire() }
        assertEquals("failed only", onFx { runs.state.get().label })
        finish()
        robot.interact { view.rerun.fire() }
        assertEquals(3, processes.size)
        assertEquals("failed only", onFx { runs.state.get().label })
        assertFalse(
            onFx {
                listOf(view.rerun, view.rerunFailed, view.stop, view.hidePassed).any { it.isFocusTraversable }
            },
        )
        val buttons = listOf(view.rerun, view.rerunFailed, view.stop, view.hidePassed)
        assertEquals(
            buttons,
            onFx {
                listOf("#tests-rerun", "#tests-rerun-failed", "#tests-stop", "#tests-hide-passed")
                    .map { view.node.lookup(it) }
            },
        )
        assertEquals(listOf("Rerun", "Rerun Failed", "Stop", "Hide Passed"), onFx { buttons.map { it.tooltip.text } })
    }

    @Test
    fun `the status text follows the counts and the end, at a fixed width with the whole text in a tooltip`(
        robot: FxRobot,
    ) {
        run(robot)
        print("suite lib unittests src/lib.rs", "ok lib one", "ok lib two", "fail lib three", "ignore lib four")
        assertEquals("Running… 2 passed, 1 failed, 1 ignored", onFx { view.status.text })

        finish(101)

        val ended = onFx { view.status.text }
        assertTrue(Regex("""2 passed, 1 failed, 1 ignored · \d+\.\d s""").matches(ended), ended)
        val width = onFx { view.status.prefWidth(-1.0) }
        run(robot)
        print("build error[E0425]: cannot find value")
        finish(101)
        assertEquals("Build failed", onFx { view.status.text })
        assertEquals(width, onFx { view.status.prefWidth(-1.0) })
        assertEquals("Build failed", onFx { view.status.tooltip?.text })
        assertEquals("Build failed", onFx { view.status.drawnText() })
    }

    @Test
    fun `a run stopped for the next one ends without changing the shown status`(robot: FxRobot) {
        endWhenStopped = false
        run(robot, request("first"))
        val first = onFx { runs.state.get() }
        endWhenStopped = true

        run(robot, request("second"))
        // The run row's cell shows the second run before the first one ends.
        waitUntil { onFx { cellOf().lookupAll(".label").any { (it as Label).text == "second" } } }
        processes.first().apply {
            close()
            exit(143)
        }
        waitUntil { first.status.get() == TestRunStatus.Stopped }

        assertEquals("Running…", onFx { view.status.text })
        val runIcon = onFx { cellOf().lookup(".ikonli-font-icon") as FontIcon }
        assertEquals(statusIcon(TestNodeStatus.RUNNING), onFx { runIcon.iconLiteral })
    }

    @Test
    fun `a disposed view no longer follows the runs`(robot: FxRobot) {
        robot.interact { view.hidePassed.isSelected = true }
        run(robot)
        print("suite lib unittests src/lib.rs", "ok lib one")
        val rows = rows()
        val root = onFx { view.results.tree.root }
        val log = onFx { view.output.area.text }
        val status = onFx { view.status.text }

        robot.interact { view.dispose() }
        print("end lib", "suite doc doc-tests src/lib.rs", "fail doc two")
        finish(101)
        robot.interact { runs.showNotice("No cargo found.", emptyList(), null) }

        assertEquals(rows, rows())
        assertEquals(log, onFx { view.output.area.text })
        assertEquals(status, onFx { view.status.text })
        assertFalse(onFx { view.notice.isVisible })
        assertFalse(onFx { view.stop.isDisable }, "Stop no longer follows the run")
        run(robot)
        assertSame(root, onFx { view.results.tree.root }, "no tree for the next run")
    }

    @Test
    fun `passed icons are painted green and failed ones red, both lighter in the dark theme`(robot: FxRobot) {
        run(robot)
        print("suite lib unittests src/lib.rs", "ok lib good", "fail lib bad")

        val light = iconColors(robot, ColorScheme.LIGHT)
        val dark = iconColors(robot, ColorScheme.DARK)

        for ((passed, failed) in listOf(light, dark)) {
            assertTrue(passed.green > passed.red && passed.green > passed.blue, "green: $passed")
            assertTrue(failed.red > failed.green && failed.red > failed.blue, "red: $failed")
        }
        assertTrue(dark.first.brightness > light.first.brightness + 0.2, "passed: ${dark.first} vs ${light.first}")
        assertTrue(dark.second.brightness > light.second.brightness + 0.1, "failed: ${dark.second} vs ${light.second}")
    }

    @Test
    fun `the output's text and link underlines take the text colour for the area's background`(robot: FxRobot) {
        files["src/lib.rs"] = Path.of("/work/demo/src/lib.rs")
        // A dark area on a light window: the area's background alone decides (the dark theme sets both, darkTheme()).
        robot.interact { stage.scene.stylesheets += "data:text/css,.root { -fx-control-inner-background: %232b2b2b; }" }
        run(robot)
        print("plain output", "src/lib.rs:38")

        val segments =
            onFx {
                stage.scene.root.applyCss()
                view.output.area
                    .lookupAll(".text")
                    .filterIsInstance<TextExt>()
            }
        val fill = onFx { segments.single { it.text == "plain output" }.fill as Color }
        assertTrue(fill.brightness > 0.7, "light text: $fill")
        val underline = onFx { segments.single { it.text == "src/lib.rs:38" }.underlineColor as Color }
        assertTrue(underline.brightness > 0.7, "light underline: $underline")
    }

    @ParameterizedTest
    @EnumSource(ColorScheme::class)
    fun `a selected row paints an uncoloured icon and the name in its text colour, coloured icons on a halo`(
        scheme: ColorScheme,
        robot: FxRobot,
    ) {
        robot.interact { if (scheme == ColorScheme.DARK) darkTheme() }
        run(robot)
        print("suite lib unittests src/lib.rs", "ok lib good")
        robot.interact { view.results.tree.requestFocus() }
        assertTrue(onFx { view.results.tree.isFocused }, "the tree has the focus, its selection bar the accent")

        robot.interact {
            view.results.tree.selectionModel
                .select(itemAt("unittests src/lib.rs"))
        }
        val suite = cellOf("unittests src/lib.rs")
        val selectionText = onFx { suite.textFill as Color }
        assertTrue(selectionText.brightness > 0.7, "light text on the accent: $selectionText")
        assertEquals(selectionText, onFx { iconOf(suite).iconColor })
        assertEquals(selectionText, onFx { nameOf(suite).textFill })

        robot.interact {
            view.results.tree.selectionModel
                .select(itemAt("unittests src/lib.rs", "good"))
        }
        val good = cellOf("unittests src/lib.rs", "good")
        val green = onFx { iconOf(good).iconColor as Color }
        assertTrue(green.green > green.red && green.green > green.blue, "green: $green")
        assertTrue(onFx { iconOf(good).effect } is DropShadow, "a halo")
        assertEquals(selectionText, onFx { nameOf(good).textFill })
        assertEquals(null, onFx { iconOf(cellOf("unittests src/lib.rs")).effect })
    }

    private fun iconOf(cell: TreeCell<*>) = cell.lookup(".ikonli-font-icon") as FontIcon

    private fun nameOf(cell: TreeCell<*>) =
        cell.lookupAll(".label").filterIsInstance<Label>().first { "tests-detail" !in it.styleClass }

    /** The dark theme: its base colours (settings' theme.css), which the test has no theme stylesheet for. */
    private fun darkTheme() {
        stage.scene.stylesheets +=
            "data:text/css,.root { -fx-base: %233c3f41; -fx-control-inner-background: %232b2b2b; }"
        stage.scene.preferences.colorScheme = ColorScheme.DARK
    }

    /** The painted colours of the passed and the failed test's icon with the scene in [scheme]. */
    private fun iconColors(
        robot: FxRobot,
        scheme: ColorScheme,
    ): Pair<Color, Color> {
        robot.interact { stage.scene.preferences.colorScheme = scheme }
        val color = { name: String ->
            onFx { (cellOf("unittests src/lib.rs", name).lookup(".ikonli-font-icon") as FontIcon).iconColor as Color }
        }
        return color("good") to color("bad")
    }
}
