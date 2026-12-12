package dev.sluide.cargo.view

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.cargo.session.CargoSession
import dev.sluide.cargo.versions.CrateVersionChecks
import dev.sluide.cargo.versions.CratesIndex
import dev.sluide.cargo.versions.IndexResponse
import dev.sluide.commandruns.ArgumentHistories
import dev.sluide.commandruns.CommandRunSession
import dev.sluide.editors.core.CodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.projecttrust.ProjectTrust
import dev.sluide.projecttrust.ProjectTrustCheck
import dev.sluide.projecttrust.TrustFinding
import dev.sluide.projecttrust.TrustedProjects
import dev.sluide.rustcommon.CARGO_TRUST_CHECK_ID
import dev.sluide.rustcommon.CargoSettings
import dev.sluide.rustcommon.CargoToolchain
import dev.sluide.settings.FontSettings
import dev.sluide.settings.SettingsStore
import dev.sluide.terminal.Terminals
import dev.sluide.terminal.settings.TerminalScrollSettings
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.TreeCell
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.util.WaitForAsyncUtils
import java.io.ByteArrayInputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/**
 * Cargo views of a two-member workspace (`app` with the bin `wsapp`, `lib` with the lib `wslib`, the recorded
 * `ws.json`) whose cargo is a fake POSIX sh script, chosen in the settings as a user would: `metadata` prints the
 * recording with its paths moved to the project, a run whose arguments hold `slow` writes its pid and sleeps, one
 * holding `fail` exits 1, every run notes its arguments and folder. Runs go through terminals with bash as the login shell.
 */
abstract class CargoFileViewUiFixture {
    @TempDir
    lateinit var project: Path

    @TempDir
    lateinit var support: Path

    internal lateinit var root: StackPane

    /** The project folder as the views and the trust see it: [project], or a link to it after [linkProject]. */
    internal val folder: Path get() = linked ?: project

    private var linked: Path? = null

    /** Makes the views reach the project through a symbolic link (as macOS's `/var` → `/private/var`). */
    internal fun linkProject() {
        linked = Files.createSymbolicLink(support.resolve("linked"), project)
    }

    /** Every background task log line of the session. */
    internal val taskLog = CopyOnWriteArrayList<String>()

    /** What the trust check finds: nothing (cargo may run) unless set before a view is opened. */
    internal var findings: List<TrustFinding> = emptyList()

    /** When set, the trust check waits for it, so that a test sees the trust being checked. */
    @Volatile internal var checkGate: CountDownLatch? = null

    /** When set, a load waits for it after it asked the trust, so that a test can change the trust meanwhile. */
    @Volatile internal var allowsGate: CountDownLatch? = null

    /** Whether the session finds the fake cargo, how often it forgot it, and how often Review… asked. */
    @Volatile internal var toolchainFound = true
    internal val forgets = AtomicInteger()

    /** How often the session asked the trust whether cargo may run: once per load it runs. */
    internal val allowsCalls = AtomicInteger()
    internal var reviews = 0

    /** What Install Rust… asked the window to run in a terminal: folder, tab name, command. */
    internal val terminalRuns = CopyOnWriteArrayList<Triple<Path, String, String>>()

    internal val projectData by lazy {
        ProjectDataStore(support.resolve("projects"), support.resolve("outside.json"), emptyList())
    }

    internal val trust by lazy {
        val check =
            object : ProjectTrustCheck {
                override val id = CARGO_TRUST_CHECK_ID
                override val name = "Cargo"

                override fun check(folder: Path): List<TrustFinding> {
                    checkGate?.await(30, TimeUnit.SECONDS)
                    return findings
                }
            }
        ProjectTrust(
            listOf(check),
            TrustedProjects(projectData),
            BackgroundTasks.forTests(),
            javafx.application.Platform::runLater,
        ).also { it.open(folder) }
    }

    private val store by lazy { SettingsStore(support.resolve("settings.properties")) }
    private val terminals by lazy {
        Terminals(
            FontSettings(store, FontSettings.systemDefaults()),
            TerminalScrollSettings(store),
            // bash with a home of its own, so the user's startup files do not interfere (as the Gradle view's tests).
            System.getenv() + mapOf("SHELL" to "/bin/bash", "HOME" to support.toString()),
        )
    }

    /** The session's background tasks; shown at once, so a test can cancel them. */
    internal val backgroundTasks by lazy { BackgroundTasks.forTests { taskLog += it } }

    /** The run-argument histories of the session's views. */
    internal val histories by lazy { ArgumentHistories(projectData, store) }

    private val runSession by lazy { CommandRunSession(terminals, backgroundTasks, histories) }

    internal val settings by lazy { CargoSettings(store).apply { apply(cargo.toString()) } }

    internal val session by lazy {
        CargoSession(
            { if (toolchainFound) CargoToolchain(cargo, mapOf("PATH" to "/usr/bin:/bin")) else null },
            { forget() },
            {
                allowsCalls.incrementAndGet()
                trust.allows(CARGO_TRUST_CHECK_ID).also { allowsGate?.await(30, TimeUnit.SECONDS) }
            },
            { trust.folder },
            { _, _ -> true },
            60.seconds,
            { listener ->
                forgetListeners += listener
                AutoCloseable { forgetListeners -= listener }
            },
        )
    }

    private val forgetListeners = CopyOnWriteArrayList<() -> Unit>()

    /** A forget of the cargo lookup, as `CargoToolchains.forget` does it: counted, and every listener hears it. */
    internal fun forget() {
        forgets.incrementAndGet()
        forgetListeners.forEach { it() }
    }

    /** The crates the window's crate version checks asked the index for, by URI; the index answers [indexAnswer]. */
    internal val indexRequests = CopyOnWriteArrayList<URI>()

    /** What the index answers a check: by default HTTP 404 (the crate is unknown). Set it before the check starts. */
    @Volatile internal var indexAnswer: (
        URI,
    ) -> IndexResponse = { IndexResponse(404, ByteArrayInputStream(ByteArray(0))) }

    /** The windows the failure alerts of the crate version checks would show in. */
    internal val alertOwners = CopyOnWriteArrayList<javafx.stage.Window?>()

    internal val crateChecks by lazy {
        CrateVersionChecks.forTests(
            backgroundTasks,
            CratesIndex { uri ->
                indexRequests += uri
                indexAnswer(uri)
            },
            showFailure = { owner, _ -> alertOwners += owner },
        )
    }

    internal val views by lazy {
        CargoViews(session, trust, runSession, settings, crateChecks).apply {
            reviewTrust = { reviews++ }
            runInTerminal = { folder, name, command -> terminalRuns += Triple(folder, name, command) }
        }
    }

    /** The window's host: it has the window's [CargoViews]. */
    internal val host =
        object : FileViewHost {
            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override val projectFolder: Path get() = folder

            @Suppress("UNCHECKED_CAST")
            override fun <T : Any> windowService(type: Class<T>): T? =
                if (type == CargoViews::class.java) views as T else null
        }

    /** A host of another window part, without [CargoViews]. */
    internal val bareHost =
        object : FileViewHost {
            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override val projectFolder: Path get() = folder

            override fun <T : Any> windowService(type: Class<T>): T? = null
        }

    private val views0 = mutableListOf<CargoFileView>()

    /** What the FX thread threw where JavaFX catches it (listeners, `runLater`): each test ends with none. */
    private val fxErrors = CopyOnWriteArrayList<Throwable>()
    private var fxHandler: Thread.UncaughtExceptionHandler? = null

    @BeforeEach
    fun catchFxErrors(robot: FxRobot) {
        robot.interact {
            val thread = Thread.currentThread()
            fxHandler = thread.uncaughtExceptionHandler
            thread.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, error -> fxErrors += error }
        }
    }

    /** The fake cargo. */
    internal val cargo: Path get() = support.resolve("bin/cargo")

    /** The file the fake cargo appends the arguments of every run to, each followed by `|`, then the folder. */
    internal val runs: Path get() = support.resolve("runs.log")

    /** The file the fake cargo appends a line to for every `cargo metadata`. */
    internal val loads: Path get() = support.resolve("loads.log")

    /** While this file exists, `cargo metadata` fails with its content on stderr. */
    internal val brokenManifest: Path get() = support.resolve("broken")

    /** The file the fake cargo writes the pid of a `slow` run to. */
    internal val slowPid: Path get() = support.resolve("slow.pid")

    internal fun startView(stage: Stage) {
        root = StackPane()
        stage.scene = Scene(root, 1000.0, 700.0)
        stage.show()
    }

    @AfterEach
    fun closeViews(robot: FxRobot) {
        robot.interact { views0.forEach(CargoFileView::dispose) }
        session.close()
        runSession.close()
        terminals.close()
        trust.close()
        robot.interact { Thread.currentThread().uncaughtExceptionHandler = fxHandler }
        assertEquals(emptyList(), fxErrors.map { it.toString() })
    }

    /** Writes the workspace's manifests and the fake cargo. */
    internal fun workspace() {
        project.resolve("Cargo.toml").writeText("[workspace]\nmembers = [\"app\", \"lib\"]\n")
        for (member in listOf("app", "lib")) {
            project.resolve("$member/Cargo.toml").apply { parent.createDirectories() }.writeText("[package]\n")
        }
        val recorded = checkNotNull(javaClass.getResource("/dev/sluide/cargo/model/ws.json")).readText()
        val metadata =
            support.resolve("metadata.json").apply {
                writeText(recorded.replace("/work", project.toRealPath().toString()))
            }
        cargo.parent.createDirectories()
        cargo.apply {
            writeText(
                """
                |#!/bin/sh
                |if [ "$1" = metadata ] && [ -e '$brokenManifest' ]; then cat '$brokenManifest' >&2; exit 101; fi
                |if [ "$1" = metadata ]; then echo load >> '$loads'; cat '$metadata'; exit 0; fi
                |printf '%s|' "$@" >> '$runs'
                |printf '%s\n' "${'$'}PWD" >> '$runs'
                |case " $* " in
                |  *" slow "*) echo ${'$'}${'$'} > '$slowPid'; exec sleep 30 ;;
                |  *" fail "*) echo failed >&2; exit 1 ;;
                |esac
                |echo "ran $*"
                """.trimMargin(),
            )
            toFile().setExecutable(true)
        }
    }

    /**
     * Opens [file] (relative to the project) in a Cargo view inside the window and gives it [viewHost]; the viewer's view,
     * or one around the test's [editor].
     */
    internal fun open(
        robot: FxRobot,
        file: String = "app/Cargo.toml",
        viewHost: FileViewHost? = host,
        editor: ((Path) -> CodeEditor)? = null,
    ): CargoFileView {
        lateinit var view: CargoFileView
        robot.interact {
            val path = folder.resolve(file)
            view = editor?.let { CargoFileView(path, it(path)) } ?: CargoFileViewer().open(path) as CargoFileView
            views0 += view
            root.children.setAll(view.node)
            view.host = viewHost
        }
        return view
    }

    /** Waits until [assertion] holds on the FX thread, up to 20 s. */
    internal fun eventually(
        robot: FxRobot,
        assertion: () -> Unit,
    ) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (true) {
            WaitForAsyncUtils.waitForFxEvents()
            var failure: Throwable? = null
            robot.interact { failure = runCatching(assertion).exceptionOrNull() }
            val error = failure ?: return
            if (System.nanoTime() > deadline) throw error
            Thread.sleep(50)
        }
    }

    /** Waits until the view's packages are loaded and shown. */
    internal fun awaitPackages(
        robot: FxRobot,
        view: CargoFileView,
    ) = eventually(robot) {
        check(
            view.packages.shownNote == null &&
                view.packages.tree.root.children
                    .isNotEmpty(),
        ) { "packages not shown: ${view.packages.shownNote}" }
    }

    /** The tree cell showing the package or target named [name]. */
    @Suppress("UNCHECKED_CAST")
    internal fun cell(
        robot: FxRobot,
        view: CargoFileView,
        name: String,
        target: Boolean = true,
    ): TreeCell<Any> =
        robot
            .from(view.packages.tree)
            .lookup(".tree-cell")
            .queryAllAs(TreeCell::class.java)
            .first {
                val item = it.item
                if (target) (item as? TreeTarget)?.target?.name == name else (item as? TreePackage)?.pkg?.name == name
            } as TreeCell<Any>

    /** A double-click on [cell], as the mouse handlers see it, after its first click selected it. */
    internal fun doubleClick(cell: TreeCell<*>) {
        cell.treeView.selectionModel.clearAndSelect(cell.index)
        val bounds = cell.localToScene(cell.boundsInLocal)
        Event.fireEvent(
            cell,
            MouseEvent(
                MouseEvent.MOUSE_CLICKED,
                bounds.minX + 2,
                bounds.minY + 2,
                bounds.minX + 2,
                bounds.minY + 2,
                MouseButton.PRIMARY,
                2,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                true,
                null,
            ),
        )
    }

    /** The link [text] of the view's note. */
    internal fun link(
        view: CargoFileView,
        text: String,
    ): Button =
        view.packages.links.children
            .map { it as Button }
            .single { it.text == text }

    /** The process of the `slow` run, once it wrote its pid. */
    internal fun slowProcess(robot: FxRobot): ProcessHandle {
        eventually(robot) { check(slowPid.toFile().length() > 0) { "no pid yet" } }
        return ProcessHandle.of(slowPid.readText().trim().toLong()).orElseThrow()
    }

    /** The lines the fake cargo wrote for its runs: arguments joined by `|`, then the folder. */
    internal fun runLines(): List<String> = if (runs.exists()) runs.readLines() else emptyList()

    internal fun loadCount(): Int = if (loads.exists()) loads.readLines().size else 0
}
