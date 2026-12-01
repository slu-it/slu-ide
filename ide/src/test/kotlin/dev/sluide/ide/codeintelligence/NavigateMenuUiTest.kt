package dev.sluide.ide.codeintelligence

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.GO_TO_KEY_PATH_KEYS
import dev.sluide.editors.intelligence.InstallPrompts
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import dev.sluide.editors.intelligence.KeyPathTarget
import dev.sluide.editors.intelligence.NEXT_PROBLEM_KEYS
import dev.sluide.editors.intelligence.PREVIOUS_PROBLEM_KEYS
import dev.sluide.editors.intelligence.SourceRange
import dev.sluide.editors.intelligence.SourceRenameResult
import dev.sluide.editors.intelligence.SourceSymbol
import dev.sluide.editors.intelligence.SymbolSource
import dev.sluide.editors.intelligence.addSymbolSource
import dev.sluide.fileviewers.languages.PythonFileViewer
import dev.sluide.findinfiles.FIND_IN_FILES_KEYS
import dev.sluide.ide.find.FindInFilesEntry
import dev.sluide.ide.find.matchOpener
import dev.sluide.languageservers.FakeLanguageServers
import dev.sluide.languageservers.FakeServer
import dev.sluide.languageservers.LanguageServerSpec
import dev.sluide.languageservers.LspUris
import dev.sluide.languageservers.ServerCommand
import dev.sluide.projectdata.ProjectDataStore
import javafx.application.Platform
import javafx.event.Event
import javafx.event.EventType
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Label
import javafx.scene.control.ListView
import javafx.scene.control.Menu
import javafx.scene.control.MenuBar
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.layout.BorderPane
import javafx.stage.Popup
import javafx.stage.Stage
import javafx.stage.Window
import org.eclipse.lsp4j.DefinitionParams
import org.eclipse.lsp4j.DocumentSymbol
import org.eclipse.lsp4j.DocumentSymbolParams
import org.eclipse.lsp4j.HoverParams
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.LocationLink
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.SymbolInformation
import org.eclipse.lsp4j.SymbolKind
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentSyncKind
import org.eclipse.lsp4j.WorkspaceSymbol
import org.eclipse.lsp4j.WorkspaceSymbolParams
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Navigate menu over a window's code intelligence: a Shortcut+B press in a bound editor goes to the definition
 * once although the menu has the same accelerator, and Back and Forward (the menu item, Shortcut+Alt+Right in the
 * editor) return after the jump, File Structure and Go to Symbol open the search popup whose Enter jumps, and opening
 * the menu enables its items by the focus and the server. The flows are the editor-intelligence module's tests. Needs a
 * display: accelerators run only in a scene's key dispatch, after the editor's own bindings, and keys reach a popup
 * only through its owner window.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class NavigateMenuUiTest {
    @TempDir
    lateinit var dir: Path

    private val root = BorderPane()

    /** Another control of the window that can take the focus. */
    private val elsewhere by lazy(LazyThreadSafetyMode.NONE) { TextField() }
    private lateinit var servers: FakeLanguageServers
    private lateinit var intelligence: CodeIntelligence
    private var view: FileView? = null
    private val definitionRequests = AtomicInteger()
    private val symbolRequests = AtomicInteger()

    /** Find in Files as the menu sees it: [blocker] says why it cannot open, [opened] counts the openings. */
    private val find =
        object : FindInFilesEntry {
            var blocker: String? = null
            var opened = 0

            override fun blocker() = blocker

            override fun open(window: Window): Boolean = true.also { opened++ }
        }

    /**
     * Declares definitions, answered with `def run` in the file, and document and workspace symbols: `run` and
     * `main`.
     */
    private inner class Server : FakeServer() {
        init {
            capabilities =
                ServerCapabilities().apply {
                    setTextDocumentSync(TextDocumentSyncKind.Incremental)
                    definitionProvider = Either.forLeft(true)
                    documentSymbolProvider = Either.forLeft(true)
                    workspaceSymbolProvider = Either.forLeft(true)
                }
        }

        private val run = Range(Position(0, 4), Position(0, 7))
        private val main = Range(Position(5, 4), Position(5, 8))

        override fun documentSymbol(
            params: DocumentSymbolParams,
        ): CompletableFuture<List<Either<SymbolInformation, DocumentSymbol>>> {
            symbolRequests.incrementAndGet()
            val symbols =
                listOf(
                    DocumentSymbol("run", SymbolKind.Function, Range(Position(0, 0), Position(2, 0)), run),
                    DocumentSymbol("main", SymbolKind.Function, Range(Position(5, 0), Position(6, 0)), main),
                )
            return CompletableFuture.completedFuture(symbols.map { Either.forRight(it) })
        }

        override fun symbol(
            params: WorkspaceSymbolParams,
        ): CompletableFuture<Either<List<SymbolInformation>, List<WorkspaceSymbol>>> {
            val symbol = WorkspaceSymbol("main", SymbolKind.Function, Either.forLeft(Location(LspUris.of(file), main)))
            return CompletableFuture.completedFuture(Either.forRight(listOf(symbol)))
        }

        override fun definition(
            params: DefinitionParams,
        ): CompletableFuture<Either<List<Location>, List<LocationLink>>> {
            definitionRequests.incrementAndGet()
            val location = Location(LspUris.of(file), Range(Position(0, 4), Position(0, 7)))
            return CompletableFuture.completedFuture(Either.forLeft(listOf(location)))
        }
    }

    private val spec =
        object : LanguageServerSpec {
            override val id = "python"
            override val name = "Python"

            override fun matches(file: Path) = file.fileName.toString().endsWith(".py")

            override fun languageId(file: Path) = "python"

            override fun command() = ServerCommand(Path.of("fake-server"))
        }

    private val text = "def run():\n    pass\n\nrun()\n\ndef main():\n    pass\n"
    private var fileName = "a.py"
    private val file get() = dir.resolve(fileName)

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(root, 600.0, 400.0)
        stage.show()
    }

    @AfterEach
    fun close() {
        fx {
            view?.dispose()
            intelligence.close()
        }
        servers.close()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get(5, TimeUnit.SECONDS)

    /** The window: the Navigate menu over a Python editor bound to the fake server, the caret on the call of `run`. */
    private fun setUp(
        robot: FxRobot,
        json: Boolean = false,
        yaml: Boolean = false,
    ): ExtensibleCodeEditor {
        if (json) fileName = "a.json"
        if (yaml) fileName = "a.yml"
        servers = FakeLanguageServers(listOf(spec), dir, dispatch = Platform::runLater) { Server() }
        servers.awaitRunning(spec)
        val prompts = InstallPrompts(ProjectDataStore(dir.resolve("p"), dir.resolve("shared.json"), emptyList()))
        intelligence = fx { CodeIntelligence(servers.servers, prompts) { false } }
        file.writeText(
            when {
                json -> "{\"a\": {\"b\": 1}}"
                yaml -> YAML
                else -> text
            },
        )
        fx { intelligence.addSymbolSource({ it.toString().endsWith(".yml") }, AnchorSource) }
        fx {
            intelligence.addKeyPathSource({ it.toString().endsWith(".json") }, "JSON") { _, _, _ ->
                object : KeyPathLookup {
                    override fun at(offset: Int): KeyPathPlace? = null

                    override fun find(
                        query: String,
                        near: Int,
                    ): KeyPathTarget = KeyPathTarget.NotFound("Not found: $query")
                }
            }
        }
        var editor: ExtensibleCodeEditor? = null
        val services =
            WindowServices().apply {
                register(
                    CodeEditorExtensions::class.java,
                    CodeEditorExtensions().apply {
                        add(
                            CodeEditorExtension {
                                editor = it
                                null
                            },
                        )
                        add(intelligence)
                    },
                )
            }
        val opened = fx { PythonFileViewer().open(file) }
        view = opened
        robot.interact {
            root.top = MenuBar(navigateMenu(intelligence, find, root.scene.window))
            root.bottom = elsewhere
            root.center = opened.node
            opened.host =
                object : FileViewHost {
                    override fun openFile(file: Path) = false

                    override fun openWebPage(uri: URI) {}

                    override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
                }
        }
        val bound = checkNotNull(editor)
        robot.interact {
            area().requestFocus()
            bound.moveCaret(23)
        }
        return bound
    }

    private fun area(): Node = checkNotNull(view?.node?.lookup(".styled-text-area"))

    /** The search popup's field while it shows. */
    private fun searchField(): TextField? =
        fx {
            Window
                .getWindows()
                .filterIsInstance<Popup>()
                .filter { it.isShowing }
                .firstNotNullOfOrNull { it.scene.lookup(".search-popup-field") as? TextField }
        }

    /** A key [type] event as the window dispatches it to the focused editor: a popup shown gets it first. */
    private fun key(
        robot: FxRobot,
        type: EventType<KeyEvent>,
        code: KeyCode,
        character: String = "",
    ) {
        robot.interact { Event.fireEvent(area(), KeyEvent(type, character, "", code, false, false, false, false)) }
    }

    private fun menu(): Menu = fx { (root.top as MenuBar).menus.single() }

    /** A key press as it reaches the focused editor: through the scene, whose accelerators come after the editor. */
    private fun press(
        robot: FxRobot,
        code: KeyCode,
        alt: Boolean = false,
    ) {
        val mac = "mac" in System.getProperty("os.name").lowercase()
        robot.interact {
            Event.fireEvent(area(), KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, !mac, alt, mac))
        }
    }

    /** Waits until the server has handled every request sent before: one more request, answered in order. */
    private fun serverIdle() {
        val answered = CountDownLatch(1)
        val params = HoverParams(TextDocumentIdentifier(LspUris.of(file)), Position(0, 0))
        fx {
            servers.servers.session(spec).request(
                { it.textDocumentService.hover(params) },
                { answered.countDown() },
                { answered.countDown() },
            )
        }
        assertTrue(answered.await(5, TimeUnit.SECONDS), "the server answered")
    }

    @Test
    fun `Shortcut+B in a bound editor goes to the definition once although the Navigate menu has the same key`(
        robot: FxRobot,
    ) {
        val editor = setUp(robot)
        assertEquals(
            listOf(
                "Back",
                "Forward",
                null,
                "Go to Definition",
                "Find Usages",
                "File Structure",
                "Go to Symbol…",
                "Go to JSON/YAML Path…",
                null,
                "Next Problem",
                "Previous Problem",
                null,
                "Find in Files…",
            ),
            menu().items.map { it.text },
        )
        press(robot, KeyCode.B)
        serverIdle()
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals(4, fx { editor.caretOffset })
        assertEquals(1, definitionRequests.get(), "one request: the editor took the key, the accelerator did not run")
    }

    @Test
    fun `Navigate - Back returns to where the jump started, and Shortcut+Alt+Right in the editor goes forward`(
        robot: FxRobot,
    ) {
        val editor = setUp(robot)
        val back = menu().items.single { it.text == "Back" }
        assertTrue(fx { back.isDisable }, "nothing to go back to yet")
        robot.interact { intelligence.goToDefinition() }
        serverIdle()
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals(4, fx { editor.caretOffset })

        assertFalse(fx { back.isDisable })
        robot.interact { back.fire() }
        assertEquals(23, fx { editor.caretOffset })
        press(robot, KeyCode.RIGHT, alt = true)
        assertEquals(4, fx { editor.caretOffset })
    }

    @Test
    fun `a match opened from a focused bound editor through the Find in Files opener is recorded for Back`(
        robot: FxRobot,
    ) {
        setUp(robot)
        val back = menu().items.single { it.text == "Back" }
        assertTrue(fx { back.isDisable }, "nothing to go back to yet")
        // The popup's opening captures the focused editor; the match is opened later, with the focus elsewhere.
        val opener = fx { matchOpener(intelligence) { _, _, _ -> } }
        // The focus leaves the editor before the match opens, as when the popup takes it.
        robot.interact { elsewhere.requestFocus() }

        robot.interact { opener.open(file, 0, 4) }

        assertFalse(fx { back.isDisable }, "the jump is recorded")
    }

    @Test
    fun `Navigate - File Structure lists the file's symbols in the search popup, and Enter on one jumps to it`(
        robot: FxRobot,
    ) {
        val editor = setUp(robot)
        val structure = menu().items.single { it.text == "File Structure" }
        robot.interact { structure.fire() }
        // The symbols arrive from the server.
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) { searchField() != null && listSize() == 2 }
        key(robot, KeyEvent.KEY_PRESSED, KeyCode.DOWN)
        key(robot, KeyEvent.KEY_PRESSED, KeyCode.ENTER)
        assertEquals(text.indexOf("main"), fx { editor.caretOffset })
        assertTrue(searchField() == null, "the popup closed")
    }

    @Test
    fun `Shortcut+F12 in a bound editor shows the file structure once although the Navigate menu has the same key`(
        robot: FxRobot,
    ) {
        setUp(robot)
        press(robot, KeyCode.F12)
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) { searchField() != null && listSize() == 2 }
        serverIdle()
        assertEquals(1, symbolRequests.get(), "one request: the editor took the key, the accelerator did not run")
    }

    @Test
    fun `Navigate - Go to Symbol searches the typed name, and Enter on the match jumps to it`(robot: FxRobot) {
        val editor = setUp(robot)
        val symbol = menu().items.single { it.text == "Go to Symbol…" }
        robot.interact { symbol.fire() }
        val field = checkNotNull(searchField()) { "the search popup shows" }
        for (character in "main") key(robot, KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, character.toString())
        assertEquals("main", fx { field.text })
        // The search waits 200 ms after the last key, then the server answers.
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) { listSize() == 1 }
        key(robot, KeyEvent.KEY_PRESSED, KeyCode.ENTER)
        assertEquals(text.indexOf("main"), fx { editor.caretOffset })
        assertTrue(fx { intelligence.history.canGoBack.get() }, "the jump is recorded")
    }

    /** The number of rows in the shown search popup's list. */
    private fun listSize(): Int =
        fx {
            Window
                .getWindows()
                .filterIsInstance<Popup>()
                .filter { it.isShowing }
                .firstNotNullOfOrNull { it.scene.lookup(".caret-popup-list") as? ListView<*> }
                ?.items
                ?.size ?: -1
        }

    @Test
    fun `opening the menu enables the editor's items only for a focused editor whose server answers them`(
        robot: FxRobot,
    ) {
        setUp(robot)
        val names = listOf("Go to Definition", "Find Usages", "File Structure", "Go to Symbol…")
        val items = names.map { name -> menu().items.single { it.text == name } }
        robot.interact { menu().onShowing.handle(null) }
        // The server declares definitions and symbols, not references.
        assertEquals(listOf(false, true, false, false), items.map { it.isDisable })

        robot.interact {
            elsewhere.requestFocus()
            menu().onShowing.handle(null)
        }
        assertEquals(
            listOf(true, true, true, false),
            items.map { it.isDisable },
            "no editor with code intelligence focused; Go to Symbol asks the running server",
        )

        robot.interact {
            area().requestFocus()
            menu().onShowing.handle(null)
        }
        assertEquals(listOf(false, true, false, false), items.map { it.isDisable })
    }

    /** The texts of the labels of the popups shown. */
    private fun popupTexts(): List<String> =
        fx {
            Window
                .getWindows()
                .filterIsInstance<Popup>()
                .filter { it.isShowing }
                .flatMap { popup ->
                    popup.scene.root
                        .lookupAll(".label")
                        .mapNotNull { (it as? Label)?.text }
                }
        }

    @Test
    fun `Next and Previous Problem follow Go to Symbol with F2 keys, are enabled by a focused checked editor, and act`(
        robot: FxRobot,
    ) {
        setUp(robot)
        val items = listOf("Next Problem", "Previous Problem").map { name -> menu().items.single { it.text == name } }
        assertEquals(listOf(NEXT_PROBLEM_KEYS, PREVIOUS_PROBLEM_KEYS), items.map { it.accelerator })
        val symbol = menu().items.indexOfFirst { it.text == "Go to Symbol…" }
        assertEquals(listOf(items[0], items[1]), menu().items.subList(symbol + 3, symbol + 5))
        assertTrue(menu().items[symbol + 2] is SeparatorMenuItem, "after a separator")

        robot.interact {
            elsewhere.requestFocus()
            menu().onShowing.handle(null)
        }
        assertEquals(listOf(true, true), items.map { it.isDisable }, "no editor focused")

        robot.interact {
            area().requestFocus()
            menu().onShowing.handle(null)
        }
        assertEquals(listOf(false, false), items.map { it.isDisable })

        robot.interact { items[0].fire() }
        assertTrue("No problems shown in this file" in popupTexts(), "Next reached the editor: ${popupTexts()}")

        robot.interact {
            Window
                .getWindows()
                .filterIsInstance<Popup>()
                .toList()
                .forEach { it.hide() }
        }
        assertEquals(emptyList(), popupTexts())
        robot.interact { items[1].fire() }
        assertTrue("No problems shown in this file" in popupTexts(), "Previous reached the editor: ${popupTexts()}")

        robot.interact {
            elsewhere.requestFocus()
            menu().onShowing.handle(null)
        }
        assertEquals(listOf(true, true), items.map { it.isDisable })
        robot.interact { menu().onHidden.handle(null) }
        assertEquals(
            listOf(false, false),
            items.map { it.isDisable },
            "enabled again as Go to Symbol is, so that the accelerators act where no editor binding took the key",
        )
    }

    @Test
    fun `Go to Symbol is disabled while the menu shows with no editor bound, and enabled again after it hides`(
        robot: FxRobot,
    ) {
        setUp(robot)
        val item = menu().items.single { it.text == "Go to Symbol…" }
        robot.interact { view?.dispose() }
        view = null

        robot.interact { menu().onShowing.handle(null) }
        assertTrue(item.isDisable, "no editor bound: nothing to ask the server through")
        robot.interact { menu().onHidden.handle(null) }
        assertFalse(item.isDisable, "enabled again so that the accelerator always acts")
    }

    @Test
    fun `Find in Files has Shortcut+Shift+F, opens, and is disabled only while the menu shows without a folder`(
        robot: FxRobot,
    ) {
        setUp(robot)
        val item = menu().items.single { it.text == "Find in Files…" }
        assertEquals(FIND_IN_FILES_KEYS, item.accelerator)
        assertTrue(menu().items[menu().items.indexOf(item) - 1] is SeparatorMenuItem, "after a separator")
        robot.interact { item.fire() }
        assertEquals(1, find.opened)

        find.blocker = "no folder open"
        robot.interact { menu().onShowing.handle(null) }
        assertTrue(item.isDisable, "no folder open")
        robot.interact { menu().onHidden.handle(null) }
        assertFalse(item.isDisable, "enabled again so that the accelerator always acts")

        find.blocker = null
        robot.interact { menu().onShowing.handle(null) }
        assertFalse(item.isDisable)
    }

    /** The Go to Path field's text field while its popup shows. */
    private fun pathField(): TextField? =
        fx {
            Window
                .getWindows()
                .filterIsInstance<Popup>()
                .filter { it.isShowing }
                .firstNotNullOfOrNull { it.scene.lookup(".go-to-key-path-field") as? TextField }
        }

    @Test
    fun `Go to JSON-YAML Path follows Go to Symbol, is enabled by a focused key path editor, and opens its field`(
        robot: FxRobot,
    ) {
        setUp(robot, json = true)
        val item = menu().items.single { it.text == "Go to JSON/YAML Path…" }
        assertEquals(GO_TO_KEY_PATH_KEYS, item.accelerator)
        val symbol = menu().items.indexOfFirst { it.text == "Go to Symbol…" }
        assertEquals(symbol + 1, menu().items.indexOf(item))
        assertTrue(menu().items[symbol + 2] is SeparatorMenuItem, "before the problems group")

        robot.interact {
            elsewhere.requestFocus()
            menu().onShowing.handle(null)
        }
        assertTrue(item.isDisable, "no editor focused")

        robot.interact {
            area().requestFocus()
            menu().onShowing.handle(null)
        }
        assertFalse(item.isDisable)
        robot.interact { item.fire() }
        awaitField()

        robot.interact {
            elsewhere.requestFocus()
            menu().onShowing.handle(null)
        }
        assertTrue(item.isDisable)
        robot.interact { menu().onHidden.handle(null) }
        assertFalse(item.isDisable, "enabled again so that the accelerator always acts")
    }

    @Test
    fun `Go to Definition and Find Usages are enabled by a focused editor with a symbol source, and act there`(
        robot: FxRobot,
    ) {
        val editor = setUp(robot, yaml = true)
        val items = listOf("Go to Definition", "Find Usages").map { name -> menu().items.single { it.text == name } }
        robot.interact {
            elsewhere.requestFocus()
            menu().onShowing.handle(null)
        }
        assertEquals(listOf(true, true), items.map { it.isDisable }, "no editor focused")

        robot.interact {
            area().requestFocus()
            editor.moveCaret(12)
            menu().onShowing.handle(null)
        }
        assertEquals(listOf(false, false), items.map { it.isDisable })
        robot.interact { items[0].fire() }
        // The source answers on a virtual thread.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (fx { editor.caretOffset } != 4) {
            check(System.nanoTime() < deadline) { "timed out waiting for the jump to the anchor" }
            WaitForAsyncUtils.waitForFxEvents()
        }
    }

    private fun awaitField() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (pathField() == null) {
            check(System.nanoTime() < deadline) { "timed out waiting for the Go to Path field" }
            WaitForAsyncUtils.waitForFxEvents()
        }
    }
}

/** The text of the YAML editor: the anchor `x` at 4, its alias at 12. */
private const val YAML = "a: &x 1\nb: *x\n"

/** A symbol source over [YAML]: the alias's definition is the anchor. */
private object AnchorSource : SymbolSource {
    private val anchor = SourceRange(4, 5)
    private val alias = SourceRange(12, 13)

    override fun symbolAt(
        file: Path,
        text: String,
        offset: Int,
        cancelled: () -> Boolean,
    ): SourceSymbol? = if (offset in 12..13) SourceSymbol("x", alias, anchor, listOf(alias), true) else null

    override fun nameError(name: String): String? = null

    override fun rename(
        file: Path,
        text: String,
        symbol: SourceSymbol,
        newName: String,
    ): SourceRenameResult = SourceRenameResult.Refused("not here")
}
