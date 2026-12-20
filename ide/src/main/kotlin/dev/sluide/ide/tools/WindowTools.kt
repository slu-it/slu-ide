package dev.sluide.ide.tools

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.barcodes.Barcodes
import dev.sluide.codecs.Codecs
import dev.sluide.coloring.Coloring
import dev.sluide.converting.Converting
import dev.sluide.databases.Databases
import dev.sluide.docker.Docker
import dev.sluide.dockersandbox.AskClaude
import dev.sluide.dockersandbox.DockerSandbox
import dev.sluide.dockersandbox.SandboxAction
import dev.sluide.dockersandbox.SandboxNotAllowedException
import dev.sluide.editors.area.EditorArea
import dev.sluide.editors.area.EditorTab
import dev.sluide.games.Game
import dev.sluide.ide.ProjectService
import dev.sluide.ide.isMac
import dev.sluide.speech.ReadAloud
import dev.sluide.terminal.TerminalStartException
import dev.sluide.terminal.Terminals
import dev.sluide.translation.Translate
import javafx.application.Platform
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import javafx.stage.Stage
import javafx.stage.Window
import java.net.URI
import java.nio.file.Path

/**
 * The tools of one window: the Terminal and Docker Sandbox menus with the terminal tabs they open in the
 * [editorArea], the Tools menu with the Coloring, Codecs, Converting, Read Aloud, Translate and Barcodes tabs (ADR 0110,
 * ADR 0112, ADR 0115, ADR 0124, ADR 0126, ADR 0174), the Services menu with the Databases and Docker tabs (ADR 0118,
 * ADR 0121) and the Games menu with the tabs of the window's [Game] beans (ADR 0208; both menus sorted by title).
 * [showError] shows why a tool cannot be started.
 * Used on the JavaFX thread.
 */
internal class WindowTools(
    private val projectService: ProjectService,
    /** The window's terminals; tests read them to check what was opened. */
    internal val terminals: Terminals,
    private val dockerSandbox: DockerSandbox,
    private val editorArea: EditorArea,
    backgroundTasks: BackgroundTasks,
    coloring: Coloring,
    codecs: Codecs,
    converting: Converting,
    readAloud: ReadAloud,
    translate: Translate,
    barcodes: Barcodes,
    docker: Docker,
    databases: Databases,
    /** Every game bean of the window (ADR 0208). */
    games: List<Game>,
    /** Opens a web page in the system browser. */
    openWebPage: (URI) -> Unit,
    private val showError: (Stage, String) -> Unit,
) {
    /** Ask Claude of the code editors' context menu: prompts to this window's sandbox sessions. */
    internal val askClaude =
        AskClaude(
            dockerSandbox,
            terminals,
            backgroundTasks,
            editorArea::open,
            editorArea::select,
            showError = { editorArea.showError(it) },
            dialogOwner = { editorArea.scene?.window },
        )

    /** The Coloring tool of the Tools menu. */
    internal val coloringTool = WindowTool("Coloring", coloring::createTab)

    /** The Codecs tool of the Tools menu. */
    internal val codecsTool = WindowTool("Codecs", codecs::createTab)

    /** The Converting tool of the Tools menu. */
    internal val convertingTool = WindowTool("Converting", converting::createTab)

    /** The Read Aloud tool of the Tools menu. */
    internal val readAloudTool = WindowTool("Read Aloud", readAloud::createTab)

    /** The Translate tool of the Tools menu. */
    internal val translateTool = WindowTool("Translate", translate::createTab, newTabEachTime = true)

    /** The Barcodes tool of the Tools menu. */
    internal val barcodesTool = WindowTool("Barcodes", barcodes::createTab)

    /** The Tools menu logic; tests choose tools through it. */
    internal val toolsMenu =
        ToolsMenu(
            { editorArea.tabs },
            editorArea::open,
            editorArea::select,
            listOf(coloringTool, codecsTool, convertingTool, readAloudTool, translateTool, barcodesTool),
        )

    /** The Docker tool of the Services menu, on IntelliJ's key for its Services tool window. */
    internal val dockerTool =
        WindowTool(
            "Docker",
            docker::createTab,
            KeyCodeCombination(KeyCode.DIGIT8, if (isMac) KeyCombination.SHORTCUT_DOWN else KeyCombination.ALT_DOWN),
        )

    /** The Databases tool of the Services menu, on the key next to Docker's. */
    internal val databasesTool =
        WindowTool(
            "Databases",
            databases::createTab,
            KeyCodeCombination(KeyCode.DIGIT7, if (isMac) KeyCombination.SHORTCUT_DOWN else KeyCombination.ALT_DOWN),
        )

    /** The Services menu logic; tests choose tools through it. */
    internal val servicesMenu =
        ToolsMenu(
            { editorArea.tabs },
            editorArea::open,
            editorArea::select,
            listOf(dockerTool, databasesTool).sortedBy { it.title.lowercase() },
            "Services",
        )

    /** The Games menu logic; tests choose tools through it. */
    internal val gamesMenu = gamesToolsMenu(games, { editorArea.tabs }, editorArea::open, editorArea::select)

    init {
        coloring.showTab = { toolsMenu.open(coloringTool) }
        codecs.showTab = { toolsMenu.open(codecsTool) }
        converting.showTab = { toolsMenu.open(convertingTool) }
        readAloud.showTab = { toolsMenu.open(readAloudTool) }
        translate.openTab = { editorArea.open(it) }
        barcodes.showTab = { toolsMenu.open(barcodesTool) }
        barcodes.openUrl = openWebPage
        coloring.projectFolder.bind(projectService.projectFolder)
        docker.showTab = { servicesMenu.open(dockerTool) }
        docker.openTab = { editorArea.open(it) }
        docker.openUrl = openWebPage
        docker.projectFolder.bind(projectService.projectFolder)
        databases.showTab = { servicesMenu.open(databasesTool) }
        databases.openTab = { editorArea.open(it) }
        databases.projectFolder.bind(projectService.projectFolder)
    }

    /** The Tools menu: Coloring, Codecs, Converting, Read Aloud, Translate, Barcodes. */
    fun toolsMenu(): Menu = toolsMenu.menu()

    /** The Services menu, sorted by title: Databases, Docker. */
    fun servicesMenu(): Menu = servicesMenu.menu()

    /**
     * The Games menu, sorted by title: Block Breaker, Doubles, Minesweeper, Mini Golf, Orbit Guard, Pipe Puzzle,
     * Solitaire, Sudoku, Word Guess.
     */
    fun gamesMenu(): Menu = gamesMenu.menu()

    /** The Terminal menu: New Terminal. */
    fun terminalMenu(stage: Stage): Menu {
        val newTerminal =
            MenuItem("New Terminal").apply {
                // Ctrl+Shift+letter is not sent to the shell, so this also works while a terminal has the focus
                // (unlike Ctrl+letter shortcuts such as Ctrl+O on Linux, which the terminal sends to the shell).
                accelerator = KeyCodeCombination(KeyCode.T, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN)
                setOnAction { openTerminal(stage) }
            }
        return Menu("Terminal", null, newTerminal)
    }

    /**
     * Opens a terminal tab in [folder], by default the project folder, or the home folder if no project is open; shows
     * an error if the shell cannot be started.
     */
    internal fun openTerminal(
        stage: Stage,
        folder: Path = projectService.projectFolder.get() ?: Path.of(System.getProperty("user.home")),
    ) {
        try {
            editorArea.open(terminals.open(folder))
        } catch (e: TerminalStartException) {
            showError(stage, "The terminal cannot be started. ${e.message}")
        }
    }

    /**
     * Runs [command] in a new terminal tab named [name] in [folder] (the code intelligence's environment banner,
     * ADR 0151); shows an error if the shell cannot be started.
     */
    internal fun runInTerminal(
        stage: Stage,
        folder: Path,
        name: String,
        command: String,
    ) {
        try {
            editorArea.open(terminals.open(folder, name, command))
        } catch (e: TerminalStartException) {
            showError(stage, "The terminal cannot be started. ${e.message}")
        }
    }

    /**
     * Asks whether to stop the still running terminal tab of the given name for a new run of it; tests replace it, since a real
     * dialog blocks.
     */
    internal var confirmStop: (Window?, String) -> Boolean = { owner, name -> askToStop(owner, name) }

    private val reusedTerminals =
        ReusedTerminals(
            tabs = { editorArea.tabs },
            isTerminal = { terminals.program(it) != null },
            hasEnded = terminals::hasEnded,
            isOnRight = editorArea::isOnRight,
            close = editorArea::close,
            open = editorArea::open,
            openOnSide = editorArea::openOnSide,
            confirmStop = { name -> confirmStop(editorArea.scene?.window, name) },
        )

    /**
     * Runs [command] in a terminal tab named [name] in [folder] like [runInTerminal], reusing the tab of an earlier run
     * of that name: an ended one is replaced, a running one is replaced after the user agreed to stop it
     * ([ReusedTerminals]). Shows an error if the shell cannot be started.
     */
    internal fun runInReusedTerminal(
        stage: Stage,
        folder: Path,
        name: String,
        command: String,
    ) {
        try {
            reusedTerminals.run(name) { terminals.open(folder, name, command) }
        } catch (e: TerminalStartException) {
            showError(stage, "The terminal cannot be started. ${e.message}")
        }
    }

    /**
     * One item, "New Session (Environment)" where the project folder has an `sbxenv.yaml`, else
     * "(Claude Code)"; enabled only where that action may run. The action is chosen again when the item fires (the
     * accelerator works without the menu showing), and checked again when it is started. The whole menu is disabled
     * until the check for `sbx` has found it.
     *
     * A second item, "Management Console", opens bare `sbx` in the home folder in the tab "SBX" (ADR 0170). It needs
     * only `sbx`, not a project folder, as it mounts no folder. One such tab per window: firing the item again selects
     * it while its command runs, and replaces it by a fresh one once it has ended.
     */
    fun dockerSandboxMenu(stage: Stage): Menu {
        val item =
            MenuItem().apply {
                accelerator = KeyCodeCombination(KeyCode.B, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN)
                setOnAction { openSandbox(stage, SandboxAction.forFolder(projectService.projectFolder.get())) }
            }

        val console =
            MenuItem("Management Console").apply { setOnAction { openConsole(stage) } }

        fun updateItem() {
            console.isDisable = dockerSandbox.consoleProblem() != null
            val folder = projectService.projectFolder.get()
            val action = SandboxAction.forFolder(folder)
            item.text = "New Session (${action.title})"
            item.isDisable = dockerSandbox.problem(action, folder) != null
        }
        updateItem()
        // Fired before an accelerator checks isDisable, so Shortcut+Shift+B sees a fresh state too.
        item.setOnMenuValidation { updateItem() }
        projectService.projectFolder.subscribe { _ -> updateItem() }
        return Menu("Docker Sandbox", null, item, console).apply {
            // Also picks up an sbxenv.yaml created or deleted since the folder was opened.
            setOnShowing { updateItem() }
            isDisable = true
            dockerSandbox.sbxInstalled.thenAccept { installed ->
                Platform.runLater {
                    isDisable = !installed
                    updateItem()
                }
            }
        }
    }

    /** The open "SBX" tab of the Management Console, if any (it may have been closed since). */
    private var consoleTab: EditorTab? = null

    private fun openConsole(stage: Stage) {
        val existing = consoleTab?.takeIf { it in editorArea.tabs }
        if (existing != null && !terminals.hasEnded(existing)) {
            editorArea.select(existing)
            return
        }
        try {
            val tab = dockerSandbox.openConsole()
            // An ended command has no warning, so the old tab closes without asking; a failed start keeps it.
            existing?.let(editorArea::close)
            editorArea.open(tab)
            consoleTab = tab
        } catch (e: SandboxNotAllowedException) {
            showError(stage, "The Management Console cannot be started. ${e.message}")
        } catch (e: TerminalStartException) {
            showError(stage, "The Management Console cannot be started. ${e.message}")
        }
    }

    private fun openSandbox(
        stage: Stage,
        action: SandboxAction,
    ) {
        fun cannotStart(e: RuntimeException) = showError(stage, "${action.title} cannot be started. ${e.message}")
        try {
            editorArea.open(dockerSandbox.open(action, projectService.projectFolder.get()))
        } catch (e: SandboxNotAllowedException) {
            cannotStart(e)
        } catch (e: TerminalStartException) {
            cannotStart(e)
        }
    }
}
