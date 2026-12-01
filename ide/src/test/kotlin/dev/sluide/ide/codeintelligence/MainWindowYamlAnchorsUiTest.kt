package dev.sluide.ide.codeintelligence

import dev.sluide.editors.jsonyaml.schema.JsonSchemas
import dev.sluide.editors.jsonyaml.schema.SchemaTestRefs
import dev.sluide.editors.jsonyaml.schema.testInMemorySchemaChoices
import dev.sluide.editors.jsonyaml.schema.testJsonSchemas
import dev.sluide.ide.MainWindowUiFixture
import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaStore
import javafx.event.Event
import javafx.event.EventType
import javafx.scene.control.Label
import javafx.scene.control.ListView
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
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
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YAML anchors in the YAML editors of the main window (ADR 0201): `CodeIntelligenceWiring` registers the symbol source
 * and the composed hover and completion. What the anchors map to is `YamlAnchorSymbolsTest`'s, the hover's Markdown
 * is `YamlAnchorHoverTest`'s and the completion's items are `YamlCompletionSourceTest`'s; here only that each
 * registration reaches the shown editor. Needs a display: key routing past RichTextFX, the popups, the rename field's
 * focus and the undo manager exist only in a shown scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowYamlAnchorsUiTest : MainWindowUiFixture() {
    // Faked download, so a workflow's banner touches no network.
    override val jsonSchemas: JsonSchemas by lazy {
        val store = SchemaStore(settingsDir.resolve("schemas"))
        testJsonSchemas(store, SchemaCatalog(), testInMemorySchemaChoices(), SchemaTestRefs.copies()) { _, _ ->
            DownloadResult(false, "Could not reach example.invalid.")
        }
    }

    private val text = "defaults: &base\n  a: 1\nfirst:\n  <<: *base\nsecond:\n  <<: *base\n"
    private val anchor = text.indexOf("&base") + 1
    private val firstAlias = text.indexOf("*base") + 1
    private val secondAlias = text.lastIndexOf("*base") + 1

    @Start
    fun start(stage: Stage) {
        startView(stage)
    }

    private fun open(
        robot: FxRobot,
        name: String = ".github/workflows/ci.yml",
        content: String = text,
    ): CodeArea {
        val file = project.resolve(name).apply { parent.createDirectories() }
        file.writeText(content)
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

    private fun key(
        robot: FxRobot,
        area: CodeArea,
        type: EventType<KeyEvent>,
        code: KeyCode,
        character: String = "",
        shift: Boolean = false,
        shortcut: Boolean = false,
        alt: Boolean = false,
    ) {
        val mac = "mac" in System.getProperty("os.name").lowercase()
        robot.interact {
            Event.fireEvent(area, KeyEvent(type, character, "", code, shift, shortcut && !mac, alt, shortcut && mac))
        }
    }

    private fun popupsWith(styleClass: String): List<Popup> =
        WaitForAsyncUtils
            .asyncFx<List<Popup>> {
                Window.getWindows().filterIsInstance<Popup>().filter { popup ->
                    popup.isShowing && popup.content.any { styleClass in it.styleClass }
                }
            }.get()

    @Test
    fun `Shortcut+B on an alias jumps to the name of its anchor`(robot: FxRobot) {
        val area = open(robot)
        robot.interact { area.moveTo(firstAlias + 1) }

        key(robot, area, KeyEvent.KEY_PRESSED, KeyCode.B, shortcut = true)

        eventually(robot) { assertEquals(anchor, WaitForAsyncUtils.asyncFx<Int> { area.caretPosition }.get()) }
    }

    @Test
    fun `Alt+F7 on an anchor lists the aliases bound to it`(robot: FxRobot) {
        val area = open(robot)
        robot.interact { area.moveTo(anchor + 1) }

        key(robot, area, KeyEvent.KEY_PRESSED, KeyCode.F7, alt = true)

        eventually(robot) {
            val rows =
                WaitForAsyncUtils
                    .asyncFx<List<String>> {
                        Window
                            .getWindows()
                            .filterIsInstance<Popup>()
                            .filter { it.isShowing }
                            .flatMap { it.content.flatMap { node -> node.lookupAll(".caret-popup-label") } }
                            .map { (it as Label).text }
                    }.get()
            assertEquals(listOf("ci.yml:4", "ci.yml:6"), rows)
        }
    }

    @Test
    fun `Shift+F6, a new name and Enter rename the anchor and its aliases, and one undo restores them`(
        robot: FxRobot,
    ) {
        val area = open(robot)
        robot.interact { area.moveTo(secondAlias + 1) }

        key(robot, area, KeyEvent.KEY_PRESSED, KeyCode.F6, shift = true)

        fun field() =
            WaitForAsyncUtils
                .asyncFx<TextField?> {
                    Window
                        .getWindows()
                        .filterIsInstance<Popup>()
                        .filter { it.isShowing }
                        .firstNotNullOfOrNull { it.scene.lookup(".rename-field") as? TextField }
                }.get()
        eventually(robot) { assertTrue(field() != null, "the rename field shows") }
        robot.interact { checkNotNull(field()).replaceSelection("") }
        for (character in "common") key(robot, area, KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, character.toString())
        key(robot, area, KeyEvent.KEY_PRESSED, KeyCode.ENTER)

        val renamed = text.replace("base", "common")
        eventually(robot) { assertEquals(renamed, WaitForAsyncUtils.asyncFx<String> { area.text }.get()) }
        key(robot, area, KeyEvent.KEY_PRESSED, KeyCode.Z, shortcut = true)
        eventually(robot) { assertEquals(text, WaitForAsyncUtils.asyncFx<String> { area.text }.get()) }
    }

    @Test
    fun `F1 on an alias shows the anchored value and where the anchor is`(robot: FxRobot) {
        val area = open(robot)
        robot.interact { area.moveTo(firstAlias + 1) }

        key(robot, area, KeyEvent.KEY_PRESSED, KeyCode.F1)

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
            val shown = texts.joinToString("")
            assertTrue("a: 1" in shown, "the value shows: $texts")
            assertTrue("&base" in shown && "line 1" in shown, "the anchor shows: $texts")
        }
    }

    @Test
    fun `typing a star in a value position offers the anchors above`(robot: FxRobot) {
        val area = open(robot)
        val end = text.length
        robot.interact { area.moveTo(end) }
        robot.interact { area.insertText(end, "third: ") }
        robot.interact { area.moveTo(area.length) }

        key(robot, area, KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, "*")

        eventually(
            robot,
        ) { assertTrue(completionItems().any { "base" in it }, "the popup offers base: ${completionItems()}") }
    }

    private fun completionItems(): List<String> =
        popupsWith("caret-popup").flatMap { popup ->
            WaitForAsyncUtils
                .asyncFx<List<String>> {
                    (popup.content.single().lookup(".caret-popup-list") as ListView<*>).items.map { it.toString() }
                }.get()
        }

    @Test
    fun `the schema completion of a YAML file reads a local schema inside the project folder`(robot: FxRobot) {
        project.resolve("s.json").also { it.parent.createDirectories() }.writeText(
            """{"properties": {"name": {"type": "string"}}}""",
        )
        val content = "# yaml-language-server: ${'$'}schema=../s.json\nna"
        val area = open(robot, "sub/d.yaml", content)
        robot.interact { area.moveTo(area.length) }

        key(robot, area, KeyEvent.KEY_PRESSED, KeyCode.SPACE, shortcut = true)

        eventually(robot) { assertTrue(completionItems().any { "name" in it }, "offers name: ${completionItems()}") }
    }

    @Test
    fun `a file that is not YAML has no anchor symbols, hover or completion`(robot: FxRobot) {
        val area = open(robot, "notes.txt", text)
        robot.interact { area.moveTo(firstAlias + 1) }

        key(robot, area, KeyEvent.KEY_PRESSED, KeyCode.B, shortcut = true)
        key(robot, area, KeyEvent.KEY_PRESSED, KeyCode.F1)

        // Negative check without a signal: the jump and the hover of a YAML file come within milliseconds.
        Thread.sleep(1500)
        assertEquals(firstAlias + 1, WaitForAsyncUtils.asyncFx<Int> { area.caretPosition }.get(), "no jump")
        assertEquals(emptyList(), popupsWith("hover-popup"), "no hover")

        robot.interact {
            area.insertText(area.length, "third: ")
            area.moveTo(area.length)
        }
        key(robot, area, KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, "*")
        Thread.sleep(1500) // a YAML file's popup comes within milliseconds
        assertEquals(emptyList(), popupsWith("caret-popup"), "no completion")
    }
}
