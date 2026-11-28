package dev.sluide.codeintelligence.keypath

import dev.sluide.codeintelligence.CodeIntelligence
import dev.sluide.codeintelligence.EditorUiFixture
import dev.sluide.codeintelligence.KeyPathCrumb
import dev.sluide.codeintelligence.KeyPathLookup
import dev.sluide.codeintelligence.KeyPathPlace
import dev.sluide.codeintelligence.KeyPathTarget
import dev.sluide.codeintelligence.PySpec
import dev.sluide.codeintelligence.awaitTrue
import dev.sluide.codeintelligence.completion.CompletionFeature
import dev.sluide.codeintelligence.diagnostics.SourceDiagnosticsFeature
import dev.sluide.fileviewers.ExtensibleCodeEditor
import dev.sluide.languageservers.FakeLanguageServers
import javafx.application.Platform
import javafx.collections.FXCollections
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.control.Label
import javafx.scene.control.Tooltip
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/**
 * The key path status item in a real code view with a fake key path source: the crumbs of the place at the caret,
 * following the caret, shortened with a tooltip, a left-click jumping to a crumb with the focus kept in the text, a
 * right-click asking for the menu, dimmed while a change waits for its index, gone where no node is. What is shown when
 * is `KeyPathEditorTest`'s and `KeyPathCrumbsTest`'s. Needs a display: the status bar, the labels' layout, the
 * stylesheet's opacity, the mouse routing and the focus exist only in a shown code view.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class KeyPathStatusUiTest : EditorUiFixture() {
    @TempDir
    lateinit var dir: Path

    private lateinit var servers: FakeLanguageServers
    private lateinit var intelligence: CodeIntelligence
    private lateinit var sourceHandle: AutoCloseable

    /** The delays of the key path runner, kept until a test runs them. */
    private val delays = mutableListOf<() -> Unit>()

    /** How often the source indexed a text. */
    private val indexings = AtomicInteger()

    @Start
    fun start(stage: Stage) = startStage(stage)

    @AfterEach
    fun close() {
        closeView()
        fx { intelligence.close() }
        servers.close()
    }

    /**
     * An index whose nodes are the text's lines: a blank line has none; a line `deep` has ten crumbs `c0` to `c9`
     * jumping to the line's start plus their number; a line `bare` ten crumbs `b0` to `b9` without prefix or tooltip; any
     * other line the crumbs `root` (offset 0) and the line's text (jumping to its start), after the prefix
     * `doc <line + 1>` and with the tooltip `.<line text>`.
     */
    private class LineLookup(
        private val text: String,
    ) : KeyPathLookup {
        override fun at(offset: Int): KeyPathPlace? {
            val start = text.lastIndexOf('\n', offset - 1) + 1
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val line = text.substring(start, end)
            val number = text.substring(0, start).count { it == '\n' }
            return when {
                line.isBlank() -> {
                    null
                }

                line == "bare" -> {
                    KeyPathPlace(null, (0 until 10).map { KeyPathCrumb("b$it", start + it) }, emptyList(), null)
                }

                line == "deep" -> {
                    KeyPathPlace(null, (0 until 10).map { KeyPathCrumb("c$it", start + it) }, emptyList(), ".deep")
                }

                else -> {
                    val crumbs = listOf(KeyPathCrumb("root", 0), KeyPathCrumb(line, start))
                    KeyPathPlace("doc ${number + 1}", crumbs, emptyList(), ".$line")
                }
            }
        }

        override fun find(
            query: String,
            near: Int,
        ): KeyPathTarget = KeyPathTarget.NotFound(query)
    }

    /**
     * A `.json` editor with [text] whose key paths come from [LineLookup]; with [keepDelays] the runner's delays wait
     * in [delays] until a test runs them, else the real ones run.
     */
    private fun openKeyPaths(
        robot: FxRobot,
        text: String,
        keepDelays: Boolean = false,
    ): ExtensibleCodeEditor {
        servers = FakeLanguageServers(listOf(PySpec()), dir, dispatch = Platform::runLater)
        val feature =
            if (keepDelays) {
                KeyPathFeature(schedule = { _: Duration, action: () -> Unit ->
                    delays += action
                    AutoCloseable { delays -= action }
                })
            } else {
                KeyPathFeature()
            }
        intelligence =
            fx {
                CodeIntelligence(
                    servers.servers,
                    FXCollections.observableSet(),
                    CompletionFeature(),
                    SourceDiagnosticsFeature(),
                    feature,
                ) { emptyList() }
            }
        sourceHandle =
            fx {
                intelligence.addKeyPathSource({ it.toString().endsWith(".json") }, "JSON") { _, indexed, _ ->
                    indexings.incrementAndGet()
                    LineLookup(indexed)
                }
            }
        val editor = open(robot, dir.resolve("a.json"), text, listOf(intelligence))
        robot.interact { area().requestFocus() }
        return editor
    }

    /** The status item, `null` while it is not in the scene; FX thread. */
    private fun itemNow(): Parent? = view?.node?.lookup("#key-path-status") as Parent?

    /** The status item, `null` while it is not in the scene. */
    private fun item(): Parent? = fx { itemNow() }

    /** The status item's labels, without the placeholder that keeps its height; empty while it is not in the scene. */
    private fun labels(): List<Label> =
        fx {
            itemNow()
                ?.childrenUnmodifiable
                .orEmpty()
                .map { it as Label }
                .filter { "key-path-empty" !in it.styleClass }
        }

    /** The text of the tooltip installed on the whole status item, `null` for none. */
    private fun itemTooltip(): String? =
        fx { (itemNow()?.properties?.get("javafx.scene.control.Tooltip") as Tooltip?)?.text }

    /** The height of the text area once laid out. */
    private fun areaHeight(): Double =
        fx {
            container.applyCss()
            container.layout()
            area().layoutBounds.height
        }

    /** The texts of the status item's labels; empty while it is not in the scene. */
    private fun texts(): List<String> = labels().map { fx { it.text } }

    /** The label of the status item reading [text]. */
    private fun labelOf(text: String): Label = labels().single { fx { it.text } == text }

    /** Whether the status item has the style class `stale`. */
    private fun stale(): Boolean = fx { itemNow()?.styleClass?.contains("stale") == true }

    private fun statusBarShows() = fx { view?.node?.lookup(".code-status-bar")?.isVisible == true }

    /** Clicks [node] with [button] as a pointer does: pressed, released, clicked, at its centre. */
    private fun click(
        robot: FxRobot,
        node: Node,
        button: MouseButton = MouseButton.PRIMARY,
    ) {
        robot.interact {
            val bounds = node.localToScreen(node.boundsInLocal)
            val x = bounds.centerX
            val y = bounds.centerY
            val local = node.screenToLocal(x, y)
            val primary = button == MouseButton.PRIMARY
            for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                val event =
                    MouseEvent(
                        type,
                        local.x,
                        local.y,
                        x,
                        y,
                        button,
                        1,
                        false,
                        false,
                        false,
                        false,
                        primary,
                        false,
                        !primary,
                        true,
                        false,
                        true,
                        null,
                    )
                Event.fireEvent(node, event)
            }
        }
    }

    @Test
    fun `the crumbs of the place at the caret follow the caret and the text, indexed once after the last change`(
        robot: FxRobot,
    ) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")

        awaitTrue("the crumbs of line 1") { texts() == listOf("doc 1", "›", "root", "›", "alpha") }
        assertTrue(statusBarShows())

        robot.interact { editor.moveCaret(8) }
        awaitTrue("the crumbs of line 2") { texts() == listOf("doc 2", "›", "root", "›", "beta") }

        typeText(robot, "xy")
        awaitTrue("the crumbs of the changed line, indexed after the real delay") { "bexyta" in texts() }
        // The first keystroke's delay, had the second not cancelled it, would have ended within 300 ms of it.
        Thread.sleep(400)
        assertEquals(2, indexings.get(), "on opening, and once after the last change")
    }

    @Test
    fun `ten crumbs show the first, an ellipsis and the last six, the ellipsis and the item with the full path`(
        robot: FxRobot,
    ) {
        val editor = openKeyPaths(robot, "deep\nbare\n")

        awaitTrue("the crumbs") { texts().isNotEmpty() }

        assertEquals(
            listOf("c0", "›", "…", "›", "c4", "›", "c5", "›", "c6", "›", "c7", "›", "c8", "›", "c9"),
            texts(),
            "separators between the crumbs only",
        )
        val ellipsis = labelOf("…")
        assertEquals(".deep", fx { ellipsis.tooltip?.text })
        assertEquals(".deep", itemTooltip())

        robot.interact { editor.moveCaret(6) }
        awaitTrue("the place without a tooltip") { "b9" in texts() }
        assertNull(itemTooltip(), "the last place's tooltip went")
        val bareEllipsis = labelOf("…")
        assertNull(fx { bareEllipsis.tooltip }, "nor has its ellipsis one")
    }

    @Test
    fun `a left-click on a crumb moves the caret to its place, keeps the focus in the text, and Back returns`(
        robot: FxRobot,
    ) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        robot.interact { editor.moveCaret(8) }
        awaitTrue("the crumbs of line 2") { "beta" in texts() }
        val beyond = mutableListOf<MouseEvent>()
        robot.interact { container.addEventHandler(MouseEvent.MOUSE_CLICKED) { beyond += it } }

        click(robot, labelOf("root"))

        assertEquals(0, fx { editor.caretOffset })
        assertEquals(emptyList(), beyond, "the click is the crumb's alone")
        assertTrue(fx { area().scene.focusOwner === area() }, "the text keeps the focus")
        assertTrue(fx { intelligence.back() }, "recorded for Back")
        assertEquals(Triple(dir.resolve("a.json"), 1, 2), openedAt.last(), "Back opens where the caret was")
    }

    @Test
    fun `a right-click on the item asks for its menu at the pointer, its alone, and does not jump`(robot: FxRobot) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n")
        robot.interact { editor.moveCaret(8) }
        awaitTrue("the crumbs") { "beta" in texts() }
        val asked = mutableListOf<Pair<Double, Double>>()
        robot.interact { KeyPathEditors.of(editor)?.onStatusMenu = { x, y -> asked += x to y } }
        val label = labelOf("beta")

        click(robot, labelOf("root"), MouseButton.SECONDARY)
        assertEquals(8, fx { editor.caretOffset }, "a secondary click jumps nowhere")
        val beyond = mutableListOf<ContextMenuEvent>()
        robot.interact { container.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED) { beyond += it } }

        robot.interact {
            val bounds = label.localToScreen(label.boundsInLocal)
            val event =
                ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    1.0,
                    1.0,
                    bounds.minX + 1,
                    bounds.minY + 1,
                    false,
                    null,
                )
            Event.fireEvent(label, event)
        }

        assertEquals(1, asked.size)
        assertEquals(emptyList(), beyond, "no other menu opens")
        val bounds = fx { label.localToScreen(label.boundsInLocal) }
        assertEquals(bounds.minX + 1 to bounds.minY + 1, asked.single())
    }

    @Test
    fun `while a change waits for its index the place stays dimmed and its crumbs do not jump`(robot: FxRobot) {
        val editor = openKeyPaths(robot, "alpha\nbeta\n", keepDelays = true)
        robot.interact { editor.moveCaret(8) }
        awaitTrue("the crumbs of line 2") { "beta" in texts() }
        assertEquals(1.0, fx { itemNow()?.opacity })

        typeText(robot, "x")

        awaitTrue("dimmed") { stale() }
        robot.interact { itemNow()?.applyCss() }
        assertEquals(0.5, fx { itemNow()?.opacity }, "the stylesheet dims it")
        assertEquals(listOf("doc 2", "›", "root", "›", "beta"), texts(), "the last place stays")
        click(robot, labelOf("root"))
        assertEquals(9, fx { editor.caretOffset }, "a stale crumb does not jump")

        fx { delays.toList().also { delays.clear() } }.forEach { action -> fx { action() } }
        awaitTrue("fresh again") { "bexta" in texts() }
        assertFalse(stale())
    }

    @Test
    fun `where no node is the item shows nothing and the text keeps its height, detaching takes the item away`(
        robot: FxRobot,
    ) {
        val before = fx { KeyPathEditors.size }
        val editor = openKeyPaths(robot, "alpha\n\nbeta")
        awaitTrue("the crumbs") { "alpha" in texts() }
        val height = areaHeight()

        robot.interact { editor.moveCaret(6) }
        awaitTrue("nothing shown") { texts().isEmpty() }
        assertTrue(statusBarShows(), "the item stays in the bar")
        assertEquals(height, areaHeight(), "the text area keeps its height")

        robot.interact { editor.moveCaret(8) }
        awaitTrue("the item again") { "beta" in texts() }
        fx { sourceHandle.close() }
        assertNull(item())
        assertEquals(before, fx { KeyPathEditors.size }, "no registry entry left")
    }
}
