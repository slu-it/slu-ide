package dev.sluide.ide

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.barcodes.Barcodes
import dev.sluide.cargo.versions.IndexResponse
import dev.sluide.cargo.view.CargoFileViewer
import dev.sluide.cargo.view.CargoViews
import dev.sluide.codereview.Reviews
import dev.sluide.coloring.Coloring
import dev.sluide.commandruns.ArgumentHistories
import dev.sluide.commandruns.CommandRunSession
import dev.sluide.converting.Converting
import dev.sluide.converting.FormatFamily
import dev.sluide.databases.Databases
import dev.sluide.docker.Docker
import dev.sluide.docker.DockerSession
import dev.sluide.docker.settings.DockerSettings
import dev.sluide.dockersandbox.DockerSandbox
import dev.sluide.editors.area.EditorArea
import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.ExtensionFileViewer
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.SharedStatusLineChoices
import dev.sluide.editors.core.SoftWrap
import dev.sluide.editors.core.StatusLineChoices
import dev.sluide.editors.java.OutputIgnoreChecks
import dev.sluide.editors.jsonyaml.JsonYamlContribution
import dev.sluide.editors.jsonyaml.schema.JsonSchemas
import dev.sluide.editors.jsonyaml.schema.SchemaCopies
import dev.sluide.editors.jsonyaml.schema.testJsonSchemas
import dev.sluide.editors.preview.LivePreview
import dev.sluide.editors.preview.SplitPreviewViewer
import dev.sluide.encryptedfiles.EncryptedFiles
import dev.sluide.encryptedfiles.settings.EncryptedFilesSettings
import dev.sluide.encryptedfiles.ui.EncryptedFileViewer
import dev.sluide.fileexplorer.ExplorerClipboard
import dev.sluide.fileexplorer.ExplorerSettings
import dev.sluide.fileexplorer.FileExplorerView
import dev.sluide.filewatcher.FileWatcher
import dev.sluide.games.blockbreaker.BlockBreaker
import dev.sluide.games.common.GameZoomPreferences
import dev.sluide.games.doubles.Doubles
import dev.sluide.games.minesweeper.Minesweeper
import dev.sluide.games.minigolf.MiniGolf
import dev.sluide.games.orbitguard.OrbitGuard
import dev.sluide.games.pipepuzzle.PipePuzzle
import dev.sluide.games.solitaire.Solitaire
import dev.sluide.games.sudoku.Sudoku
import dev.sluide.games.wordguess.WordGuess
import dev.sluide.git.GitStatusService
import dev.sluide.git.GitTrustCheck
import dev.sluide.git.RemoteSourceCache
import dev.sluide.git.cli.GitCli
import dev.sluide.gitlog.GitLogView
import dev.sluide.gradle.GradleSession
import dev.sluide.httpclient.HttpClientSession
import dev.sluide.httpclient.send.SavedPassphrases
import dev.sluide.ide.codeintelligence.CodeIntelligenceWiring
import dev.sluide.ide.find.FindInFilesWiring
import dev.sluide.ide.jshell.JShellWiring
import dev.sluide.javacommon.JavaProjectSettings
import dev.sluide.javacommon.Jdk
import dev.sluide.jshell.AgentProcess
import dev.sluide.jshell.JShellFileViewer
import dev.sluide.jshell.JShellSession
import dev.sluide.jshell.SessionEvent
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.librarycode.LibraryCodeSettings
import dev.sluide.mcp.ThoreauMcp
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.projects.ProjectPicker
import dev.sluide.projects.RecentProjects
import dev.sluide.projecttrust.ProjectTrust
import dev.sluide.projecttrust.ProjectTrustCheck
import dev.sluide.projecttrust.TrustedProjects
import dev.sluide.pythontests.PythonTestLauncher
import dev.sluide.pythontests.PythonTests
import dev.sluide.resourcemonitor.ResourceMonitor
import dev.sluide.rustcommon.CargoSettings
import dev.sluide.rusttests.RustTestLauncher
import dev.sluide.rusttests.RustTests
import dev.sluide.scratches.ScratchFiles
import dev.sluide.secrets.Secrets
import dev.sluide.settings.FontSettings
import dev.sluide.settings.ProjectSettings
import dev.sluide.settings.ProjectSettingsOpeners
import dev.sluide.settings.ProjectSettingsPage
import dev.sluide.settings.SettingsStore
import dev.sluide.speech.ReadAloud
import dev.sluide.terminal.Terminals
import dev.sluide.terminal.settings.TerminalScrollSettings
import dev.sluide.testruns.TestRuns
import dev.sluide.todos.TodoPanel
import dev.sluide.todos.Todos
import dev.sluide.translation.Translate
import javafx.application.Platform
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.Menu
import javafx.scene.control.MenuBar
import javafx.scene.control.MenuItem
import javafx.scene.control.SplitPane
import javafx.scene.control.TableCell
import javafx.scene.control.TreeCell
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.layout.HBox
import javafx.stage.Stage
import javafx.stage.Window
import javafx.stage.WindowEvent
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.testfx.api.FxRobot
import org.testfx.util.WaitForAsyncUtils
import java.io.ByteArrayInputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.name
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

/** The real main window, shared by the `MainWindow*UiTest` classes. Needs a display, see the `uiTest` Gradle task. */
abstract class MainWindowUiFixture {
    @TempDir
    lateinit var project: Path

    @TempDir
    lateinit var otherProject: Path

    @TempDir
    lateinit var settingsDir: Path

    /** The home folder of the Docker sandboxes and JShell's installed JDKs; `project` and `otherProject` are not in it. */
    @TempDir
    lateinit var home: Path

    internal val projectService = ProjectService()

    /** Its recorder is never started; a test that opens its window stops it. */
    internal val resourceMonitor = ResourceMonitor()
    internal lateinit var stage: Stage
    internal lateinit var fileExplorer: FileExplorerView
    internal lateinit var editorArea: EditorArea
    internal lateinit var mainWindow: MainWindow
    internal lateinit var fontSettings: FontSettings
    internal val watcher = FileWatcher(Platform::runLater, 50.milliseconds)
    internal lateinit var terminals: Terminals

    /** The environment of the terminals' and sandboxes' shells; tests may change it. */
    internal val shellEnvironment = System.getenv().toMutableMap()

    /** The folders the window asked to open in other windows. */
    internal val openedElsewhere = mutableListOf<Path>()

    /** The files that count as open in other windows ([ProjectWindows.isOpenElsewhere]). */
    internal val openInOtherWindows = mutableSetOf<Path>()

    /** The shared scratch files, in the test's home folder, never in `~/.sluide`; created when a folder opens. */
    internal val scratchFiles by lazy { ScratchFiles(home.resolve(".sluide/scratches")) }

    /** The cache of remote repositories, in the test's home folder, never in `~/.sluide`; nothing fetches in these tests. */
    internal val remoteSourceCache by lazy { RemoteSourceCache(git, home.resolve(".sluide/cache/git")) }

    /** The remembered projects, kept in the test's settings folder, never in `~/.sluide`. */
    internal val projectData by lazy {
        ProjectDataStore(settingsDir.resolve("projects"), settingsDir.resolve("shared.json"), emptyList())
    }
    internal val recentProjects by lazy { RecentProjects(projectData) }

    /** Saved passphrases in the test's shared data; creating `Secrets` does not touch the secret store. */
    internal val savedPassphrases by lazy { SavedPassphrases(projectData, Secrets()) }

    /** The run-argument histories, a singleton bean in the application, in the test's project data. */
    internal val argumentHistories by lazy {
        ArgumentHistories(projectData, SettingsStore(settingsDir.resolve("settings.properties")))
    }

    /** The explorer's settings, a singleton bean in the application, in the test's settings folder. */
    internal val explorerSettings by lazy {
        ExplorerSettings(
            SettingsStore(settingsDir.resolve("settings.properties")),
        )
    }
    internal val projectWindows by lazy {
        object : ProjectWindows(DefaultListableBeanFactory(), ProjectPicker(recentProjects)) {
            override fun open(folder: Path) {
                openedElsewhere.add(folder)
            }

            override fun isOpenElsewhere(
                path: Path,
                window: MainWindow,
            ) = path in openInOtherWindows
        }
    }

    // Without the user's global git configuration, which could ignore other files, and without inherited `GIT_*`
    // variables (a build run by `git rebase -x` inherits `GIT_DIR`, which would point at the slu-ide repository).
    internal val gitEnvironment =
        System.getenv().filterKeys { !it.startsWith("GIT_") } +
            mapOf("GIT_CONFIG_GLOBAL" to "/dev/null", "GIT_CONFIG_NOSYSTEM" to "1")
    internal val git = GitCli("git", gitEnvironment)

    /** Git's trust check, a singleton bean in the application: the trust runs it, the status reads its inputs. */
    private val gitTrustCheck by lazy { GitTrustCheck(git) }

    /** More trust checks than git's, for a test of what a check turns off; none by default. */
    protected open val extraTrustChecks: List<ProjectTrustCheck> get() = emptyList()

    /** The folder's trust, running git's check; decisions are kept in the test's settings folder. */
    internal val projectTrust by lazy {
        ProjectTrust(
            listOf(gitTrustCheck) + extraTrustChecks,
            TrustedProjects(projectData),
            BackgroundTasks.forTests(),
        )
    }
    internal val gitStatus by lazy {
        GitStatusService(git, watcher, projectTrust, BackgroundTasks.forTests(), gitTrustCheck)
    }

    @AfterEach
    fun close() {
        Platform.runLater { otherStages.forEach { it.hide() } }
        WaitForAsyncUtils.waitForFxEvents()
        Platform.runLater { thoreauMcps.forEach(ThoreauMcp::close) }
        terminals.close()
        gitStatus.close()
        projectTrust.close()
        gitLogViews.forEach(GitLogView::close)
        Platform.runLater { reviewWindows.forEach(Reviews::closeAll) }
        watcher.close()
        httpSessions.forEach(HttpClientSession::close)
        gradleSessions.forEach(GradleSession::close)
        // On the FX thread: a run still going ends its process and its background task row.
        Platform.runLater { testRunsOfWindows.forEach(TestRuns::close) }
        cargoViews.forEach { it.session.close() }
        cargoViews.forEach { it.crateChecks.close() }
        commandRunSessions.forEach(CommandRunSession::close)
        backgroundTasks.forEach(BackgroundTasks::close)
        todoPanels.forEach(TodoPanel::close)
        convertings.forEach(Converting::close)
        readAlouds.forEach(ReadAloud::close)
        translates.forEach(Translate::close)
        dockerSessions.forEach(DockerSession::close)
        Platform.runLater { findInFilesWirings.forEach(FindInFilesWiring::close) }
        // on the FX thread: closing the editors' code intelligence hides a completion popup still open
        WaitForAsyncUtils.asyncFx { codeIntelligences.forEach(CodeIntelligenceWiring::close) }.get()
        jshellWirings.forEach(JShellWiring::close)
    }

    /** The code intelligence of the windows a test created, without language specs; closed after it. */
    internal val codeIntelligences = mutableListOf<CodeIntelligenceWiring>()

    /** The window's JSON and YAML contributions, as they were built. */
    internal val jsonYamls = mutableListOf<JsonYamlContribution>()

    /** The JSON schemas of the window, in a temp cache; a test overrides it to fake the download. */
    internal open val jsonSchemas: JsonSchemas by lazy {
        testJsonSchemas(SchemaStore(settingsDir.resolve("schemas")), SchemaCopies(settingsDir.resolve("schema-copies")))
    }

    /** The project's JDK setting the windows' JShell wirings listen to; it writes into the test's project data. */
    internal val javaProjectSettings by lazy { JavaProjectSettings(projectData) }

    /** Starts the JShell sessions of the windows; it throws unless a test replaces it with fake agents (no JVM starts). */
    internal var jshellStartSession: (Jdk, (SessionEvent) -> Unit) -> JShellSession = { _, _ ->
        error("this test starts no JShell")
    }

    /** How many JShell sessions the windows started through [startJShellOn]. */
    internal val jshellSessionsStarted = AtomicInteger()

    /** Starts the windows' JShell sessions on the fake [agent] it gives at each start, counting them; no JVM starts. */
    internal fun startJShellOn(agent: () -> AgentProcess) {
        jshellStartSession = { jdk, onEvent ->
            jshellSessionsStarted.incrementAndGet()
            JShellSession.start(jdk, onEvent, { agent() })
        }
    }

    /** A folder the JDK readers take for a JDK 25, with the module list of its `release` file if given. */
    internal fun fakeJdk(
        home: Path,
        modules: String? = null,
    ): Path {
        Files.createDirectories(home.resolve("bin")).resolve("java").writeText("")
        home.resolve("release").writeText("JAVA_VERSION=\"25.0.5\"\n" + (modules?.let { "MODULES=\"$it\"\n" } ?: ""))
        return home
    }

    /** Opens the project with a fake JDK 25 in it as its JDK setting, which the JShell views accept. */
    internal fun openProjectWithJdk(robot: FxRobot) {
        val jdk = fakeJdk(project.resolve("jdk"))
        robot.interact {
            projectService.open(project)
            javaProjectSettings.setJdk(project, jdk)
        }
    }

    /** The JShell wirings of the windows a test created; closed after it. */
    internal val jshellWirings = mutableListOf<JShellWiring>()

    /** The Find in Files of the windows a test created; closed after it. */
    internal val findInFilesWirings = mutableListOf<FindInFilesWiring>()

    /** The git log views of the windows a test created, the main window's first; closed after it. */
    internal val gitLogViews = mutableListOf<GitLogView>()
    internal val reviewWindows = mutableListOf<Reviews>()

    /** The project settings pages the windows get; a test sets them before it starts the window. */
    internal var projectSettingsPages: List<ProjectSettingsPage> = emptyList()
    internal val projectSettingsWindows = mutableListOf<ProjectSettings>()
    internal val projectSettingsOpeners = ProjectSettingsOpeners()
    internal val outputIgnoreChecks = OutputIgnoreChecks()
    internal val projectSettings get() = projectSettingsWindows.first()
    internal val reviews get() = reviewWindows.first()

    /** What the windows' reviews read; the main window's `Reviews` read it through this. */
    internal val reviewSource = RecordingReviewSource()
    internal val gitLogView get() = gitLogViews.first()

    /** The HTTP client sessions of the windows a test created; closed after it. */
    internal val httpSessions = mutableListOf<HttpClientSession>()

    /** The Gradle sessions of the windows a test created, the main window's first; closed after it. */
    internal val gradleSessions = mutableListOf<GradleSession>()

    /** The test runs of the windows a test created, the main window's first; closed after it. */
    internal val testRunsOfWindows = mutableListOf<TestRuns>()

    /** The Rust test launchers of the windows a test created, the main window's first. */
    internal val launchersOfWindows = mutableListOf<RustTestLauncher>()

    /** The Rust tests of the windows a test created, the main window's first. */
    internal val rustTestsOfWindows = mutableListOf<RustTests>()

    /** The Python test launchers of the windows a test created, the main window's first. */
    internal val pythonLaunchersOfWindows = mutableListOf<PythonTestLauncher>()

    /** The Python tests of the windows a test created, the main window's first. */
    internal val pythonTestsOfWindows = mutableListOf<PythonTests>()

    /** The Cargo view services of the windows a test created, the main window's first; their sessions are closed. */
    internal val cargoViews = mutableListOf<CargoViews>()

    /** The crates the windows' crate version checks asked the index for, by URI. */
    internal val crateIndexRequests = CopyOnWriteArrayList<URI>()

    /** What the crates.io index answers a check: by default HTTP 404. A test sets it before the check starts. */
    @Volatile internal var crateIndexAnswer: (
        URI,
    ) -> IndexResponse = { IndexResponse(404, ByteArrayInputStream(ByteArray(0))) }

    /** The chosen cargo of all windows, as the app's singleton; a test may choose a fake one. */
    internal val cargoSettings by lazy { CargoSettings(SettingsStore(settingsDir.resolve("settings.properties"))) }

    /** The command run sessions of the windows a test created; closed after it. */
    internal val commandRunSessions = mutableListOf<CommandRunSession>()

    /** The background tasks of the windows a test created, the main window's first; closed after it. */
    internal val backgroundTasks = mutableListOf<BackgroundTasks>()

    /** The TODO panels of the windows a test created, the main window's first; closed after it. */
    internal val todoPanels = mutableListOf<TodoPanel>()

    /** The Coloring tools of the windows created by [mainWindow]. */
    internal val colorings = mutableListOf<Coloring>()

    /** The format families of the Converting tools [mainWindow] creates; set before [startView]. */
    internal var convertingFamilies: List<FormatFamily<*>> = emptyList()

    /** The Converting tools of the windows created by [mainWindow]; closed after the test. */
    internal val convertings = mutableListOf<Converting>()

    /** The Barcodes tools of the windows created by [mainWindow]. */
    internal val barcodes = mutableListOf<Barcodes>()

    /** The Read Aloud tools of the windows created by [mainWindow]; closed after the test. */
    internal val readAlouds = mutableListOf<ReadAloud>()

    /** The Translate tools of the windows created by [mainWindow]; closed after the test. */
    internal val translates = mutableListOf<Translate>()

    /** The Docker sessions of the windows created by [mainWindow]; closed after the test. */
    internal val dockerSessions = mutableListOf<DockerSession>()

    /** The Docker tools of the windows created by [mainWindow]. */
    internal val dockers = mutableListOf<Docker>()

    /** The Databases tools of the windows created by [mainWindow]. */
    internal val databases = mutableListOf<Databases>()

    /** The Minesweeper games of the windows created by [mainWindow]. */
    internal val minesweepers = mutableListOf<Minesweeper>()

    /** The Word Guess games of the windows created by [mainWindow]. */
    internal val wordGuesses = mutableListOf<WordGuess>()

    /** The Doubles games of the windows created by [mainWindow]. */
    internal val doublesGames = mutableListOf<Doubles>()

    /** The Sudoku games of the windows created by [mainWindow]. */
    internal val sudokuGames = mutableListOf<Sudoku>()

    /** The Solitaire games of the windows created by [mainWindow]. */
    internal val solitaireGames = mutableListOf<Solitaire>()

    /** The Orbit Guard games of the windows created by [mainWindow]. */
    internal val orbitGuardGames = mutableListOf<OrbitGuard>()

    /** The Block Breaker games of the windows created by [mainWindow]. */
    internal val blockBreakerGames = mutableListOf<BlockBreaker>()

    /** The Mini Golf games of the windows created by [mainWindow]. */
    internal val miniGolfGames = mutableListOf<MiniGolf>()

    /** The Pipe Puzzle games of the windows created by [mainWindow]. */
    internal val pipePuzzleGames = mutableListOf<PipePuzzle>()

    /**
     * The Docker settings of the windows: an executable that does not exist, so that a Docker tab shows its note and
     * never reaches an engine of the machine.
     */
    internal val dockerSettings by lazy {
        val store = SettingsStore(settingsDir.resolve("docker.properties"))
        store.update(mapOf("docker.executable" to settingsDir.resolve("no-docker").toString()))
        DockerSettings(store)
    }

    /** The application-wide TODO store, in the test's project data and shared data file. */
    internal val todos by lazy { Todos(projectData) }

    /** The games' zoom levels, one for all windows and games as in the application. */
    internal val gameZoom by lazy { GameZoomPreferences(projectData) }

    /** The editors' soft wrap switch, one for all windows as in the application. */
    internal val softWrap by lazy { SoftWrap(projectData) }

    /** The status lines' hidden metrics, one for all windows as in the application. */
    internal val statusLineChoices: StatusLineChoices by lazy { SharedStatusLineChoices(projectData) }

    /** The previews' live switch, one for all windows as in the application. */
    internal val livePreview by lazy { LivePreview(projectData) }
    internal val todoPanel get() = todoPanels.first()

    internal fun startView(stage: Stage) {
        this.stage = stage
        fontSettings =
            FontSettings(SettingsStore(settingsDir.resolve("settings.properties")), FontSettings.systemDefaults())
        terminals =
            Terminals(
                fontSettings,
                TerminalScrollSettings(SettingsStore(settingsDir.resolve("settings.properties"))),
                shellEnvironment,
            )
        fileExplorer =
            FileExplorerView(
                watcher,
                fontSettings,
                ExplorerClipboard(),
                explorerSettings,
                LibraryCodeSettings(SettingsStore(settingsDir.resolve("settings.properties"))),
            )
        editorArea = editorArea()
        mainWindow = mainWindow(projectService, fileExplorer, editorArea, CompletableFuture.completedFuture(true))
        mainWindow.show(stage)
    }

    /** The sandboxes and Thoreau MCP servers of the windows made. */
    internal val dockerSandboxes = mutableListOf<DockerSandbox>()
    internal val thoreauMcps = mutableListOf<ThoreauMcp>()

    /** The registry of the encrypted files' tabs, shared by the window and the viewer of `.sluenc` files. */
    internal val encryptedFiles = EncryptedFiles()

    internal val fileViewers: FileViewers by lazy {
        val fallback = DefaultTextFileViewer()
        val settings = EncryptedFilesSettings(SettingsStore(settingsDir.resolve("settings.properties")))
        lateinit var all: FileViewers
        // The viewer takes the viewers lazily, as it is one of them.
        val provider =
            object : ObjectProvider<FileViewers> {
                override fun getObject(vararg args: Any?) = all

                override fun getObject() = all

                override fun getIfAvailable() = all

                override fun getIfUnique() = all
            }
        val encrypted = EncryptedFileViewer(encryptedFiles, settings, provider)
        all =
            FileViewers(
                // SplitPreviewViewer: a preview (`.prv`) for the tests of opens that show the source only.
                listOf(
                    fallback,
                    BinaryFileViewer(),
                    encrypted,
                    JShellFileViewer(),
                    CargoFileViewer(),
                    SplitPreviewViewer(),
                ),
                fallback,
            )
        all
    }

    /**
     * Writes an executable `cargo` into the test's home and chooses it in the settings, as `cargo.path`; its [script]
     * is the shell code run for every call (arguments in `$1`...). Returns the file; rewriting it changes what the
     * next call does.
     */
    internal fun standInCargo(script: String): Path =
        home.resolve("bin/cargo").also { cargo ->
            cargo.parent.createDirectories()
            cargo.writeText("#!/bin/sh\n$script\n")
            cargo.toFile().setExecutable(true)
            cargoSettings.apply(cargo.toString())
        }

    internal fun editorArea(): EditorArea = EditorArea(fileViewers, watcher, fontSettings)

    /** Windows shown by a test besides the main one; closed after it. */
    internal val otherStages = mutableListOf<Stage>()

    /** The Docker Sandbox menu of another window, with a folder below the home folder open, told by [sbxInstalled]. */
    internal fun otherWindowSandboxMenu(
        robot: FxRobot,
        sbxInstalled: CompletableFuture<Boolean>,
    ): Menu {
        lateinit var menu: Menu
        robot.interact {
            val stage = Stage().also { otherStages += it }
            val projectService = ProjectService()
            mainWindow(
                projectService,
                FileExplorerView(
                    watcher,
                    fontSettings,
                    ExplorerClipboard(),
                    explorerSettings,
                    LibraryCodeSettings(SettingsStore(settingsDir.resolve("settings.properties"))),
                ),
                editorArea(),
                sbxInstalled,
            ).show(stage)
            projectService.open(home.resolve("work/project").createDirectories())
            menu =
                robot
                    .from(stage.scene.root)
                    .lookup(".menu-bar")
                    .queryAs(MenuBar::class.java)
                    .menus
                    .single { it.text == "Docker Sandbox" }
        }
        return menu
    }

    internal fun splitPaneOf(node: Node): SplitPane =
        generateSequence(node.parent) { it.parent }.filterIsInstance<SplitPane>().first()

    /** The change markers in the gutter of the shown editor by line number; lines without a marker are left out. */
    internal fun shownMarkers(robot: FxRobot): Map<Int, String> {
        WaitForAsyncUtils.waitForFxEvents()
        return robot
            .lookup(".editor-content .code-editor .gutter")
            .queryAllAs(HBox::class.java)
            .mapNotNull { row ->
                val line = (row.children[0] as Label).text.trim().toInt()
                row.children[1]
                    .styleClass
                    .singleOrNull { it != "change-marker" }
                    ?.let { line to it }
            }.toMap()
    }

    internal fun runGit(vararg arguments: String): String {
        val process =
            ProcessBuilder(listOf("git") + arguments)
                .directory(project.toFile())
                .redirectErrorStream(true)
                .apply {
                    environment().clear()
                    environment().putAll(gitEnvironment)
                }.start()
        val output = process.inputStream.readAllBytes().decodeToString()
        assertEquals(0, process.waitFor(), "git ${arguments.joinToString(" ")}: $output")
        return output.trim()
    }

    /** The style class colouring [name] in the explorer, if any, then those of the bubbles after it, in order. */
    internal fun markersOf(
        robot: FxRobot,
        name: String,
    ): List<String> {
        val graphic =
            robot
                .lookup(".tree-cell")
                .queryAllAs(TreeCell::class.java)
                .first { it.text == name }
                .graphic
        val nameColour = graphic.lookup(".label").styleClass.filter { it.startsWith("file-name-") }
        val bubbles =
            graphic
                .lookupAll(".file-marker")
                .filter { it.parent.isVisible }
                .sortedBy { it.localToScene(0.0, 0.0).x }
                .map { node -> node.styleClass.single { it != "file-marker" } }
        return nameColour + bubbles
    }

    /** The subjects in the git log's Subject cells that show a commit, top to bottom. */
    internal fun shownSubjects(robot: FxRobot): List<String> =
        robot
            .lookup(".git-graph-cell")
            .queryAllAs(TableCell::class.java)
            .filter { !it.isEmpty && it.tableRow?.isVisible == true }
            .sortedBy { it.index }
            .map { it.text }

    /** Repeats [assertion] on the FX thread until it passes or [seconds] are over. */
    internal fun eventually(
        robot: FxRobot,
        seconds: Long = 20,
        assertion: () -> Unit,
    ) {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (true) {
            WaitForAsyncUtils.waitForFxEvents()
            var failure: Throwable? = null
            robot.interact { failure = runCatching(assertion).exceptionOrNull() }
            val error = failure ?: return
            if (System.nanoTime() > deadline) throw error
            Thread.sleep(50)
        }
    }

    internal fun fileMenuItem(
        robot: FxRobot,
        text: String,
    ): MenuItem = menu(robot, "File").items.single { it.text == text }

    /** The code area of the selected file tab. */
    internal fun shownArea(robot: FxRobot): CodeArea =
        robot.lookup(".editor-content .code-area").queryAs(CodeArea::class.java)

    /** Moves the tab whose title starts with [title] to the right side with its context menu, as a user does. */
    internal fun moveToRight(
        robot: FxRobot,
        title: String,
    ) {
        val header =
            robot
                .lookup(".editor-tab")
                .queryAll<Node>()
                .first { node -> node.lookupAll(".label").any { (it as Label).text.startsWith(title) } }
        robot.interact {
            val bounds = header.localToScreen(header.boundsInLocal)
            Event.fireEvent(
                header,
                ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    header.boundsInLocal.centerX,
                    header.boundsInLocal.centerY,
                    bounds.centerX,
                    bounds.centerY,
                    false,
                    null,
                ),
            )
            val menu = Window.getWindows().filterIsInstance<ContextMenu>().first { it.isShowing }
            menu.items.single { it.text == "Move to Right Side" }.fire()
            menu.hide()
        }
    }

    /**
     * Presses Shortcut+S, with Alt if [alt], on [target] as the keyboard would: unless [target] consumes the key, it
     * reaches the scene's accelerators.
     */
    internal fun pressShortcutS(
        target: Node,
        alt: Boolean = false,
    ) = pressShortcut(target, KeyCode.S, alt)

    /** Presses Shortcut+[code], with Alt if [alt], on [target] as [pressShortcutS] does. */
    internal fun pressShortcut(
        target: Node,
        code: KeyCode,
        alt: Boolean = false,
    ) {
        val mac = System.getProperty("os.name").startsWith("Mac")
        Event.fireEvent(target, KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, !mac, alt, mac))
    }

    /** Asks to close the window like its close button does; closes it unless a handler consumes the request. */
    internal fun requestClose() {
        val event = WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)
        Event.fireEvent(stage, event)
        if (!event.isConsumed) stage.hide()
    }

    internal fun sandboxItems(robot: FxRobot) = menu(robot, "Docker Sandbox").items.toList()

    internal fun menu(
        robot: FxRobot,
        text: String,
    ): Menu =
        robot
            .lookup(".menu-bar")
            .queryAs(MenuBar::class.java)
            .menus
            .single { it.text == text }

    internal fun tabTitles(robot: FxRobot): List<String> =
        robot.lookup(".editor-tab .label").queryAllAs(Label::class.java).map { it.text }
}

// How far the explorer's width may be off its start width: the divider position is a fraction, rounded to pixels.
internal const val DIVIDER_SLACK = 2.0

/** Shows `.bin` files, which no diff shows as text. */
private class BinaryFileViewer : ExtensionFileViewer {
    override val fileExtensions = setOf("bin")

    override fun canOpen(file: Path) = file.toString().endsWith(".bin")

    override fun open(file: Path): FileView = error("not opened in tests")
}
