package dev.sluide.editors.preview

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.core.WrappingToolbar
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.MenuButton
import javafx.scene.control.ToggleButton
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.scene.web.WebEngine
import javafx.stage.Stage
import org.jsoup.nodes.Element
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.kordamp.ikonli.javafx.FontIcon
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The toolbar of a [PreviewFileView] as groups (ADR 0207): Export and the contributed groups in the leading side, the
 * mode toggles and the document zoom as groups with a compact form. Needs a display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewToolbarUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun viewOf(preview: Preview): PreviewFileView {
        val file = dir.resolve("a.txt").apply { writeText("a") }
        return fx { PreviewFileView(file, CoreHighlighters.json, preview) }
    }

    private fun show(robot: FxRobot): PreviewFileView =
        viewOf(ExportingPreview()).also { view -> robot.interact { container.children.setAll(view.node) } }

    private fun FxRobot.modeButton(mode: PreviewMode) =
        lookup(".preview-mode").queryAllAs(ToggleButton::class.java).single { it.text == mode.label }

    private fun toolbarOf(robot: FxRobot) = robot.lookup(".preview-toolbar").queryAs(WrappingToolbar::class.java)

    /** The group of the toolbar that holds [node] in one of its forms. */
    private fun groupOf(node: Node): ToolbarGroup? =
        generateSequence(node) { it.parent }.filterIsInstance<ToolbarGroup>().firstOrNull()

    /** An export that writes nothing: the preview only needs to offer one. */
    private class ExportingPreview : Preview {
        override fun load(
            engine: WebEngine,
            file: Path,
            text: String,
            dark: Boolean,
            root: Path,
        ) = engine.loadPage(PreviewPage.render(Element("body").text("x"), dark))

        override val exports =
            listOf(
                object : FileExport {
                    override val label = "X"

                    override fun target(file: Path): Path = file.resolveSibling("a.x")

                    override fun write(
                        file: Path,
                        text: String,
                        target: Path,
                    ): List<String> = emptyList()
                },
            )
    }

    @Test
    fun `Export is in the first group, after Soft Wrap, and shows in every mode`(robot: FxRobot) {
        val view = show(robot)
        val export = checkNotNull(view.export).button
        val group = fx { groupOf(view.source.softWrapButton) }

        assertSame(fx { toolbarOf(robot).leading.first() }, group)
        assertSame(group, fx { groupOf(export) }, "Export beside Soft Wrap")
        for (mode in PreviewMode.entries) {
            robot.interact { view.mode.set(mode) }
            assertTrue(fx { export.isVisible && export.isManaged }, "visible in $mode")
        }
    }

    @Test
    fun `groups contributed by the source follow the first group in order, show in Source and leave when removed`(
        robot: FxRobot,
    ) {
        val view = show(robot)
        val toolbar = toolbarOf(robot)
        val first = ToolbarGroup(listOf(Button("one")))
        val second = ToolbarGroup(listOf(Button("two")))
        val editors = mutableListOf<ExtensibleCodeEditor>()
        robot.interact {
            view.host =
                hostExtending(
                    CodeEditorExtensions().apply {
                        add {
                            editors += it
                            AutoCloseable {}
                        }
                    },
                )
        }
        val editor = editors.single()

        val firstHandle = fx { editor.addToolbarItems(listOf(first)) }
        val secondHandle = fx { editor.addToolbarItems(listOf(second)) }
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals<List<Node>>(listOf(first, second), fx { toolbar.leading.drop(1) })
        robot.interact { view.mode.set(PreviewMode.SOURCE) }
        assertTrue(fx { first.isVisible && first.isManaged && first.scene != null }, "shown in Source too")

        fx { firstHandle.close() }
        assertEquals<List<Node>>(listOf(second), fx { toolbar.leading.drop(1) })
        fx { secondHandle.close() }
        assertEquals(1, fx { toolbar.leading.size }, "only the first group is left")
    }

    private fun hostExtending(extensions: CodeEditorExtensions) =
        object : FileViewHost {
            private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }

    @Test
    fun `the mode toggles are one dropdown at a narrow width and three buttons at a wide one`(robot: FxRobot) {
        val view = show(robot)
        val menu = robot.lookup(".toggle-menu").queryAs(MenuButton::class.java)
        val group = checkNotNull(fx { groupOf(menu) }) { "the toggle menu is in a group" }
        val button = robot.modeButton(PreviewMode.SPLIT)

        assertFalse(fx { group.compactProperty.get() }, "wide: full")
        assertTrue(fx { button.parent.isVisible } && !fx { menu.parent.isVisible })

        robot.interact { (view.node as Region).maxWidth = 150.0 }
        robot.interact { container.layout() }
        assertTrue(fx { group.compactProperty.get() }, "narrow: compact")
        assertTrue(fx { menu.parent.isVisible } && !fx { button.parent.isVisible })
        assertEquals("Split", fx { menu.text }, "it shows the selected mode")
    }

    @Test
    fun `the document zoom takes no room in Source, in either form`(robot: FxRobot) {
        val view = show(robot)
        val zoomGroup = checkNotNull(fx { groupOf(view.zoom.node) }) { "the zoom is in a group" }
        assertSame(zoomGroup, fx { groupOf(view.zoom.compactNode) }, "both forms in one group")
        val modes = checkNotNull(fx { groupOf(robot.modeButton(PreviewMode.SPLIT)) })
        val toolbar = toolbarOf(robot)

        // The width of the toolbar in Source, where the zoom is hidden: the modes just fit as buttons.
        robot.interact { view.mode.set(PreviewMode.SOURCE) }
        robot.interact { container.layout() }
        val sourceWidth = fx { toolbar.prefWidth(-1.0) }
        robot.interact { (view.node as Region).maxWidth = sourceWidth }
        robot.interact { container.layout() }
        assertFalse(fx { modes.compactProperty.get() }, "the modes are buttons in Source at $sourceWidth")
        assertFalse(fx { zoomGroup.compactProperty.get() }, "the zoom takes no room, so it need not compact")

        // The same width in Split: the zoom has room to take, so groups compact.
        robot.interact { view.mode.set(PreviewMode.SPLIT) }
        robot.interact { container.layout() }
        assertTrue(fx { zoomGroup.compactProperty.get() }, "the zoom is compact in Split")

        // The risky transition: Split just too narrow for everything full (zoom compact, modes full), then Source.
        robot.interact { (view.node as Region).maxWidth = Region.USE_COMPUTED_SIZE }
        robot.interact { container.layout() }
        val splitWidth = fx { toolbar.prefWidth(-1.0) }
        robot.interact { (view.node as Region).maxWidth = splitWidth - 5 }
        robot.interact { container.layout() }
        assertTrue(fx { zoomGroup.compactProperty.get() && !modes.compactProperty.get() }, "zoom compact, modes full")
        robot.interact { view.mode.set(PreviewMode.SOURCE) }
        robot.interact { container.layout() }
        assertFalse(fx { view.zoom.compactNode.parent.isVisible }, "the compact form is hidden in Source")
        // A group without a shown node is not laid out (its width stays stale); what shows is that it is no longer
        // compacted for room it does not take, and that the modes still sit on the first group's row.
        assertFalse(fx { zoomGroup.compactProperty.get() }, "no compaction for a group without room")
        assertEquals(fx { toolbar.leading.first().layoutY }, fx { modes.layoutY }, "one row")
    }

    private fun liveToggle(robot: FxRobot): ToggleButton {
        assertEquals(1, robot.lookup(".preview-live-toggle").queryAll<Node>().size, "one Live Preview toggle")
        return robot.lookup(".preview-live-toggle").queryAs(ToggleButton::class.java)
    }

    private fun showLive(
        robot: FxRobot,
        preview: Preview = FakeLivePreview(),
    ): PreviewFileView {
        val file = dir.resolve("a.prv").apply { writeText("zero") }
        val view =
            fx {
                PreviewFileView(
                    file,
                    CoreHighlighters.json,
                    preview,
                    liveFloor = Duration.ofMillis(50),
                    liveLimit = Duration.ofMillis(30),
                )
            }
        robot.interact { container.children.setAll(view.node) }
        return view
    }

    @Test
    fun `the Live Preview toggle sits after Soft Wrap and before Export, shows while the preview shows`(
        robot: FxRobot,
    ) {
        val view = showLive(robot)
        val toggle = liveToggle(robot)
        val export = checkNotNull(view.export).button

        assertSame(fx { groupOf(view.source.softWrapButton) }, fx { groupOf(toggle) }, "in the first group")
        assertTrue(fx { toggle.localToScene(0.0, 0.0).x < export.localToScene(0.0, 0.0).x }, "before Export")
        assertTrue(
            fx {
                view.source.softWrapButton
                    .localToScene(0.0, 0.0)
                    .x < toggle.localToScene(0.0, 0.0).x
            },
            "after Soft Wrap",
        )
        for (mode in listOf(PreviewMode.SPLIT, PreviewMode.PREVIEW)) {
            robot.interact { view.mode.set(mode) }
            assertTrue(fx { toggle.isVisible && toggle.isManaged }, "shown in $mode")
        }
        robot.interact { view.mode.set(PreviewMode.SOURCE) }
        assertFalse(fx { toggle.isVisible || toggle.isManaged }, "not in Source")
    }

    @Test
    fun `a save-only preview has no Live Preview toggle`(robot: FxRobot) {
        showLive(robot, FakeLivePreview(liveUpdate = null))

        assertTrue(robot.lookup(".preview-live-toggle").queryAll<Node>().isEmpty())
    }

    @Test
    fun `the Live Preview toggle is icon-only, not focusable, and switches the view's live updates`(robot: FxRobot) {
        val view = showLive(robot)
        val toggle = liveToggle(robot)

        assertFalse(fx { toggle.isFocusTraversable })
        assertEquals("", fx { toggle.text.orEmpty() })
        assertIs<FontIcon>(fx { toggle.graphic })
        assertEquals("Live Preview", fx { toggle.tooltip.text })
        assertFalse(fx { toggle.isSelected }, "the view's own switch is off without a window")
        robot.interact { toggle.fire() }
        assertTrue(fx { view.liveEnabled.get() })
        robot.interact { view.liveEnabled.set(false) }
        assertFalse(fx { toggle.isSelected }, "follows the switch")
    }

    @Test
    fun `the Live Preview toggle looks blocked and says why while the file is too large, and stays clickable`(
        robot: FxRobot,
    ) {
        val view = showLive(robot)
        val toggle = liveToggle(robot)
        robot.interact { view.liveEnabled.set(true) }
        assertEquals(1.0, fx { toggle.apply { applyCss() }.opacity })

        // RELOAD: 20 ms + 2.5 ms per 1000 characters: 10 000 characters (45 ms) exceed the 30 ms limit.
        robot.interact { view.source.replaceText("x".repeat(10_000)) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.liveBlocked.get() } }
        WaitForAsyncUtils.waitForFxEvents()

        assertTrue(fx { "preview-live-blocked" in toggle.styleClass })
        assertEquals("Live Preview: too large for this file", fx { toggle.tooltip.text })
        assertTrue(fx { toggle.apply { applyCss() }.opacity < 1.0 }, "painted dimmed by the stylesheet")
        assertFalse(fx { toggle.isDisabled })
        robot.interact { toggle.fire() }
        assertFalse(fx { view.liveEnabled.get() }, "clickable")
        assertFalse(fx { "preview-live-blocked" in toggle.styleClass }, "not blocked while it is off")
        assertEquals("Live Preview", fx { toggle.tooltip.text })
    }
}
