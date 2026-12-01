package dev.sluide.ide.codeintelligence

import dev.sluide.editors.jsonyaml.schema.JsonSchemas
import dev.sluide.editors.jsonyaml.schema.SchemaTestRefs
import dev.sluide.editors.jsonyaml.schema.testDownloadListeners
import dev.sluide.editors.jsonyaml.schema.testInMemorySchemaChoices
import dev.sluide.editors.jsonyaml.schema.testJsonSchemas
import dev.sluide.ide.MainWindowUiFixture
import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaStore
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.Labeled
import javafx.scene.control.ListView
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.text.Text
import javafx.stage.Popup
import javafx.stage.Stage
import javafx.stage.Window
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * JSON Schema in the JSON and YAML editors of the main window (ADR 0200): `CodeIntelligenceWiring` registers the
 * diagnostics, completion, hover and status sources of the schema. What a schema says is json-schema's, the sources'
 * mapping is `JsonYamlSchemaStatusTest`'s and its neighbours'; here only that each source is wired, in the shown
 * editor. The banner's download is faked, so nothing touches the network.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowJsonYamlSchemaUiTest : MainWindowUiFixture() {
    private val downloads = AtomicInteger()

    override val jsonSchemas: JsonSchemas by lazy {
        val store = SchemaStore(settingsDir.resolve("schemas"))
        testJsonSchemas(store, SchemaCatalog(), testInMemorySchemaChoices(), SchemaTestRefs.copies()) { _, _ ->
            downloads.incrementAndGet()
            DownloadResult(false, "Could not reach example.invalid.")
        }
    }

    @Start
    fun start(stage: Stage) {
        startView(stage)
    }

    private fun open(
        robot: FxRobot,
        name: String,
        text: String,
    ): CodeArea {
        val file = project.resolve(name).apply { parent.createDirectories() }.apply { writeText(text) }
        robot.interact {
            projectService.open(project)
            editorArea.open(file)
        }
        eventually(robot) { assertTrue(robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size == 1) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
        robot.interact { area.requestFocus() }
        eventually(robot) { assertTrue(area.isFocused, "the test needs the focus in the source") }
        return area
    }

    private fun underlined(robot: FxRobot): Boolean = robot.lookup(".diagnostic-warning").queryAll<Node>().isNotEmpty()

    private fun statusLabel(robot: FxRobot): String? =
        robot
            .lookup("#source-status .source-status-label")
            .queryAllAs(Label::class.java)
            .singleOrNull()
            ?.text

    private fun popupsWith(styleClass: String): List<Popup> =
        WaitForAsyncUtils
            .asyncFx<List<Popup>> {
                Window.getWindows().filterIsInstance<Popup>().filter { popup ->
                    popup.isShowing && popup.content.any { styleClass in it.styleClass }
                }
            }.get()

    private fun press(
        robot: FxRobot,
        area: CodeArea,
        code: KeyCode,
        control: Boolean = false,
    ) = robot.interact {
        Event.fireEvent(area, KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, control, false, false))
    }

    private fun bannerTexts(robot: FxRobot): List<String> =
        robot.lookup("#source-status-banner").queryAllAs(Parent::class.java).flatMap { banner ->
            banner.lookupAll("*").mapNotNull { (it as? Labeled)?.text ?: (it as? Text)?.text }
        }

    private fun bannerButton(
        robot: FxRobot,
        text: String,
    ): Button? =
        robot
            .lookup("#source-status-banner .button")
            .queryAllAs(Button::class.java)
            .firstOrNull { it.text == text }

    @Test
    fun `a wrong type in a package json shows a schema warning`(robot: FxRobot) {
        open(robot, "package.json", "{\"name\": 5}")

        eventually(robot) { assertTrue(underlined(robot), "underlined") }
    }

    @Test
    fun `Ctrl+Space in a package json offers the schema's keys`(robot: FxRobot) {
        val area = open(robot, "package.json", "{\"na\"}")
        robot.interact { area.moveTo(3) }

        press(robot, area, KeyCode.SPACE, control = true)

        eventually(robot) {
            val items =
                popupsWith("caret-popup").flatMap { popup ->
                    val list = popup.content.single().lookup(".caret-popup-list") as ListView<*>
                    list.items.map { it.toString() }
                }
            assertTrue(items.any { it.contains("name") }, "the popup offers name: $items")
        }
    }

    @Test
    fun `F1 on a key of a workflow shows the schema's name in the hover`(robot: FxRobot) {
        val area = open(robot, ".github/workflows/ci.yml", "name: x\n")
        robot.interact { area.moveTo(1) }

        press(robot, area, KeyCode.F1)

        eventually(robot) {
            val texts =
                popupsWith("hover-popup").flatMap { popup ->
                    WaitForAsyncUtils
                        .asyncFx<List<String>> {
                            popup.content
                                .single()
                                .lookupAll("*")
                                .mapNotNull { (it as? Text)?.text }
                        }.get()
                }
            assertTrue(texts.any { "GitHub Workflow" in it }, "the hover names the schema: $texts")
        }
    }

    private fun completionItems(): List<String> =
        popupsWith("caret-popup").flatMap { popup ->
            WaitForAsyncUtils
                .asyncFx<List<String>> {
                    (popup.content.single().lookup(".caret-popup-list") as ListView<*>).items.map { it.toString() }
                }.get()
        }

    private fun hoverTexts(): List<String> =
        popupsWith("hover-popup").flatMap { popup ->
            WaitForAsyncUtils
                .asyncFx<List<String>> {
                    popup.content
                        .single()
                        .lookupAll("*")
                        .mapNotNull { (it as? Text)?.text }
                }.get()
        }

    @Test
    fun `a wrong type in a workflow shows a schema warning`(robot: FxRobot) {
        open(robot, ".github/workflows/ci.yml", "on: push\njobs: 5\n")

        eventually(robot) { assertTrue(underlined(robot), "underlined") }
    }

    @Test
    fun `Ctrl+Space in a workflow offers the schema's keys`(robot: FxRobot) {
        val area = open(robot, ".github/workflows/ci.yml", "na\n")
        robot.interact { area.moveTo(2) }

        press(robot, area, KeyCode.SPACE, control = true)

        eventually(robot) { assertTrue(completionItems().any { it.contains("name") }, "offers name") }
    }

    @Test
    fun `F1 on a key of a package json shows the schema's description of it`(robot: FxRobot) {
        val area = open(robot, "package.json", "{\"name\": \"a\"}")
        robot.interact { area.moveTo(3) }

        press(robot, area, KeyCode.F1)

        eventually(robot) {
            val texts = hoverTexts()
            assertTrue(texts.any { "The name of the package." in it }, "the hover describes name: $texts")
        }
    }

    @Test
    fun `a download ended from one editor refreshes the banner of the other editors with the same schema`(
        robot: FxRobot,
    ) {
        val remote = "{\"\$schema\": \"https://example.invalid/some/s.json\"}"
        val first = project.resolve("x.json").apply { writeText(remote) }
        val second = project.resolve("y.json").apply { writeText(remote) }
        robot.interact {
            projectService.open(project)
            editorArea.open(first)
            editorArea.open(second)
        }
        eventually(robot) { assertTrue(bannerButton(robot, "Download") != null, "the second editor offers it") }

        robot.interact { checkNotNull(bannerButton(robot, "Download")).fire() }
        eventually(robot) { assertTrue(bannerButton(robot, "Retry") != null, "the second editor shows the failure") }
        robot.interact { editorArea.open(first) }

        eventually(robot) {
            val texts = bannerTexts(robot)
            assertTrue("Could not reach example.invalid." in texts, "the first editor was refreshed too: $texts")
        }
    }

    @Test
    fun `a txt editor gets no schema source, even with a schema chosen for it`(robot: FxRobot) {
        val notes = project.resolve("notes.txt")
        SchemaTestRefs.choosePackageJson(jsonSchemas, notes)
        val area = open(robot, "notes.txt", "{\"name\": 5,}]")
        robot.interact { area.moveTo(3) }

        press(robot, area, KeyCode.SPACE, control = true)
        press(robot, area, KeyCode.F1)

        // No signal says that nothing comes: a short wait, longer than a source takes to answer.
        WaitForAsyncUtils.sleep(700, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(null, statusLabel(robot), "no status")
        assertTrue(!underlined(robot), "no warning")
        assertTrue(!robot.lookup(".diagnostic-error").queryAll<Node>().isNotEmpty(), "no error")
        assertEquals(emptyList(), completionItems(), "no completion")
        assertEquals(emptyList(), hoverTexts(), "no hover")
    }

    @Test
    fun `a schema path outside the folder of the file is read inside the window's project folder`(robot: FxRobot) {
        project.resolve("s.json").writeText("{}")

        open(robot, "sub/d.json", "{\"\$schema\": \"../s.json\"}")

        eventually(robot) { assertEquals("Schema: s.json", statusLabel(robot)) }
    }

    @Test
    fun `closing the window's code intelligence stops it listening for ended downloads`(robot: FxRobot) {
        open(robot, "package.json", "{}")
        assertEquals(1, jsonSchemas.testDownloadListeners)

        WaitForAsyncUtils.asyncFx { codeIntelligences.single().close() }.get()

        assertEquals(0, jsonSchemas.testDownloadListeners)
    }

    @Test
    fun `the status label names the schema of the file`(robot: FxRobot) {
        open(robot, ".github/workflows/ci.yml", "name: x\n")

        eventually(robot) { assertEquals("Schema: GitHub Workflow", statusLabel(robot)) }
    }

    @Test
    fun `No Schema from the status menu removes the warning`(robot: FxRobot) {
        open(robot, "package.json", "{\"name\": 5}")
        eventually(robot) { assertTrue(underlined(robot), "underlined first") }
        eventually(robot) { assertEquals("Schema: package.json", statusLabel(robot)) }

        val label = robot.lookup("#source-status .source-status-label").queryAs(Label::class.java)
        robot.interact {
            val bounds = label.localToScreen(label.boundsInLocal)
            val local = label.screenToLocal(bounds.centerX, bounds.centerY)
            for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                val event =
                    MouseEvent(
                        type,
                        local.x,
                        local.y,
                        bounds.centerX,
                        bounds.centerY,
                        MouseButton.PRIMARY,
                        1,
                        false,
                        false,
                        false,
                        false,
                        true,
                        false,
                        false,
                        true,
                        false,
                        true,
                        null,
                    )
                Event.fireEvent(label, event)
            }
        }
        eventually(robot) {
            val menu = Window.getWindows().filterIsInstance<ContextMenu>().single { it.isShowing }
            menu.items.single { it.text == "No Schema" }.fire()
        }

        eventually(robot) { assertTrue(!underlined(robot), "the warning is gone") }
        eventually(robot) { assertEquals("Schema: none", statusLabel(robot)) }
    }

    @Test
    fun `a schema named by a remote address offers its download on the host, and a failed download shows its message`(
        robot: FxRobot,
    ) {
        open(robot, "x.json", "{\"\$schema\": \"https://example.invalid/some/s.json\"}")

        eventually(robot) {
            val texts = bannerTexts(robot)
            assertTrue(texts.any { it.endsWith(" is on example.invalid.") }, "the offer names the host: $texts")
            assertTrue(texts.none { "https://" in it }, "never the address: $texts")
        }
        robot.interact { checkNotNull(bannerButton(robot, "Download")).fire() }

        eventually(robot) {
            assertTrue(
                "Could not reach example.invalid." in bannerTexts(robot),
                "the failure shows: ${bannerTexts(robot)}",
            )
            assertTrue(bannerButton(robot, "Retry") != null, "with Retry")
        }
        assertEquals(1, downloads.get())
    }
}
