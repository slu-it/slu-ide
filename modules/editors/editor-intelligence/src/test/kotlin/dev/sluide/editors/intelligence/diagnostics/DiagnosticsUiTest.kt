package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.EditorUiFixture
import dev.sluide.editors.intelligence.PySpec
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceFix
import dev.sluide.editors.intelligence.SourceSeverity
import dev.sluide.editors.intelligence.awaitTrue
import dev.sluide.editors.intelligence.binding.BindingFeature
import dev.sluide.editors.intelligence.completion.CompletionFeature
import dev.sluide.editors.intelligence.ui.CaretOverlays
import dev.sluide.editors.intelligence.ui.HoverFeature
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
import javafx.scene.text.Text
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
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
    fun `Alt+Enter after the server's text changed message lists the fixes in its place, and one Escape closes them`(
        robot: FxRobot,
    ) {
        val editor = setUp(robot)
        server.codeActions =
            listOf(
                Either.forRight(
                    CodeAction("import pathlib.Path").apply {
                        edit =
                            WorkspaceEdit(
                                mapOf(LspUris.of(file) to listOf(TextEdit(Range(Position(0, 0), Position(0, 0)), "x"))),
                            )
                    },
                ),
            )
        robot.interact { editor.moveCaret(6) }
        // The list and the message are the quick fixes' own: each hides what else of the editor shows. No toolkit in
        // the unit tests, so only here do they open.
        val otherHid = AtomicBoolean()
        val other = fx { CaretOverlays.register(editor) { otherHid.set(true) } }
        try {
            altEnter(robot)
            awaitTrue("the fix listed") { fixTitles() == listOf("import pathlib.Path") }
            assertEquals(true, otherHid.get(), "the list hid the other overlay")
            otherHid.set(false)
            robot.interact { editor.applyEdits(listOf(OffsetEdit(0, 0, "#"))) }
            press(robot, KeyCode.ENTER)
            awaitTrue("the message") { popupTexts() == listOf("The text changed. Ask for the quick fixes again.") }
            assertEquals(true, otherHid.get(), "the message hid the other overlay")

            altEnter(robot)

            awaitTrue("the list in its place") { fixTitles() == listOf("import pathlib.Path") }
            assertEquals(1, popups("caret-popup").size, "the message is gone")
            press(robot, KeyCode.ESCAPE)
            assertEquals(true, noCaretPopup(), "one Escape closes the list")
        } finally {
            fx { other.close() }
        }
    }

    @Test
    fun `a source's diagnostic shows underlined, in the gutter and in the hover on F1, and is checked after a change`(
        robot: FxRobot,
    ) {
        val analyses = AtomicInteger()
        val duplicate =
            DiagnosticsSource { _, _, _ ->
                analyses.incrementAndGet()
                listOf(SourceDiagnostic(9, 12, SourceSeverity.WARNING, "Duplicate key \"a\"", "duplicate-key"))
            }
        jsonIntelligence(duplicate)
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
        sourceHandle =
            jsonIntelligence(rename) { _, action ->
                delays += action
                AutoCloseable { delays -= action }
            }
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

    /**
     * Code intelligence whose `.json` editors get the diagnostics of [source] (named JSON), its runner's delays
     * kept by [schedule] if given; the handle detaches the source.
     */
    private fun jsonIntelligence(
        source: DiagnosticsSource,
        schedule: ((Duration, () -> Unit) -> AutoCloseable)? = null,
    ): AutoCloseable {
        servers = FakeLanguageServers(listOf(PySpec()), dir, dispatch = Platform::runLater)
        intelligence =
            fx {
                CodeIntelligence(
                    servers.servers,
                    FXCollections.observableSet(),
                    CompletionFeature(),
                    if (schedule == null) SourceDiagnosticsFeature() else SourceDiagnosticsFeature(schedule = schedule),
                ) { emptyList() }
            }
        return fx { intelligence.addDiagnosticsSource({ it.toString().endsWith(".json") }, "JSON", source) }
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
        val overlaysBefore = fx { CaretOverlays.editorCount }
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
        assertEquals(overlaysBefore, fx { CaretOverlays.editorCount }, "and its registry entries")
    }

    private fun hoverShows() = popups("hover-popup").isNotEmpty()

    @Test
    fun `F2 then Alt+Enter leaves only the quick fix list, and one Escape closes it`(robot: FxRobot) {
        val editor = openSourceFixes(robot)

        press(robot, KeyCode.F2)
        awaitTrue("the hover") { hoverShows() }
        altEnter(robot)

        awaitTrue("the fix listed") { fixTitles() == listOf("Rename the key") }
        assertEquals(false, hoverShows(), "the hover went when the list opened")
        assertEquals(1, popups("caret-popup").size)

        press(robot, KeyCode.ESCAPE)

        assertEquals(true, noCaretPopup(), "one Escape closes the list")
        assertEquals(false, hoverShows())
        assertEquals(9, fx { editor.caretOffset })
    }

    @Test
    fun `the mouse rest opens a hover while no list shows, and none while the source's quick fix list shows`(
        robot: FxRobot,
    ) {
        val editor = openSourceFixes(robot)
        // Characters of the problem (the caret is on 10): there the hover has something to show.
        val before = bounds(editor, 9, 10)
        mouseMove(robot, before.centerX, before.centerY)
        awaitTrue("the hover of the rest") { hoverShows() }

        altEnter(robot)
        awaitTrue("the fix listed") { fixTitles() == listOf("Rename the key") }
        assertEquals(false, hoverShows(), "the list hid the hover")
        val beside = bounds(editor, 11, 12)
        mouseMove(robot, beside.centerX, beside.centerY)

        // A rest that opens nothing has no signal; the hover's rest delay is 500 ms, so a hover would show well within.
        Thread.sleep(1200)
        assertEquals(false, hoverShows(), "no hover beside the list")
        assertEquals(listOf("Rename the key"), fixTitles(), "the list stays")
    }

    @Test
    fun `with the server's list or message showing a mouse rest opens no hover and F1 replaces them with the hover`(
        robot: FxRobot,
    ) {
        val editor = setUp(robot)
        server.codeActions =
            listOf(
                Either.forRight(
                    CodeAction("import pathlib.Path").apply {
                        edit =
                            WorkspaceEdit(
                                mapOf(LspUris.of(file) to listOf(TextEdit(Range(Position(0, 0), Position(0, 0)), "x"))),
                            )
                    },
                ),
            )
        robot.interact { editor.moveCaret(6) }
        altEnter(robot)
        awaitTrue("the fix listed") { fixTitles() == listOf("import pathlib.Path") }
        val first = bounds(editor, 2, 3)
        mouseMove(robot, first.centerX, first.centerY)
        // A rest that opens nothing has no signal; the rest delay is 50 ms, so a hover would show well within this.
        Thread.sleep(400)
        assertEquals(false, hoverShows(), "no hover beside the list")

        press(robot, KeyCode.F1)
        awaitTrue("the hover") { hoverShows() }
        assertEquals(true, noCaretPopup(), "F1 closed the list")

        altEnter(robot)
        awaitTrue("the fix listed again") { fixTitles() == listOf("import pathlib.Path") }
        robot.interact { editor.applyEdits(listOf(OffsetEdit(0, 0, "#"))) }
        press(robot, KeyCode.ENTER)
        awaitTrue("the message") { popupTexts() == listOf("The text changed. Ask for the quick fixes again.") }
        val second = bounds(editor, 3, 4)
        mouseMove(robot, second.centerX, second.centerY)
        // As above: no signal for a rest that opens nothing.
        Thread.sleep(400)
        assertEquals(false, hoverShows(), "no hover beside the message")

        press(robot, KeyCode.F1)
        awaitTrue("the hover again") { hoverShows() }
        assertEquals(true, noCaretPopup(), "F1 closed the message")
    }

    @Test
    fun `F2 without problems then Alt+Enter leaves only the no quick fixes message`(robot: FxRobot) {
        jsonIntelligence(DiagnosticsSource { _, _, _ -> emptyList() })
        open(robot, dir.resolve("a.json"), "{}\n", listOf(intelligence))
        awaitTrue("checked") { fx { intelligence.problemBlocker() } == null }

        press(robot, KeyCode.F2)
        assertEquals(listOf("No problems shown in this file"), caretNotes())
        altEnter(robot)

        awaitTrue("the placeholder") { popupTexts() == listOf("No quick fixes") }
        assertEquals(1, popups("caret-popup").size, "the note went")
    }

    @Test
    fun `F2 with the quick fix list open closes it and opens the hover at the new caret`(robot: FxRobot) {
        val editor = openSourceFixes(robot)
        altEnter(robot)
        awaitTrue("the fix listed") { fixTitles() == listOf("Rename the key") }

        press(robot, KeyCode.F2)

        awaitTrue("the hover") { hoverShows() }
        assertEquals(true, noCaretPopup(), "the list went")
        assertEquals(9, fx { editor.caretOffset })
    }

    @Test
    fun `Alt+Enter right after opening says the file is still being checked, not that the text changed`(
        robot: FxRobot,
    ) {
        val gate = CountDownLatch(1)
        jsonIntelligence(
            DiagnosticsSource { _, _, _ ->
                gate.await()
                emptyList()
            },
        )
        try {
            open(robot, dir.resolve("a.json"), "{}\n", listOf(intelligence))

            altEnter(robot)

            awaitTrue("the message") {
                popupTexts() == listOf("The file is still being checked. Try again in a moment.")
            }
        } finally {
            gate.countDown()
        }
    }

    private fun fixTitles(): List<String> =
        fx {
            popups("caret-popup").flatMap { popup ->
                popup.content.flatMap { (it as Parent).lookupAll(".caret-popup-label") }.map { (it as Label).text }
            }
        }

    @Test
    fun `a hover source's Markdown shows rendered on F1 after a source's diagnostic`(robot: FxRobot) {
        val duplicate =
            DiagnosticsSource { _, _, _ ->
                listOf(SourceDiagnostic(9, 12, SourceSeverity.WARNING, "Duplicate key \"a\"", "duplicate-key"))
            }
        jsonIntelligence(duplicate)
        fx { intelligence.addHoverSource({ true }) { _, _, offset, _ -> "The **key** at $offset" } }
        val editor = open(robot, dir.resolve("a.json"), "{\"a\": 1, \"a\": 2}\n", listOf(intelligence))
        awaitTrue("underlined") { styled(".diagnostic-warning").isNotEmpty() }

        robot.interact { editor.moveCaret(10) }
        press(robot, KeyCode.F1)

        val sections = {
            fx {
                popups("hover-popup").singleOrNull()?.let { popup ->
                    (popup.content.single().lookup(".hover-sections") as Parent)
                        .childrenUnmodifiable
                        .filter { it !is Separator }
                }
            }
        }
        awaitTrue("both sections") { sections()?.size == 2 }
        val (diagnostic, source) = sections().orEmpty()
        assertEquals(true, "diagnostic-hover" in diagnostic.styleClass)
        val texts = fx { source.lookupAll(".markup-text").map { (it as Text).text } }
        assertEquals(listOf("The ", "key", " at 10"), texts)
        assertEquals("key", fx { (source.lookup(".markup-strong") as Text).text })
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
