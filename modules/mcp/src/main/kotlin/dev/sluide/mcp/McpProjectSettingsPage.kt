package dev.sluide.mcp

import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.settings.ProjectSettingsPage
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.CheckBox
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.layout.HBox
import javafx.scene.layout.VBox
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.file.Path

private const val NOTE =
    "Running sessions lose the connection when you change these settings. Environment sessions get the MCP " +
        "server only when sbxenv.yaml names agent: claude and sets neither cmd nor entrypoint."

/**
 * Project Settings → Thoreau MCP (ADR 0220): the project's switch and port, and the state of the window's server. The
 * rules are in [McpProjectSettingsPageModel].
 */
@Component
@Scope("window")
class McpProjectSettingsPage(
    private val mcp: ThoreauMcp,
    store: ProjectDataStore,
) : ProjectSettingsPage {
    override val path = listOf("Thoreau MCP")

    private val model = McpProjectSettingsPageModel(McpProjectSettings(store), mcp::settingsChanged)

    override val node: Node by lazy { content() }

    override fun load(folder: Path) {
        model.load(folder)
        mcp.showStatus(folder)
    }

    @Throws(IOException::class)
    override fun apply(folder: Path) = model.apply(folder)

    private fun content(): Node {
        val enabled =
            CheckBox("Give Docker Sandbox sessions the Thoreau MCP server").apply {
                id = "mcp-enabled"
                selectedProperty().bindBidirectional(model.enabled)
            }
        val port =
            TextField().apply {
                id = "mcp-port"
                prefColumnCount = 14
                promptText = "picked automatically"
                textProperty().bindBidirectional(model.port)
            }
        val error =
            Label().apply {
                id = "mcp-error"
                isWrapText = true
                style = "-fx-font-weight: bold;" // no colour: follows both themes
                textProperty().bind(model.error)
                visibleProperty().bind(model.error.isNotEmpty)
                managedProperty().bind(visibleProperty())
            }
        val status =
            Label().apply {
                id = "mcp-status"
                isWrapText = true
                textProperty().bind(mcp.status)
            }
        val note =
            Label(NOTE).apply {
                styleClass += "preview-caption"
                isWrapText = true
            }
        val portRow = HBox(8.0, Label("Port"), port).apply { alignment = Pos.BASELINE_LEFT }
        return VBox(10.0, enabled, portRow, error, status, note)
    }
}
