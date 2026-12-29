package dev.sluide.mcp

import dev.sluide.projectdata.ProjectDataStore
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.control.CheckBox
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.layout.HBox
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.io.IOException
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The real Thoreau MCP project page: its controls show and edit the model and its status label follows the window's
 * server; the rules are in [McpProjectSettingsPageModelTest]. Needs a display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class McpProjectSettingsPageUiTest {
    @TempDir
    lateinit var dir: Path

    private val root = StackPane()
    private val project: Path by lazy { dir.resolve("app") }
    private val store by lazy {
        ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
    }
    private val settings by lazy { McpProjectSettings(store) }
    private val mcp by lazy { ThoreauMcp(store) }
    private val page by lazy { McpProjectSettingsPage(mcp, store) }

    @Start
    fun start(window: Stage) {
        window.scene = Scene(root, 700.0, 300.0)
        window.show()
    }

    @AfterEach
    fun close(robot: FxRobot) {
        robot.interact { mcp.close() }
    }

    private inline fun <reified T> find(id: String): T = assertNotNull(root.lookup("#$id") as? T, id)

    /** What tells the user what the controls are for, and keeps long texts readable. */
    private fun assertLook(
        port: TextField,
        error: Label,
        status: Label,
    ) {
        assertEquals("picked automatically", port.promptText)
        assertEquals(14, port.prefColumnCount, "room for the prompt")
        assertEquals(Pos.BASELINE_LEFT, (port.parent as HBox).alignment, "the label on the field's line")
        assertEquals("-fx-font-weight: bold;", error.style)
        val note = root.lookupAll(".label").filterIsInstance<Label>().single { it.text.startsWith("Running sessions") }
        assertTrue("preview-caption" in note.styleClass)
        assertEquals(
            "Running sessions lose the connection when you change these settings. Environment sessions get the MCP " +
                "server only when sbxenv.yaml names agent: claude and sets neither cmd nor entrypoint.",
            note.text,
        )
        assertEquals(listOf(true, true, true), listOf(error, status, note).map { it.isWrapText })
    }

    @Test
    fun `the page shows the settings, refuses an invalid port and stores the changes`(robot: FxRobot) {
        settings.write(project, McpSettings(28712))
        robot.interact {
            root.children.setAll(page.node)
            page.load(project)
        }
        val enabled = find<CheckBox>("mcp-enabled")
        val port = find<TextField>("mcp-port")
        val error = find<Label>("mcp-error")
        val status = find<Label>("mcp-status")
        assertEquals(listOf("Thoreau MCP"), page.path)
        assertEquals("Give Docker Sandbox sessions the Thoreau MCP server", enabled.text)
        assertTrue(enabled.isSelected)
        assertEquals("28712", port.text)
        assertFalse(error.isVisible)
        assertFalse(error.isManaged)
        assertEquals("Port 28712 · starts with the first Docker Sandbox session", status.text)
        assertLook(port, error, status)

        robot.interact { port.text = "80" }

        assertTrue(error.isVisible)
        assertTrue(error.isManaged)
        assertEquals("The port must be a number from 1024 to 65535.", error.text)
        robot.interact { assertFailsWith<IOException> { page.apply(project) } }
        assertEquals(McpSettings(28712), settings.read(project))

        robot.interact {
            port.text = "30123"
            page.apply(project)
        }

        assertFalse(error.isVisible)
        assertEquals(McpSettings(30123), settings.read(project))
        // Only ThoreauMcp.settingsChanged, not the page, knows the new port's status.
        assertEquals("Port 30123 · starts with the first Docker Sandbox session", status.text)

        robot.interact {
            enabled.isSelected = false
            page.apply(project)
        }

        assertEquals(McpSettings(30123, enabled = false), settings.read(project))
        assertEquals("Off", status.text)

        robot.interact { page.load(project) }

        assertFalse(enabled.isSelected, "the stored switch is shown")
        assertEquals("30123", port.text)
    }
}
