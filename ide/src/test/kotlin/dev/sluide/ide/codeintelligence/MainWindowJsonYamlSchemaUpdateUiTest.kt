package dev.sluide.ide.codeintelligence

import dev.sluide.editors.jsonyaml.schema.JsonSchemas
import dev.sluide.editors.jsonyaml.schema.SchemaCopies
import dev.sluide.editors.jsonyaml.schema.testInMemorySchemaChoices
import dev.sluide.editors.jsonyaml.schema.testJsonSchemas
import dev.sluide.editors.jsonyaml.schema.testShowResult
import dev.sluide.ide.MainWindowUiFixture
import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaStore
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.control.MenuBar
import javafx.scene.control.MenuItem
import javafx.stage.Stage
import javafx.stage.Window
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Code → Update Downloaded Schemas in the main window (ADR 0200): the item runs the update of the window's
 * `JsonSchemas`, is disabled while it runs, shows the result in the window's dialog, and the open editors read their
 * schemas again afterwards. The update is a fake; nothing touches the network. Needs a scene for the menu bar.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowJsonYamlSchemaUpdateUiTest : MainWindowUiFixture() {
    private val release = CountDownLatch(1)
    private val inUpdate = CountDownLatch(1)
    private val schemaFile get() = project.resolve("s.json")

    override val jsonSchemas: JsonSchemas by lazy {
        testJsonSchemas(
            SchemaStore(settingsDir.resolve("schemas")),
            SchemaCatalog(),
            testInMemorySchemaChoices(),
            SchemaCopies(settingsDir.resolve("schema-copies")),
            update = {
                inUpdate.countDown()
                release.await(10, TimeUnit.SECONDS)
                // A schema the update changed on disk: the open editor only sees it when it is told to read again.
                schemaFile.writeText("""{"type": "object", "required": ["a"]}""")
                DownloadResult(true, "Updated 1 downloaded schema.", 1)
            },
        ) { _, _ -> error("no download") }
    }

    @Start
    fun start(stage: Stage) {
        startView(stage)
    }

    private fun item(robot: FxRobot): MenuItem =
        WaitForAsyncUtils
            .asyncFx<MenuItem> {
                robot
                    .lookup(".menu-bar")
                    .queryAs(MenuBar::class.java)
                    .menus
                    .single { it.text == "Code" }
                    .items
                    .single { it.text == "Update Downloaded Schemas" }
            }.get()

    @Test
    fun `Update Downloaded Schemas runs the update, is disabled meanwhile, shows the message and refreshes the editors`(
        robot: FxRobot,
    ) {
        schemaFile.writeText("{}")
        val file = project.resolve("d.json").apply { parent.createDirectories() }
        file.writeText("""{"${'$'}schema": "s.json"}""")
        val messages = CopyOnWriteArrayList<String>()
        val shown = CountDownLatch(1)
        robot.interact {
            projectService.open(project)
            editorArea.open(file)
        }
        eventually(robot) { assertTrue(robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size == 1) }
        WaitForAsyncUtils
            .asyncFx {
                jsonYamls.single().schemaUpdates.testShowResult = { _, message ->
                    messages += message
                    shown.countDown()
                }
            }.get()
        eventually(robot) { assertEquals("Update Downloaded Schemas", item(robot).text) }
        eventually(robot) {
            val label = robot.lookup("#source-status .source-status-label").queryAllAs(Label::class.java).singleOrNull()
            assertEquals("Schema: s.json", label?.text, "the schema is read before the update")
        }
        assertTrue(robot.lookup(".diagnostic-warning").queryAll<Node>().isEmpty(), "valid before")

        robot.interact { item(robot).fire() }

        assertTrue(inUpdate.await(10, TimeUnit.SECONDS), "the item started the update")
        eventually(robot) { assertTrue(item(robot).isDisable, "disabled while it runs") }
        release.countDown()
        assertTrue(shown.await(10, TimeUnit.SECONDS), "the window shows the result")
        assertEquals(listOf("Updated 1 downloaded schema."), messages.toList())
        eventually(robot) { assertTrue(!item(robot).isDisable, "enabled again") }
        eventually(robot) {
            assertTrue(
                robot.lookup(".diagnostic-warning").queryAll<Node>().isNotEmpty(),
                "the editor read the schema again",
            )
        }
    }

    @Test
    fun `a window that was closed while the update ran gets no dialog, the item is free again`(robot: FxRobot) {
        val messages = CopyOnWriteArrayList<String>()
        robot.interact { projectService.open(project) }
        WaitForAsyncUtils
            .asyncFx { jsonYamls.single().schemaUpdates.testShowResult = { _, message -> messages += message } }
            .get()
        eventually(robot) { assertEquals("Update Downloaded Schemas", item(robot).text) }
        val update = item(robot)
        robot.interact { update.fire() }
        assertTrue(inUpdate.await(10, TimeUnit.SECONDS), "the item started the update")

        robot.interact { stage.hide() }
        release.countDown()

        // The item is enabled in the same step that would show the dialog, so no dialog is left to come.
        eventually(robot) { assertTrue(!update.isDisable, "enabled again") }
        assertEquals(emptyList(), messages.toList())
        robot.interact { stage.show() }
    }

    @Test
    fun `the result shows in an information dialog of the window, titled for the action, with no header`(
        robot: FxRobot,
    ) {
        robot.interact { projectService.open(project) }
        eventually(robot) { assertEquals("Update Downloaded Schemas", item(robot).text) }
        robot.interact { item(robot).fire() }
        assertTrue(inUpdate.await(10, TimeUnit.SECONDS), "the item started the update")

        release.countDown()

        // The real dialog (no seam): found by its pane; it is closed again at the end, so that nothing stays open.
        lateinit var dialog: javafx.scene.control.DialogPane
        eventually(robot) {
            dialog =
                Window
                    .getWindows()
                    .filter { it.isShowing }
                    .mapNotNull { it.scene?.root as? javafx.scene.control.DialogPane }
                    .single()
        }
        val window = dialog.scene.window as Stage
        robot.interact {
            assertEquals("Update Downloaded Schemas", window.title)
            assertEquals(null, dialog.headerText)
            assertEquals("Updated 1 downloaded schema.", dialog.contentText)
            assertEquals(stage, window.owner)
            assertEquals(
                listOf(javafx.scene.control.ButtonType.OK),
                dialog.buttonTypes,
            )
            assertTrue("information" in dialog.styleClass, "an information dialog")
            window.hide()
        }
        eventually(robot) { assertTrue(!item(robot).isDisable, "enabled again") }
    }
}
