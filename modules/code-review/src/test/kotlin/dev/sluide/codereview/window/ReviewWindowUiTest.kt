package dev.sluide.codereview.window

import dev.sluide.codereview.ResolvedReview
import dev.sluide.codereview.ReviewException
import dev.sluide.codereview.ReviewScope
import dev.sluide.codereview.Reviews
import dev.sluide.codereview.list.LineActions
import dev.sluide.codereview.list.ReviewDiffView
import dev.sluide.codereview.model.ExpandDirection
import dev.sluide.codereview.model.ReviewLayout
import dev.sluide.codereview.model.ReviewRow
import dev.sluide.codereview.model.ReviewSelection
import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.settings.FontArea
import dev.sluide.settings.FontSettings
import dev.sluide.settings.SettingsStore
import javafx.beans.property.ReadOnlyObjectProperty
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.beans.property.SimpleObjectProperty
import javafx.collections.FXCollections
import javafx.event.Event
import javafx.geometry.Insets
import javafx.geometry.Rectangle2D
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.layout.Region
import javafx.scene.text.Font
import javafx.scene.text.Text
import javafx.stage.Screen
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.kordamp.ikonli.javafx.FontIcon
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A diff view that records what the window asks of it and stands where the test puts it. */
private class FakeDiffView : ReviewDiffView {
    override val node: Node = Region()
    override var onExpand: (String, Int, ExpandDirection) -> Unit = { _, _, _ -> }
    override var onViewedChanged: (String, Boolean) -> Unit = { _, _ -> }
    override var onCollapsedChanged: (String, Boolean) -> Unit = { _, _ -> }
    override var onLoadDiff: (String) -> Unit = {}
    override var lineActions: LineActions? = null
    override val topFile: ReadOnlyObjectProperty<String?> = ReadOnlyObjectWrapper<String?>(null).readOnlyProperty

    var cleared = 0
    var place = 0 to 0.0
    val scrolls = CopyOnWriteArrayList<Pair<Int, Double>>()

    override fun scrollToRow(
        index: Int,
        offset: Double,
    ) {
        scrolls += index to offset
    }

    override fun clearSelection() {
        cleared++
    }

    override fun firstVisible() = place

    override fun rowCell(index: Int): Node? = null
}

/** What needs a scene: the window's stage, its toggles, bars and overlay wired to the loader and the stored settings. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class ReviewWindowUiTest {
    @TempDir
    lateinit var dir: Path

    private lateinit var ide: Stage
    private val source = FakeSource(listOf(file("a.kt")))
    private val store by lazy { ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList()) }
    private val fonts by lazy {
        FontSettings(SettingsStore(dir.resolve("settings.properties")), FontSettings.systemDefaults())
    }
    private val viewers by lazy { DefaultTextFileViewer().let { FileViewers(listOf(it), it) } }
    private val reviews by lazy { Reviews(source, fonts, store, viewers) }
    private val project by lazy { dir.resolve("project") }

    @Start
    fun start(stage: Stage) {
        ide = stage
        stage.scene = Scene(Region(), 300.0, 200.0)
        stage.show()
    }

    private fun window(
        robot: FxRobot,
        actions: ReviewActions = ReviewActions({ _, _ -> }, {}),
    ): ReviewWindow {
        var window: ReviewWindow? = null
        robot.interact {
            window =
                ReviewWindow(
                    project,
                    ReviewScope.Branch("HEAD"),
                    ide,
                    Rectangle2D(0.0, 0.0, 800.0, 600.0),
                    source,
                    fonts,
                    ReviewPrefs(store),
                    { _, _ -> null },
                    actions,
                    diffViewFactory = { _, _ -> FakeDiffView() },
                ).also(ReviewWindow::show)
        }
        return checkNotNull(window)
    }

    /** [read] on the FX thread, where the window's state lives. */
    private fun <T> fx(read: () -> T): T = WaitForAsyncUtils.asyncFx<T>(read).get()

    private fun eventually(assertion: () -> Unit) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (true) {
            WaitForAsyncUtils.waitForFxEvents()
            val failure = runCatching(assertion).exceptionOrNull() ?: return
            if (System.nanoTime() > deadline) throw failure
            Thread.sleep(50) // polling for the review thread's result
        }
    }

    private fun loaded(window: ReviewWindow) = eventually { assertFalse(fx { window.loading.get() }, "loaded") }

    private fun ReviewWindow.fake() = diffView as FakeDiffView

    @Test
    fun `a window opens without an owner, with its title, sized after the IDE window, and the next one 30 px off`(
        robot: FxRobot,
    ) {
        robot.interact {
            reviews.open(project, ReviewScope.Branch("HEAD"), ide)
            reviews.open(project, ReviewScope.Branch("HEAD"), ide)
        }
        val (first, second) = fx { reviews.windows.map { it.stage } }
        val area = fx { Screen.getScreensForRectangle(ide.x, ide.y, ide.width, ide.height).first().visualBounds }
        // Sized by reviewWindowBounds from the IDE window, not from the screen.
        val expected = fx { reviewWindowBounds(area, Rectangle2D(ide.x, ide.y, ide.width, ide.height), 0) }

        eventually { assertEquals("Review – main..feature – project", fx { first.title }) }
        robot.interact {
            assertNull(first.owner)
            assertEquals(expected.width, first.width, 1.0)
            assertEquals(expected.height, first.height, 1.0)
            assertEquals(expected.minX, first.x, 1.0)
            assertEquals(expected.minY, first.y, 1.0)
            assertEquals(first.x + 30, second.x, 1.0)
            assertEquals(first.y + 30, second.y, 1.0)
        }
    }

    @Test
    fun `closeAll closes every window`(robot: FxRobot) {
        robot.interact {
            reviews.open(project, ReviewScope.Branch("HEAD"), ide)
            reviews.open(project, ReviewScope.Branch("HEAD"), ide)
        }
        val stages = fx { reviews.windows.map { it.stage } }

        robot.interact { reviews.closeAll() }

        robot.interact {
            assertTrue(stages.none { it.isShowing })
            assertTrue(reviews.windows.isEmpty())
        }
    }

    @Test
    fun `Shortcut+W closes the window and cancels its load`(robot: FxRobot) {
        val started = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        source.fileDiffsHook = { _, _, cancellation ->
            cancellation.onCancel { cancelled.countDown() }
            started.countDown()
            cancelled.await(10, TimeUnit.SECONDS)
        }
        val window = window(robot)
        assertTrue(started.await(10, TimeUnit.SECONDS))
        val mac = System.getProperty("os.name").contains("Mac", ignoreCase = true)

        robot.interact {
            Event.fireEvent(
                window.stage.scene.root,
                KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.W, false, !mac, false, mac),
            )
        }

        assertTrue(cancelled.await(10, TimeUnit.SECONDS), "the load is cancelled")
        robot.interact { assertFalse(window.stage.isShowing) }
    }

    /** The full-form nodes of each group of [side] of the toolbar, in order. */
    private fun groups(
        window: ReviewWindow,
        trailing: Boolean,
    ): List<List<Node>> =
        fx {
            val toolbar =
                window.stage.scene.root
                    .lookup(".review-toolbar") as WrappingToolbar
            (if (trailing) toolbar.trailing else toolbar.leading).map { group ->
                assertTrue(group is ToolbarGroup, "$group is a ToolbarGroup")
                val full = (group as Parent).childrenUnmodifiable.first { "toolbar-group-full" in it.styleClass }
                (full as Parent).childrenUnmodifiable.toList()
            }
        }

    @Test
    fun `the toolbar has the title and the pickers, then Hide whitespace and the layout toggles as groups`(
        robot: FxRobot,
    ) {
        val window = window(robot)

        assertEquals(
            listOf(
                listOf<Node>(window.pickers.title),
                listOf<Node>(window.pickers.baseButton, window.pickers.commitButton),
            ),
            groups(window, trailing = false),
        )
        val trailing = groups(window, trailing = true)
        assertEquals(
            listOf(listOf<Node>(window.hideWhitespace), window.layoutButtons.values.toList()),
            trailing,
        )
    }

    @Test
    fun `the title, the base and the commit picker keep the toolbar's width whatever their text, with a tooltip`(
        robot: FxRobot,
    ) {
        val window = window(robot)
        val bar =
            fx {
                window.stage.scene.root
                    .lookup(".review-toolbar") as WrappingToolbar
            }
        val pickers = window.pickers
        val long = "a very long subject of a commit that goes on and on and on and on and on and on and on and on"
        val cases =
            listOf(
                Triple("the title", pickers.title, listOf("short", "$long $long")),
                Triple("the base", pickers.baseButton, listOf("into: main", "into: feature/$long")),
                Triple("the commit", pickers.commitButton, listOf("All changes", "abc1234 $long")),
            )
        for ((name, control, texts) in cases) {
            val width = fx { bar.prefWidth(-1.0) }
            for (text in texts) {
                fx {
                    control.text = text
                    assertEquals(width, bar.prefWidth(-1.0), "the toolbar's width with $name '$text'")
                    assertEquals(text, control.tooltip?.text, "the tooltip of $name")
                }
            }
        }
    }

    @Test
    fun `the widest regular text of each picker is drawn whole, and an empty one has no tooltip`(robot: FxRobot) {
        val window = window(robot)
        val pickers = window.pickers
        val root = window.stage.scene.root
        val cases =
            listOf(
                pickers.title to ReviewPickers.WIDEST_TITLE,
                pickers.baseButton to ReviewPickers.WIDEST_BASE,
                pickers.commitButton to ReviewPickers.WIDEST_COMMIT,
            )
        for ((control, widest) in cases) {
            val drawn =
                fx {
                    control.text = widest
                    root.applyCss()
                    root.layout()
                    (control.lookup(".text") as Text).text
                }
            assertEquals(widest, drawn, "${control.styleClass} shows its widest text whole")
            fx {
                assertEquals(0.0, control.minWidth(-1.0), "${control.styleClass} may shrink below its text")
                for (none in listOf("", null)) {
                    control.text = none
                    assertNull(control.tooltip, "no tooltip for the text '$none' of ${control.styleClass}")
                }
            }
        }
        assertTrue(
            fx {
                pickers.title.font.style
                    .contains("Bold")
            },
            "the title is bold",
        )
    }

    @Test
    fun `the commit picker's arrow is a graphic after the text and stays when the text is cut`(robot: FxRobot) {
        val window = window(robot)
        val button = window.pickers.commitButton
        val root = window.stage.scene.root
        fx {
            button.text = "abc1234 " + "a very long subject ".repeat(20)
            root.applyCss()
            root.layout()
            val arrow = checkNotNull(button.graphic) { "no arrow graphic" }
            assertEquals(
                ReviewPickers.ARROW_SIZE,
                (arrow as FontIcon).iconSize,
                "the arrow is sized like the window's icons",
            )
            val text = button.lookup(".text") as Text
            assertTrue(text.text.endsWith("..."), "the text is cut: ${text.text}")
            val arrowRight = arrow.localToScene(arrow.layoutBounds).maxX
            val buttonRight = button.localToScene(button.layoutBounds).maxX
            assertTrue(arrowRight <= buttonRight, "the arrow is inside the button")
            assertTrue(
                arrow.localToScene(arrow.layoutBounds).minX >= text.localToScene(text.layoutBounds).maxX,
                "the arrow is after the text",
            )
        }
    }

    @Test
    fun `the pickers of a review not loaded yet have no commit text and a hidden commit button`() {
        val pickers =
            fx {
                ReviewPickers(
                    ReviewScope.Branch("HEAD"),
                    SimpleObjectProperty<ResolvedReview?>(null),
                    FXCollections.observableArrayList(),
                    SimpleObjectProperty<ReviewSelection>(ReviewSelection.All),
                    {},
                )
            }

        assertEquals("", fx { pickers.commitButton.text })
        assertFalse(fx { pickers.commitButton.isVisible })
    }

    @Test
    fun `the width of each picker follows its font and its padding`(robot: FxRobot) {
        val pickers = window(robot).pickers
        for (control in listOf(pickers.title, pickers.baseButton, pickers.commitButton)) {
            fx {
                val before = control.prefWidth(-1.0)
                control.padding = Insets(0.0, control.padding.right, 0.0, control.padding.left + 10.0)
                assertEquals(before + 10.0, control.prefWidth(-1.0), "${control.styleClass} with 10 px more padding")
                val padded = control.prefWidth(-1.0)
                control.font = Font.font(control.font.size * 2)
                assertTrue(control.prefWidth(-1.0) > padded, "${control.styleClass} with a bigger font")
            }
        }
    }

    @Test
    fun `the layout toggle sets the document's layout and is remembered`(robot: FxRobot) {
        val window = window(robot)

        robot.interact { window.layoutButtons.getValue(ReviewLayout.UNIFIED).fire() }

        robot.interact { assertEquals(ReviewLayout.UNIFIED, window.document.layout.get()) }
        eventually { assertEquals(ReviewLayout.UNIFIED, ReviewPrefs(store).read().layout) }
        // Clicking the selected one keeps it selected.
        robot.interact {
            window.layoutButtons.getValue(ReviewLayout.UNIFIED).fire()
            assertTrue(window.layoutButtons.getValue(ReviewLayout.UNIFIED).isSelected)
        }
    }

    @Test
    fun `the layout toggle keeps the line at the top of the diff`(robot: FxRobot) {
        val window = window(robot)
        loaded(window)
        val fake = window.fake()
        val anchor =
            fx {
                val row = window.document.rows.indexOfFirst { it is ReviewRow.SplitLine }
                fake.place = row to 4.0
                window.document.anchorAt(row)
            }

        robot.interact { window.layoutButtons.getValue(ReviewLayout.UNIFIED).fire() }

        assertEquals(fx { window.document.rowOf(anchor) } to 4.0, fake.scrolls.last())
    }

    @Test
    fun `the whitespace toggle reloads the diffs with the flag and is remembered`(robot: FxRobot) {
        val window = window(robot)
        loaded(window)

        robot.interact { window.hideWhitespace.fire() }

        eventually { assertEquals(listOf(listOf("a.kt") to false, listOf("a.kt") to true), source.diffCalls.toList()) }
        assertEquals(1, source.scopes.size, "no new resolve")
        eventually { assertTrue(ReviewPrefs(store).read().hideWhitespace) }
    }

    @Test
    fun `the whitespace toggle keeps the header of the file at the top`(robot: FxRobot) {
        val window = window(robot)
        loaded(window)
        val fake = window.fake()
        robot.interact { fake.place = window.document.rows.indexOfFirst { it is ReviewRow.SplitLine } to 4.0 }

        robot.interact { window.hideWhitespace.fire() }

        assertEquals(fx { window.document.headerRow("a.kt") } to 0.0, fake.scrolls.last())
    }

    @Test
    fun `the diff is in the editor font`(robot: FxRobot) {
        val window = window(robot)

        val css = fonts.font(FontArea.EDITOR).get().toCss()

        eventually { assertEquals(css, fx { window.diffView.node.style }) }
    }

    @Test
    fun `an empty or failed review shows its message over the diff, a review with files does not`(robot: FxRobot) {
        source.files = emptyList()
        val empty = window(robot)
        eventually { assertEquals("No changes in main..feature.", fx { empty.overlay.text }) }
        robot.interact {
            assertTrue(empty.overlay.isVisible)
            assertFalse(empty.diffView.node.isVisible)
        }

        source.resolved = { throw ReviewException("bad ref") }
        val failed = window(robot)
        eventually { assertEquals("Could not read the review: bad ref", fx { failed.overlay.text }) }
        robot.interact {
            assertTrue(failed.overlay.isVisible)
            assertTrue(failed.retryButton.isVisible)
            assertFalse(failed.diffView.node.isVisible)
            assertFalse(empty.retryButton.isVisible, "an empty review has nothing to retry")
        }
        // The cause is gone: Reload reads the review again, also after a failed first resolve.
        source.resolved = { review() }
        source.files = listOf(file("a.kt"))
        robot.interact { failed.retryButton.fire() }
        loaded(failed)
        robot.interact {
            assertFalse(failed.overlay.isVisible)
            assertFalse(failed.retryButton.isVisible)
        }

        source.resolved = { review() }
        source.files = listOf(file("a.kt"))
        val shown = window(robot)
        loaded(shown)
        robot.interact {
            assertFalse(shown.overlay.isVisible)
            assertTrue(shown.diffView.node.isVisible)
        }
    }

    @Test
    fun `a changed fingerprint shows the notice bar after repositoryChanged, and Reload hides it`(robot: FxRobot) {
        robot.interact { reviews.open(project, ReviewScope.Branch("HEAD"), ide) }
        val window = fx { reviews.windows.single() }
        loaded(window)
        robot.interact { assertFalse(window.noticeBar.isVisible) }

        source.print = "changed"
        robot.interact { reviews.repositoryChanged() }

        eventually { robot.interact { assertTrue(window.noticeBar.isVisible && window.noticeBar.isManaged) } }
        robot.interact { window.reloadButton.fire() }
        eventually { assertEquals(2, source.scopes.size) }
        eventually { robot.interact { assertFalse(window.noticeBar.isVisible) } }
    }

    @Test
    fun `the window gaining the focus checks whether the review changed`(robot: FxRobot) {
        val window = window(robot)
        loaded(window)
        source.print = "changed"

        // The IDE window has the focus, then the review window gets it back.
        robot.interact { ide.requestFocus() }
        robot.interact { window.stage.requestFocus() }

        eventually { robot.interact { assertTrue(window.noticeBar.isVisible) } }
    }

    @Test
    fun `the diff view's context menus reach the actions of the window with the project's root`(robot: FxRobot) {
        val opened = CopyOnWriteArrayList<Pair<Path, Int?>>()
        val histories = CopyOnWriteArrayList<Path>()
        val window = window(robot, ReviewActions({ path, line -> opened += path to line }, { histories.add(it) }))
        loaded(window)

        val lineActions = assertNotNull(fx { window.fake().lineActions })
        fx {
            lineActions.openFile(lineActions.root.resolve("a.txt"), 4)
            lineActions.showHistory(lineActions.root.resolve("a.txt"))
        }

        assertEquals(window.root, lineActions.root)
        assertEquals(listOf<Pair<Path, Int?>>(window.root.resolve("a.txt") to 4), opened)
        assertEquals(listOf(window.root.resolve("a.txt")), histories)
    }

    @Test
    fun `Reload, from the button or the API, clears the diff's line selection first`(robot: FxRobot) {
        val window = window(robot)
        loaded(window)
        assertEquals(0, fx { window.fake().cleared })

        robot.interact { window.reloadButton.fire() }
        assertEquals(1, fx { window.fake().cleared })
        loaded(window)
        robot.interact { window.reload() }

        assertEquals(2, fx { window.fake().cleared })
    }
}
