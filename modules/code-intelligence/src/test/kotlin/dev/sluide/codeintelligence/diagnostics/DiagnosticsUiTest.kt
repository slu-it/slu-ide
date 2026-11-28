package dev.sluide.codeintelligence.diagnostics

import dev.sluide.codeintelligence.CodeIntelligence
import dev.sluide.codeintelligence.DiagnosticsSource
import dev.sluide.codeintelligence.EditorUiFixture
import dev.sluide.codeintelligence.PySpec
import dev.sluide.codeintelligence.SourceDiagnostic
import dev.sluide.codeintelligence.SourceFix
import dev.sluide.codeintelligence.SourceSeverity
import dev.sluide.codeintelligence.awaitTrue
import dev.sluide.codeintelligence.binding.BindingFeature
import dev.sluide.codeintelligence.completion.CompletionFeature
import dev.sluide.codeintelligence.ui.HoverFeature
import dev.sluide.fileviewers.ExtensibleCodeEditor
import dev.sluide.fileviewers.OffsetEdit
import dev.sluide.languageservers.FakeLanguageServers
import dev.sluide.languageservers.LspUris
import javafx.application.Platform
import javafx.collections.FXCollections
import javafx.event.Event
import javafx.scene.Parent
import javafx.scene.control.Label
import javafx.scene.control.Separator
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.stage.Stage
import org.eclipse.lsp4j.CodeAction
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticSeverity
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.WorkspaceEdit
import org.eclipse.lsp4j.jsonrpc.messages.Either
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
import kotlin.time.Duration.Companion.milliseconds

/**
 * The diagnostics in a real code view: a pushed diagnostic underlines its text and marks its line in the gutter,
 * Alt+Enter lists the quick fixes at the caret and Enter applies one, the hover shows the diagnostic first; a
 * diagnostics source's finding shows the same in an editor no server serves. What is
 * shown and asked is `DocumentDiagnosticsTest`'s and `PlacedDiagnosticsTest`'s. Needs a display: the overlay classes on
 * the text, the gutter rows, the key routing and the popups exist only in a shown code view.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class DiagnosticsUiTest : EditorUiFixture() {
    @TempDir
    lateinit var dir: Path

    private lateinit var servers: FakeLanguageServers
    private lateinit var intelligence: CodeIntelligence
    private lateinit var server: LspTestServer
    private val file get() = dir.resolve("a.py")

    @Start
    fun start(stage: Stage) = startStage(stage)

    @AfterEach
    fun close() {
        closeView()
        fx { intelligence.close() }
        servers.close()
    }

    /** A Python editor with the diagnostics, a hover section "doc" after theirs, and `Path` undefined on line 0. */
    private fun setUp(robot: FxRobot): ExtensibleCodeEditor {
        val spec = PySpec()
        servers =
            FakeLanguageServers(listOf(spec), dir, dispatch = Platform::runLater) {
                LspTestServer { setCodeActionProvider(true) }
            }
        val doc =
            BindingFeature { binding ->
                binding.hovers.add { _, done ->
                    done(listOf(Label("doc")))
                    AutoCloseable {}
                }
            }
        intelligence =
            fx {
                CodeIntelligence(servers.servers, FXCollections.observableSet()) {
                    listOf(DiagnosticsFeature({ false }), doc, HoverFeature(restDelay = 50.milliseconds))
                }
            }
        val editor = open(robot, file, "p = Path()\n", listOf(intelligence))
        server = servers.awaitRunning(spec) as LspTestServer
        awaitTrue("didOpen") { server.documentNotifications.any { it is DidOpenTextDocumentParams } }
        val undefined =
            Diagnostic(Range(Position(0, 4), Position(0, 8)), "Name `Path` used when not defined").apply {
                severity = DiagnosticSeverity.Error
            }
        server.client.publishDiagnostics(PublishDiagnosticsParams(LspUris.of(file), listOf(undefined)))
        awaitTrue("underlined") { styled(".diagnostic-error").isNotEmpty() }
        return editor
    }

    private fun styled(selector: String) =
        fx {
            view
                ?.node
                ?.lookupAll(selector)
                .orEmpty()
                .toList()
        }

    @Test
    fun `a pushed diagnostic underlines its text and marks its line in the gutter`(robot: FxRobot) {
        setUp(robot)
        awaitTrue("gutter icon") { styled(".diagnostic-error-icon").isNotEmpty() }
        assertEquals(1, styled(".diagnostic-error-icon").size)
    }

    @Test
    fun `Alt+Enter lists the quick fixes at the caret and Enter applies the one taken`(robot: FxRobot) {
        val editor = setUp(robot)
        server.codeActions =
            listOf(
                Either.forRight(
                    CodeAction("import pathlib.Path").apply {
                        edit =
                            WorkspaceEdit(
                                mapOf(
                                    LspUris.of(file) to
                                        listOf(
                                            TextEdit(
                                                Range(Position(0, 0), Position(0, 0)),
                                                "from pathlib import Path\n",
                                            ),
                                        ),
                                ),
                            )
                    },
                ),
            )
        robot.interact { editor.moveCaret(6) }
        val area = area()
        robot.interact {
            Event.fireEvent(area, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, true, false))
        }
        awaitTrue("the fix listed") { popups("caret-popup").isNotEmpty() && fixTitles().isNotEmpty() }
        assertEquals(listOf("import pathlib.Path"), fixTitles())

        press(robot, KeyCode.ENTER)
        assertEquals("from pathlib import Path\np = Path()\n", fx { editor.text })
    }

    @Test
    fun `a source's diagnostic shows underlined, in the gutter and in the hover on F1, and is checked after a change`(
        robot: FxRobot,
    ) {
        servers = FakeLanguageServers(listOf(PySpec()), dir, dispatch = Platform::runLater)
        intelligence =
            fx {
                CodeIntelligence(
                    servers.servers,
                    FXCollections.observableSet(),
                    CompletionFeature(),
                    SourceDiagnosticsFeature(),
                ) { emptyList() }
            }
        val analyses = AtomicInteger()
        val duplicate =
            DiagnosticsSource { _, _, _ ->
                analyses.incrementAndGet()
                listOf(SourceDiagnostic(9, 12, SourceSeverity.WARNING, "Duplicate key \"a\"", "duplicate-key"))
            }
        fx { intelligence.addDiagnosticsSource({ it.toString().endsWith(".json") }, "JSON", duplicate) }
        val editor = open(robot, dir.resolve("a.json"), "{\"a\": 1, \"a\": 2}\n", listOf(intelligence))

        awaitTrue("underlined") { styled(".diagnostic-warning").isNotEmpty() }
        awaitTrue("gutter icon") { styled(".diagnostic-warning-icon").size == 1 }
        robot.interact { editor.moveCaret(10) }
        press(robot, KeyCode.F1)

        val section =
            fx {
                popups("hover-popup")
                    .single()
                    .content
                    .single()
                    .lookup(".diagnostic-hover") as Parent
            }
        val texts = fx { section.lookupAll(".label").map { (it as Label).text } }
        assertEquals(listOf("Duplicate key \"a\"", "JSON · duplicate-key"), texts)

        // The real delay after a change (300 ms here) runs the source again.
        robot.interact { editor.applyEdits(listOf(OffsetEdit(16, 16, " "))) }
        awaitTrue("checked again after the change") { analyses.get() == 2 }
    }

    /** The delays of the source's runner, held back until [runDelays]: the text stays changed while they wait. */
    private val delays = mutableListOf<() -> Unit>()
    private val sourceOriginal = "{\"a\": 1, \"a\": 2}\n"
    private lateinit var sourceHandle: AutoCloseable

    /** A JSON editor whose source finds one duplicate key at 9..12 with the fix "Rename the key", caret inside it. */
    private fun openSourceFixes(robot: FxRobot): ExtensibleCodeEditor {
        servers = FakeLanguageServers(listOf(PySpec()), dir, dispatch = Platform::runLater)
        intelligence =
            fx {
                CodeIntelligence(
                    servers.servers,
                    FXCollections.observableSet(),
                    CompletionFeature(),
                    SourceDiagnosticsFeature(
                        schedule = { _, action ->
                            delays += action
                            AutoCloseable { delays -= action }
                        },
                    ),
                ) { emptyList() }
            }
        val rename =
            DiagnosticsSource { _, _, _ ->
                listOf(
                    SourceDiagnostic(
                        9,
                        12,
                        SourceSeverity.WARNING,
                        "Duplicate key",
                        "duplicate-key",
                        listOf(SourceFix("Rename the key", listOf(OffsetEdit(9, 12, "\"b\"")))),
                    ),
                )
            }
        sourceHandle = fx { intelligence.addDiagnosticsSource({ it.toString().endsWith(".json") }, "JSON", rename) }
        val editor = open(robot, dir.resolve("a.json"), sourceOriginal, listOf(intelligence))
        awaitTrue("underlined") { styled(".diagnostic-warning").isNotEmpty() }
        robot.interact { editor.moveCaret(10) }
        return editor
    }

    private fun runDelays() = fx { delays.toList().also { delays.clear() } }.forEach { fx { it() } }

    private fun altEnter(robot: FxRobot) {
        val area = area()
        robot.interact {
            Event.fireEvent(area, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, true, false))
        }
    }

    /** The texts of the labels in the caret popups showing. */
    private fun popupTexts(): List<String> =
        fx {
            popups("caret-popup").flatMap { popup ->
                popup.content.flatMap { (it as Parent).lookupAll(".label") }.map { (it as Label).text }
            }
        }.filter { it.isNotBlank() }

    private fun noCaretPopup() = fx { popups("caret-popup").isEmpty() }

    @Test
    fun `Alt+Enter at a source's diagnostic lists its fix and Enter applies it as one undo step`(robot: FxRobot) {
        val editor = openSourceFixes(robot)

        altEnter(robot)
        awaitTrue("the fix listed") { popups("caret-popup").isNotEmpty() && fixTitles().isNotEmpty() }
        assertEquals(listOf("Rename the key"), fixTitles())
        assertEquals(bounds(editor, 10).minX, fx { popups("caret-popup").single().x }, 1.0, "at the caret")

        press(robot, KeyCode.ENTER)
        val renamed = "{\"a\": 1, \"b\": 2}\n"
        awaitTrue("applied") { fx { editor.text } == renamed }
        press(robot, KeyCode.Z, shortcut = true)
        assertEquals(sourceOriginal, fx { editor.text })
    }

    @Test
    fun `Alt+Enter after a change says the text changed until the source has checked again`(robot: FxRobot) {
        val editor = openSourceFixes(robot)
        altEnter(robot)
        awaitTrue("the fix listed") { popups("caret-popup").isNotEmpty() && fixTitles().isNotEmpty() }

        typeText(robot, "x")
        altEnter(robot)

        val message = "The text changed. Ask for the quick fixes again."
        awaitTrue("the message") { popupTexts() == listOf(message) }
        assertEquals(1, popups("caret-popup").size, "the fix list is gone, only the message shows")
        assertEquals(bounds(editor, 11).minX, fx { popups("caret-popup").single().x }, 1.0, "at the caret")

        runDelays()
        awaitTrue("checked again") {
            fx {
                (EditorDiagnostics.ownerOf(editor) as SourceDiagnosticsRunner).let { it.analysedVersion == it.version }
            }
        }
        altEnter(robot)
        awaitTrue("the fix listed again") { popupTexts() == listOf("Rename the key") }
        assertEquals(1, popups("caret-popup").size)
    }

    @Test
    fun `Alt+Enter where no diagnostic is says there are no quick fixes`(robot: FxRobot) {
        val editor = openSourceFixes(robot)
        robot.interact { editor.moveCaret(1) }

        altEnter(robot)

        awaitTrue("the placeholder") { popupTexts() == listOf("No quick fixes") }
    }

    @Test
    fun `detaching the source hides its quick fix popup`(robot: FxRobot) {
        openSourceFixes(robot)
        altEnter(robot)
        awaitTrue("the fix listed") { popups("caret-popup").isNotEmpty() && fixTitles().isNotEmpty() }

        fx { sourceHandle.close() }

        awaitTrue("no popup left") { noCaretPopup() }
    }

    @Test
    fun `detaching the source hides its message too`(robot: FxRobot) {
        openSourceFixes(robot)
        typeText(robot, "x")
        altEnter(robot)
        awaitTrue("the message") { popupTexts().isNotEmpty() }

        fx { sourceHandle.close() }

        awaitTrue("no popup left") { noCaretPopup() }
    }

    /** Code intelligence whose `.json` editors get the diagnostics of [source] (named JSON). */
    private fun jsonIntelligence(source: DiagnosticsSource) {
        servers = FakeLanguageServers(listOf(PySpec()), dir, dispatch = Platform::runLater)
        intelligence =
            fx {
                CodeIntelligence(
                    servers.servers,
                    FXCollections.observableSet(),
                    CompletionFeature(),
                    SourceDiagnosticsFeature(),
                ) { emptyList() }
            }
        fx { intelligence.addDiagnosticsSource({ it.toString().endsWith(".json") }, "JSON", source) }
    }

    private fun pressShiftF2(robot: FxRobot) {
        val area = area()
        robot.interact {
            Event.fireEvent(area, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F2, true, false, false, false))
        }
    }

    @Test
    fun `F2 moves the caret to a source's problem and opens its hover, Shift+F2 before the first wraps to the last`(
        robot: FxRobot,
    ) {
        jsonIntelligence(
            DiagnosticsSource { _, _, _ ->
                listOf(SourceDiagnostic(9, 12, SourceSeverity.WARNING, "Duplicate key \"a\"", "duplicate-key"))
            },
        )
        val editor = open(robot, dir.resolve("a.json"), "{\"a\": 1, \"a\": 2}\n", listOf(intelligence))
        awaitTrue("underlined") { styled(".diagnostic-warning").isNotEmpty() }
        robot.interact { editor.moveCaret(0) }

        press(robot, KeyCode.F2)
        assertEquals(9, fx { editor.caretOffset })
        val section =
            fx {
                popups("hover-popup")
                    .single()
                    .content
                    .single()
                    .lookup(".diagnostic-hover")
            }
        assertEquals(true, section != null, "the hover shows the diagnostic")

        robot.interact { editor.moveCaret(3) }
        pressShiftF2(robot)
        assertEquals(9, fx { editor.caretOffset }, "nothing before the caret: wrapped to the last problem")
    }

    /** The texts of the placeholders of the caret popups shown. */
    private fun caretNotes(): List<String> =
        fx {
            popups("caret-popup").flatMap {
                it.content.flatMap { node ->
                    node.lookupAll(".caret-popup-placeholder")
                }
            }
        }.map { fx { (it as Label).text } }

    @Test
    fun `F2 in an editor without problems notes it at the caret until the editor closes, and focus decides the blocker`(
        robot: FxRobot,
    ) {
        jsonIntelligence(DiagnosticsSource { _, _, _ -> emptyList() })
        open(robot, dir.resolve("a.json"), "{}\n", listOf(intelligence))
        val elsewhere = TextField()
        robot.interact {
            container.children += elsewhere
            area().requestFocus()
        }
        awaitTrue("checked") { fx { intelligence.problemBlocker() } == null }

        press(robot, KeyCode.F2)
        assertEquals(listOf("No problems shown in this file"), caretNotes())
        press(robot, KeyCode.F2)
        assertEquals(listOf("No problems shown in this file"), caretNotes(), "the same note again, not a second one")

        robot.interact { elsewhere.requestFocus() }
        assertEquals("no editor with problems checked", fx { intelligence.problemBlocker() })

        robot.interact { view?.dispose() }
        assertEquals(emptyList(), caretNotes(), "the note went with the editor")
    }

    private fun fixTitles(): List<String> =
        fx {
            popups("caret-popup").flatMap { popup ->
                popup.content.flatMap { (it as Parent).lookupAll(".caret-popup-label") }.map { (it as Label).text }
            }
        }

    @Test
    fun `the hover shows the diagnostic before the other sections`(robot: FxRobot) {
        val editor = setUp(robot)
        robot.interact { editor.moveCaret(5) }
        press(robot, KeyCode.F1)
        val sections =
            fx {
                val popup = popups("hover-popup").single()
                (
                    popup.content.single().lookup(
                        ".hover-sections",
                    ) as Parent
                ).childrenUnmodifiable.filter { it !is Separator }
            }
        assertEquals(2, sections.size)
        assertEquals(true, "diagnostic-hover" in sections[0].styleClass)
        val message = fx { sections[0].lookup(".diagnostic-hover-message") as Label }
        assertEquals("Name `Path` used when not defined", message.text)
        assertEquals("doc", (sections[1] as Label).text)
    }
}
