package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.CodeEditor
import dev.sluide.editors.core.CodeEditors
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.EditorUiFixture
import dev.sluide.editors.intelligence.KeyPathCopy
import dev.sluide.editors.intelligence.KeyPathCrumb
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import dev.sluide.editors.intelligence.KeyPathTarget
import dev.sluide.editors.intelligence.PySpec
import dev.sluide.editors.intelligence.awaitTrue
import dev.sluide.editors.intelligence.completion.CompletionFeature
import dev.sluide.editors.intelligence.diagnostics.SourceDiagnosticsFeature
import dev.sluide.languageservers.FakeLanguageServers
import javafx.application.Platform
import javafx.collections.FXCollections
import javafx.scene.control.Menu
import javafx.scene.input.Clipboard
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import kotlin.test.assertEquals

/**
 * An editor with a key path source answers the preview's right-click ([CodeEditor.previewMenuItems]) with the Copy
 * submenu: the wiring from the window's extension through [KeyPathEditors] to the editor's preview items. What the
 * submenu holds is `PreviewKeyPathMenuTest`'s. Needs a display: the extension attaches to a code view of a window.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class PreviewKeyPathMenuUiTest : EditorUiFixture() {
    @TempDir
    lateinit var dir: Path

    private lateinit var servers: FakeLanguageServers
    private lateinit var intelligence: CodeIntelligence
    private lateinit var sourceHandle: AutoCloseable
    private lateinit var editor: CodeEditor

    /** An index whose node at every offset is the one of its line, copied as `.line<n>`. */
    private class LineLookup(
        private val text: String,
    ) : KeyPathLookup {
        override fun at(offset: Int): KeyPathPlace {
            val line = text.substring(0, offset).count { it == '\n' }
            return KeyPathPlace(
                null,
                listOf(KeyPathCrumb("l$line", offset)),
                listOf(KeyPathCopy("jq", ".line$line")),
                null,
            )
        }

        override fun find(
            query: String,
            near: Int,
        ): KeyPathTarget = KeyPathTarget.NotFound(query)
    }

    @Start
    fun start(stage: Stage) = startStage(stage)

    @AfterEach
    fun close() {
        fx { editor.dispose() }
        fx { intelligence.close() }
        servers.close()
    }

    private fun open(robot: FxRobot) {
        servers = FakeLanguageServers(listOf(PySpec()), dir, dispatch = Platform::runLater)
        intelligence =
            fx {
                CodeIntelligence(
                    servers.servers,
                    FXCollections.observableSet(),
                    CompletionFeature(),
                    SourceDiagnosticsFeature(),
                    KeyPathFeature(),
                ) { emptyList() }
            }
        sourceHandle =
            fx {
                intelligence.addKeyPathSource(
                    { it.toString().endsWith(".json") },
                    "JSON",
                ) { _, text, _ -> LineLookup(text) }
            }
        val file = dir.resolve("a.json")
        file.toFile().writeText("{\n  \"a\": 1\n}\n")
        editor = fx { CodeEditors.open(file, null) }
        robot.interact {
            container.children.setAll(editor.node)
            editor.host = host(listOf(intelligence))
        }
    }

    /** The submenu the editor answers for the node at [offset] of the saved text: its title and item texts. */
    private fun submenu(offset: Int): List<String> =
        fx {
            editor.previewMenuItems(offset, true).map {
                (it as Menu).let { m ->
                    m.text + ": " + m.items.map { i -> i.text }
                }
            }
        }

    @Test
    fun `a clean editor answers with the copy submenu of the node at the offset, and a choice copies to the clipboard`(
        robot: FxRobot,
    ) {
        open(robot)
        // Offset 4 is on line 1 of the text.
        awaitTrue("the copies of line 1") { submenu(4) == listOf("Copy JSON Path: [jq   .line1]") }

        // The app's own clipboard, as the default writer of the feature uses it; the test JVM has no other.
        robot.interact { (fx { editor.previewMenuItems(4, true) }.single() as Menu).items.single().fire() }

        assertEquals(".line1", fx { Clipboard.getSystemClipboard().string })
    }
}
