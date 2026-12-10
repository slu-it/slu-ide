package dev.sluide.editors.intelligence.status

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.EditorUiFixture
import dev.sluide.editors.intelligence.KeyPathCrumb
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import dev.sluide.editors.intelligence.KeyPathTarget
import dev.sluide.editors.intelligence.PySpec
import dev.sluide.editors.intelligence.SourceBanner
import dev.sluide.editors.intelligence.SourceStatus
import dev.sluide.editors.intelligence.StatusAction
import dev.sluide.editors.intelligence.StatusSource
import dev.sluide.editors.intelligence.awaitTrue
import dev.sluide.languageservers.FakeLanguageServers
import javafx.application.Platform
import javafx.collections.FXCollections
import javafx.scene.Parent
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.Region
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The status of a status source in a real code view: its label at the right end of the status bar behind the key path
 * crumbs, with its tooltip, its menu running an action with the editor; its banner above the text with a button per
 * action, gone when the source has none. When the source runs is `StatusFeatureTest`'s. Needs a display: the status
 * bar's layout, the context menu, the banner and the mouse routing exist only in a shown code view.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class SourceStatusUiTest : EditorUiFixture() {
    @TempDir
    lateinit var dir: Path

    private lateinit var servers: FakeLanguageServers
    private lateinit var intelligence: CodeIntelligence
    private lateinit var keyPaths: AutoCloseable
    private lateinit var statuses: AutoCloseable

    /** How often the status source ran. */
    private val runs = AtomicInteger()

    /** The status the source answers now. */
    @Volatile
    private var answer: SourceStatus? = null

    /** The labels of the actions run, with the editor each ran with. */
    private val ran: MutableList<Pair<String, ExtensibleCodeEditor>> = Collections.synchronizedList(mutableListOf())

    private fun action(label: String) = StatusAction(label) { editor -> ran += label to editor }

    @Start
    fun start(stage: Stage) = startStage(stage)

    @AfterEach
    fun close() {
        closeView()
        fx { intelligence.close() }
        servers.close()
    }

    /** One crumb, `root`, wherever the caret is. */
    private object Root : KeyPathLookup {
        override fun at(offset: Int) = KeyPathPlace(null, listOf(KeyPathCrumb("root", 0)), emptyList(), null)

        override fun find(
            query: String,
            near: Int,
        ): KeyPathTarget = KeyPathTarget.NotFound(query)
    }

    /** A `.json` editor with key paths ([Root]) and the status of [answer], all with their real delays. */
    private fun openStatus(robot: FxRobot): ExtensibleCodeEditor {
        servers = FakeLanguageServers(listOf(PySpec()), dir, dispatch = Platform::runLater)
        intelligence = fx { CodeIntelligence(servers.servers, FXCollections.observableSet()) { emptyList() } }
        fx {
            keyPaths = intelligence.addKeyPathSource({ true }, "JSON") { _, _, _ -> Root }
            statuses =
                intelligence.addStatusSource(
                    { true },
                    object : StatusSource {
                        override fun status(
                            file: Path,
                            text: String,
                            cancelled: () -> Boolean,
                        ): SourceStatus? {
                            runs.incrementAndGet()
                            return answer
                        }
                    },
                )
        }
        val editor = open(robot, dir.resolve("a.json"), "{}\n", listOf(intelligence))
        robot.interact { area().requestFocus() }
        return editor
    }

    /** The status label, `null` while it is not in the scene. */
    private fun label(): Label? = fx { view?.node?.lookup("#source-status .source-status-label") as Label? }

    /** The status banner, `null` while it is not in the scene. */
    private fun banner(): Parent? = fx { view?.node?.lookup("#source-status-banner") as Parent? }

    /** The context menus showing. */
    private fun menus(): List<ContextMenu> =
        fx { Window.getWindows().filterIsInstance<ContextMenu>().filter { it.isShowing } }

    /** The label is the last source item of the status line (ADR 0213): behind the crumbs, right before the metrics. */
    private fun assertBehindTheCrumbsBeforeTheMetrics() {
        val (label, crumbs, metric) =
            fx {
                val node = checkNotNull(view).node
                node.applyCss()
                (node as Parent).layout()
                listOf(label(), node.lookup("#key-path-status"), node.lookup(".status-characters"))
                    .map { checkNotNull(it).localToScreen(it.boundsInLocal) }
            }
        assertTrue(label.minX > crumbs.maxX, "behind the crumbs")
        val gap = metric.minX - label.maxX
        assertTrue(gap > 0 && gap < 20, "right before the first metric: ${label.maxX}, ${metric.minX}")
    }

    @Test
    fun `the label sits behind the crumbs before the metrics, a left-click's menu runs an action, a refresh renews it`(
        robot: FxRobot,
    ) {
        answer = SourceStatus("Schema: Package", "package.json from the catalog", listOf(action("No Schema")), null)
        val editor = openStatus(robot)
        awaitTrue("the label") { label()?.text == "Schema: Package" }
        awaitTrue("the crumbs") { fx { view?.node?.lookup(".key-path-crumb") } != null }

        assertBehindTheCrumbsBeforeTheMetrics()
        assertEquals("package.json from the catalog", fx { label()?.tooltip?.text })
        assertEquals(0.8, fx { label()?.opacity }, "muted by its stylesheet")

        // Crumbs of another key path source, added to the bar after the label, go before it again.
        fx {
            keyPaths.close()
            keyPaths = intelligence.addKeyPathSource({ true }, "JSON") { _, _, _ -> Root }
        }
        awaitTrue("the new crumbs") { fx { view?.node?.lookup(".key-path-crumb") } != null }
        assertBehindTheCrumbsBeforeTheMetrics()

        click(robot, checkNotNull(label()), MouseButton.SECONDARY)
        assertEquals(emptyList(), menus(), "a right-click opens no actions menu")
        val beyond = mutableListOf<MouseEvent>()
        robot.interact { container.addEventHandler(MouseEvent.MOUSE_CLICKED) { beyond += it } }
        val centre = fx { checkNotNull(label()).let { it.localToScreen(it.boundsInLocal) } }
        click(robot, checkNotNull(label()))
        click(robot, checkNotNull(label()))
        awaitTrue("the menu") { menus().isNotEmpty() }
        assertEquals(1, menus().size, "a second click replaces the menu")
        assertEquals(emptyList(), beyond, "the click is the label's alone")
        assertTrue(fx { abs(menus().single().anchorX - centre.centerX) < 2 }, "at the pointer's x")
        assertTrue(fx { abs(menus().single().anchorY - centre.centerY) < 2 }, "at the pointer's y")
        val item = fx { menus().single().items.single() }
        assertEquals("No Schema", fx { item.text })
        robot.interact { item.fire() }
        assertEquals(listOf("No Schema" to editor), ran.toList())

        // Refreshing the file shows the source's new status at once, without a change of the text; the same tooltip
        // text keeps the tooltip, so one open on the label stays.
        val tooltip = fx { label()?.tooltip }
        answer = SourceStatus("Schema: same", "package.json from the catalog", emptyList(), null)
        fx { intelligence.refreshSources(dir.resolve("a.json")) }
        awaitTrue("the refreshed label") { label()?.text == "Schema: same" }
        assertSame(tooltip, fx { label()?.tooltip }, "the same tooltip")
        answer = SourceStatus("Schema: none", null, emptyList(), null)
        fx { intelligence.refreshSources(dir.resolve("a.json")) }
        awaitTrue("the label refreshed again") { label()?.text == "Schema: none" }
        assertNull(fx { label()?.tooltip }, "and its tooltip with it")
    }

    @Test
    fun `the banner shows the message, its button runs the action, and a status without one takes it away`(
        robot: FxRobot,
    ) {
        val download = SourceBanner("The JSON Schema for X is on example.org.", listOf(action("Download")))
        answer = SourceStatus("Schema: X", null, emptyList(), download)
        val editor = openStatus(robot)

        awaitTrue("the banner") { banner() != null }
        assertEquals(
            listOf("The JSON Schema for X is on example.org."),
            fx { checkNotNull(banner()).lookupAll(".label").filter { it !is Button }.map { (it as Label).text } },
        )
        val button = fx { checkNotNull(banner()).lookup("#source-status-banner-action-0") as Button }
        assertEquals("Download", fx { button.text })
        val (buttonEnd, bannerEnd) =
            fx {
                val node = checkNotNull(view).node
                node.applyCss()
                (node as Parent).layout()
                val shown = checkNotNull(banner())
                button.localToScene(button.boundsInLocal).maxX to shown.localToScene(shown.layoutBounds).maxX
            }
        assertTrue(bannerEnd - buttonEnd < 20, "a short message leaves the button at the right end: $buttonEnd")
        click(robot, button)
        assertEquals(listOf("Download" to editor), ran.toList())
        assertTrue(fx { area().isFocused }, "the button takes no focus")

        answer = SourceStatus("Schema: X", null, emptyList(), null)
        // Two changes in one go, so no gap between them can let the first one's delay end.
        robot.interact { repeat(2) { editor.applyEdits(listOf(OffsetEdit(0, 0, " "))) } }
        awaitTrue("the banner gone after the real delay") { banner() == null }
        // The first change's delay, had the second not cancelled it, would have ended with the second's.
        Thread.sleep(400)
        assertEquals(2, runs.get(), "on opening, and once after the last change")
    }

    @Test
    fun `a long banner message wraps, its buttons keep their size at the right end, centred, on a banner's fill`(
        robot: FxRobot,
    ) {
        val long = "The JSON Schema for this file is on a host that is not bundled with the app. ".repeat(4)
        answer = SourceStatus("Schema: X", null, emptyList(), SourceBanner(long, listOf(action("Download"))))
        openStatus(robot)
        awaitTrue("the banner") { banner() != null }

        val (message, button, bar) =
            fx {
                val node = checkNotNull(view).node
                node.applyCss()
                (node as Parent).layout()
                val shown = checkNotNull(banner())
                Triple(shown.lookup(".label") as Label, shown.lookup(".button") as Button, shown as Region)
            }
        fx {
            assertTrue(message.height > 2 * message.font.size * 1.5, "wrapped: ${message.height}")
            assertTrue(button.width >= button.prefWidth(-1.0) - 0.5, "the button keeps its size")
            val buttonBounds = button.localToScene(button.boundsInLocal)
            val barBounds = bar.localToScene(bar.layoutBounds)
            assertTrue(barBounds.maxX - buttonBounds.maxX < 20, "at the right end")
            assertTrue(abs(buttonBounds.centerY - barBounds.centerY) < 2, "centred")
            assertTrue(
                bar.background
                    ?.fills
                    .orEmpty()
                    .isNotEmpty(),
                "the banners' fill",
            )
        }
    }

    @Test
    fun `a banner with the same message and button labels stays, its button running the newest action`(
        robot: FxRobot,
    ) {
        val old = SourceBanner("m", listOf(StatusAction("Download") { editor -> ran += "old" to editor }))
        answer = SourceStatus("Schema: X", null, emptyList(), old)
        val editor = openStatus(robot)
        awaitTrue("the banner") { banner() != null }
        val shown = banner()

        val new = SourceBanner("m", listOf(StatusAction("Download") { target -> ran += "new" to target }))
        answer = SourceStatus("Schema: Y", null, emptyList(), new)
        typeText(robot, " ")
        awaitTrue("the next status") { label()?.text == "Schema: Y" }

        assertSame(shown, banner(), "the same banner node")
        click(robot, fx { checkNotNull(banner()).lookup("#source-status-banner-action-0") })
        assertEquals(listOf("new" to editor), ran.toList())

        answer = SourceStatus("Schema: Y", null, emptyList(), SourceBanner("m2", new.actions))
        typeText(robot, " ")
        awaitTrue("another message shows") { messageOf(banner()) == "m2" }
        val retry = listOf(StatusAction("Retry") {})
        answer = SourceStatus("Schema: Y", null, emptyList(), SourceBanner("m2", retry))
        typeText(robot, " ")
        awaitTrue("another button shows") {
            fx { (banner()?.lookup("#source-status-banner-action-0") as Button?)?.text } == "Retry"
        }
    }

    /** The message of [banner], `null` without one. */
    private fun messageOf(banner: Parent?): String? = fx { (banner?.lookup(".label") as Label?)?.text }

    @Test
    fun `no status shows no label, also after crumbs return, a status gone takes the label, a closed source the menu`(
        robot: FxRobot,
    ) {
        openStatus(robot)
        awaitTrue("the crumbs") { fx { view?.node?.lookup(".key-path-crumb") } != null }
        fx {
            keyPaths.close()
            keyPaths = intelligence.addKeyPathSource({ true }, "JSON") { _, _, _ -> Root }
        }
        assertNull(label(), "keeping the item last added none")

        answer = SourceStatus("Schema: X", null, emptyList(), null)
        typeText(robot, " ")
        awaitTrue("the label") { label()?.text == "Schema: X" }
        answer = null
        typeText(robot, " ")
        awaitTrue("the label gone after the real delay") { label() == null }

        answer = SourceStatus("Schema: X", null, listOf(action("No Schema")), SourceBanner("m", emptyList()))
        typeText(robot, " ")
        awaitTrue("the label again") { label()?.text == "Schema: X" }
        click(robot, checkNotNull(label()))
        awaitTrue("the menu") { menus().size == 1 }
        fx { statuses.close() }
        assertNull(label(), "the source closed takes its label away")
        assertNull(banner(), "and its banner")
        assertEquals(emptyList(), menus(), "and its menu")
    }
}
