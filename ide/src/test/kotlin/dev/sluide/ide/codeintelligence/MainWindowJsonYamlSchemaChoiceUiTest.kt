package dev.sluide.ide.codeintelligence

import dev.sluide.editors.jsonyaml.schema.JsonSchemas
import dev.sluide.editors.jsonyaml.schema.SchemaCopies
import dev.sluide.editors.jsonyaml.schema.SchemaTestRefs
import dev.sluide.editors.jsonyaml.schema.testChoiceListeners
import dev.sluide.editors.jsonyaml.schema.testJsonSchemas
import dev.sluide.editors.jsonyaml.schema.testProjectSchemaChoices
import dev.sluide.ide.MainWindowUiFixture
import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.projectdata.ProjectDataStore
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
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
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Choose Schema… and Open Schema of the schema status menu in the main window, and the choices kept with the
 * project (ADR 0200). Needs a scene: the status label's menu, the search popup's focus and the read-only tab. Which
 * schema a choice gives, and what the entries are called, is `SchemaActionsTest`'s and `SchemaChooserItemTest`'s.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowJsonYamlSchemaChoiceUiTest : MainWindowUiFixture() {
    private val catalog = SchemaCatalog()

    private val copiesFolder get() = settingsDir.resolve("schema-copies")

    /** A catalog entry that is not bundled and is in the download cache from the start. */
    private val downloaded = SchemaTestRefs.notBundled(catalog)

    override val jsonSchemas: JsonSchemas by lazy {
        SchemaTestRefs.installDownloaded(settingsDir.resolve("schemas"), downloaded, "{}")
        testJsonSchemas(
            SchemaStore(settingsDir.resolve("schemas")),
            catalog,
            testProjectSchemaChoices(projectData, catalog),
            SchemaCopies(copiesFolder),
        ) { _, _ -> DownloadResult(false, "Could not reach example.invalid.") }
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

    private fun statusLabel(robot: FxRobot): String? =
        robot
            .lookup("#source-status .source-status-label")
            .queryAllAs(Label::class.java)
            .singleOrNull()
            ?.text

    private fun underlined(robot: FxRobot): Boolean = robot.lookup(".diagnostic-warning").queryAll<Node>().isNotEmpty()

    /** A press, release and click on the status label, as a real click; its menu shows. */
    private fun clickStatus(robot: FxRobot) {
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
    }

    private fun fireMenuItem(
        robot: FxRobot,
        text: String,
    ) {
        eventually(robot) {
            val menu = Window.getWindows().filterIsInstance<ContextMenu>().single { it.isShowing }
            menu.items.single { it.text == text }.fire()
        }
    }

    private fun chooserPopup(): Popup? =
        WaitForAsyncUtils
            .asyncFx<Popup?> {
                Window.getWindows().filterIsInstance<Popup>().singleOrNull { popup ->
                    popup.isShowing && popup.content.any { "search-popup" in it.styleClass }
                }
            }.get()

    private fun chooserLabels(): List<String> =
        WaitForAsyncUtils
            .asyncFx<List<String>> {
                chooserPopup()
                    ?.content
                    ?.single()
                    ?.lookupAll(".caret-popup-label")
                    ?.map { (it as Label).text }
                    .orEmpty()
            }.get()

    /** The label of the row that is selected in the shown chooser (the cell that is selected, the list is virtual). */
    private fun selectedLabel(): String? =
        WaitForAsyncUtils
            .asyncFx<String?> {
                checkNotNull(chooserPopup())
                    .content
                    .single()
                    .lookupAll(".list-cell")
                    .filterIsInstance<ListCell<*>>()
                    .firstOrNull { it.isSelected && !it.isEmpty }
                    ?.lookup(".caret-popup-label")
                    ?.let { (it as Label).text }
            }.get()

    private fun typeInChooser(
        robot: FxRobot,
        text: String,
    ) = robot.interact {
        (checkNotNull(chooserPopup()).content.single().lookup(".search-popup-field") as TextField).text = text
    }

    private fun pressInChooser(
        robot: FxRobot,
        code: KeyCode,
    ) = robot.interact {
        val field = checkNotNull(chooserPopup()).content.single().lookup(".search-popup-field")
        Event.fireEvent(field, KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false))
    }

    private fun chooseWorkflow(robot: FxRobot) {
        eventually(robot) { assertEquals("Schema: package.json", statusLabel(robot)) }
        clickStatus(robot)
        fireMenuItem(robot, "Choose Schema…")
        eventually(robot) { assertNotNull(chooserPopup(), "the chooser shows") }
        typeInChooser(robot, "work")
        eventually(robot) {
            val labels = chooserLabels()
            assertTrue("GitHub Workflow" in labels, "the filter keeps the workflow schema: $labels")
            assertTrue(labels.size < 20, "and drops the rest: ${labels.size}")
        }
        typeInChooser(robot, "github work")
        eventually(robot) { assertEquals("GitHub Workflow", selectedLabel(), "the best match is selected") }
        pressInChooser(robot, KeyCode.ENTER)
    }

    @Test
    fun `Choose Schema takes a schema for the file, the label and the warnings follow`(robot: FxRobot) {
        open(robot, "package.json", "{\"name\": \"a\"}")
        eventually(robot) { assertEquals("Schema: package.json", statusLabel(robot)) }
        assertTrue(!underlined(robot), "valid for package.json")

        chooseWorkflow(robot)

        eventually(robot) { assertEquals("Schema: GitHub Workflow", statusLabel(robot)) }
        eventually(robot) { assertTrue(underlined(robot), "a workflow needs on and jobs") }

        // The chooser opened again has the current choice selected before anything is typed.
        clickStatus(robot)
        fireMenuItem(robot, "Choose Schema…")
        eventually(robot) { assertEquals("GitHub Workflow", selectedLabel(), "the current choice is selected") }
        assertTrue(chooserLabels().any { "work" !in it.lowercase() }, "nothing typed: rows that do not match work show")
        pressInChooser(robot, KeyCode.ESCAPE)
    }

    @Test
    fun `a choice made in the window is kept in the project's data, where a second app instance reads it`(
        robot: FxRobot,
    ) {
        open(robot, "package.json", "{\"name\": \"a\"}")
        chooseWorkflow(robot)
        eventually(robot) { assertEquals("Schema: GitHub Workflow", statusLabel(robot)) }

        val later = ProjectDataStore(settingsDir.resolve("projects"), settingsDir.resolve("shared.json"), emptyList())
        val read = testProjectSchemaChoices(later, catalog).also { it.addProjectFolder { project } }
        val file = project.resolve("package.json")
        assertEquals("GitHub Workflow", read[file]?.ref?.name)
    }

    private fun openChooser(robot: FxRobot) {
        clickStatus(robot)
        fireMenuItem(robot, "Choose Schema…")
        eventually(robot) { assertNotNull(chooserPopup(), "the chooser shows") }
    }

    private fun secondaryTexts(): List<String> =
        WaitForAsyncUtils
            .asyncFx<List<String>> {
                checkNotNull(
                    chooserPopup(),
                ).content.single().lookupAll(".caret-popup-secondary").map { (it as Label).text }
            }.get()

    @Test
    fun `the chooser lists a downloaded schema next to the bundled ones, marked as downloaded`(robot: FxRobot) {
        open(robot, "package.json", "{\"name\": \"a\"}")
        eventually(robot) { assertEquals("Schema: package.json", statusLabel(robot)) }
        openChooser(robot)

        typeInChooser(robot, downloaded.name)

        eventually(robot) { assertTrue(downloaded.name in chooserLabels(), "listed: ${chooserLabels()}") }
        assertEquals("downloaded", secondaryTexts()[chooserLabels().indexOf(downloaded.name)])
        typeInChooser(robot, "package.json")
        eventually(robot) { assertEquals("bundled", secondaryTexts()[chooserLabels().indexOf("package.json")]) }
        pressInChooser(robot, KeyCode.ESCAPE)
    }

    @Test
    fun `the chooser opens after No Schema and selects the first row again once it was chosen`(robot: FxRobot) {
        open(robot, "package.json", "{\"name\": \"a\"}")
        eventually(robot) { assertEquals("Schema: package.json", statusLabel(robot)) }
        clickStatus(robot)
        fireMenuItem(robot, "No Schema")
        eventually(robot) { assertEquals("Schema: none", statusLabel(robot)) }

        openChooser(robot)
        assertTrue(chooserLabels().isNotEmpty(), "the chooser lists the schemas with schemas turned off")
        // The first row of the list is ".eslintrc": choosing it and opening again selects row 0, not "no selection".
        typeInChooser(robot, ".eslintrc")
        eventually(robot) { assertEquals(".eslintrc", chooserLabels().firstOrNull()) }
        pressInChooser(robot, KeyCode.ENTER)
        eventually(robot) { assertEquals("Schema: .eslintrc", statusLabel(robot)) }

        openChooser(robot)
        eventually(robot) { assertEquals(".eslintrc", selectedLabel(), "the current choice is the first row") }
        typeInChooser(robot, "package")
        eventually(robot) { assertEquals("package.json", selectedLabel()) }
        pressInChooser(robot, KeyCode.ESCAPE)
    }

    @Test
    fun `with the first row as the choice, clearing the filter puts the selection back on it after a key moved it`(
        robot: FxRobot,
    ) {
        open(robot, "package.json", "{\"name\": \"a\"}")
        eventually(robot) { assertEquals("Schema: package.json", statusLabel(robot)) }
        openChooser(robot)
        typeInChooser(robot, ".eslintrc")
        eventually(robot) { assertEquals(".eslintrc", chooserLabels().firstOrNull()) }
        pressInChooser(robot, KeyCode.ENTER)
        eventually(robot) { assertEquals("Schema: .eslintrc", statusLabel(robot)) }

        openChooser(robot)
        eventually(robot) { assertEquals(".eslintrc", selectedLabel(), "the choice is row 0") }
        pressInChooser(robot, KeyCode.DOWN)
        eventually(robot) { assertNotEquals(".eslintrc", selectedLabel(), "a key moved the selection to row 1") }
        // "e" keeps rows 0 and 1; the key's choice stays while filtering.
        typeInChooser(robot, "e")
        eventually(robot) { assertTrue(".eslintrc" in chooserLabels(), "row 0 is still shown") }
        assertNotEquals(".eslintrc", selectedLabel(), "the key's choice stays through the filter")

        typeInChooser(robot, "")

        eventually(
            robot,
        ) { assertEquals(".eslintrc", selectedLabel(), "a blank query selects the current choice again") }
        pressInChooser(robot, KeyCode.ESCAPE)
    }

    @Test
    fun `closing the window's code intelligence stops it listening for choices`(robot: FxRobot) {
        open(robot, "package.json", "{\"name\": \"a\"}")
        assertEquals(1, jsonSchemas.testChoiceListeners)

        WaitForAsyncUtils.asyncFx { codeIntelligences.single().close() }.get()

        assertEquals(0, jsonSchemas.testChoiceListeners)
    }

    @Test
    fun `after the window closed its folder no longer holds choices, they stay in memory`(robot: FxRobot) {
        open(robot, "package.json", "{\"name\": \"a\"}")
        val file = project.resolve("package.json")
        WaitForAsyncUtils.asyncFx { codeIntelligences.single().close() }.get()

        jsonSchemas.choices.set(file, SchemaChoice(catalog.entries().first { it.name == "GitHub Workflow" }))

        assertEquals(null, projectData.fileData(file, project), "nothing was written to the project")
        assertEquals("GitHub Workflow", jsonSchemas.choices[file]?.ref?.name)
    }

    @Test
    fun `a choice set elsewhere for an open file updates its editor`(robot: FxRobot) {
        open(robot, "package.json", "{\"name\": \"a\"}")
        eventually(robot) { assertEquals("Schema: package.json", statusLabel(robot)) }

        // As another window does it: through the app-wide choices, not through this window's menu.
        jsonSchemas.choices.set(
            project.resolve("package.json"),
            SchemaChoice(catalog.entries().first { it.name == "GitHub Workflow" }),
        )

        eventually(robot) { assertEquals("Schema: GitHub Workflow", statusLabel(robot)) }
    }

    @Test
    fun `Open Schema opens a read-only copy of the schema in a tab, typing does not change it`(robot: FxRobot) {
        open(robot, "package.json", "{\"name\": \"a\"}")
        eventually(robot) { assertEquals("Schema: package.json", statusLabel(robot)) }

        clickStatus(robot)
        fireMenuItem(robot, "Open Schema")

        val copy = copiesFolder.resolve("package.json.json").toAbsolutePath().normalize()
        eventually(robot) { assertTrue(copy in editorArea.openPaths, "the copy is open: ${editorArea.openPaths}") }
        eventually(robot) {
            val banners =
                robot.lookup(".editor-banner .label").queryAllAs(Label::class.java).map { it.text }
            assertTrue(
                "A copy of the JSON Schema for package.json. Read-only." in banners,
                "the banner says so: $banners",
            )
        }
        val area =
            robot.lookup(".code-area").queryAllAs(CodeArea::class.java).single { it.text == copy.readText() }
        val before = area.text
        robot.interact {
            area.requestFocus()
            area.moveTo(0)
            Event.fireEvent(area, KeyEvent(KeyEvent.KEY_TYPED, "x", "x", KeyCode.UNDEFINED, false, false, false, false))
        }
        assertEquals(before, area.text, "the copy is locked")
    }
}
