package dev.sluide.editors.rust

import com.google.gson.JsonObject
import dev.sluide.languageservers.DocumentGate
import dev.sluide.languageservers.EnvironmentProblem
import dev.sluide.languageservers.LanguageServerSpec
import dev.sluide.languageservers.ProblemAction
import dev.sluide.languageservers.ServerCommand
import dev.sluide.languageservers.SessionAccess
import dev.sluide.languageservers.SessionExtension
import dev.sluide.languageservers.WorkspaceFolderMode
import dev.sluide.languageservers.WorkspaceStatus
import dev.sluide.rustcommon.CARGO_TRUST_CHECK_ID
import dev.sluide.rustcommon.CargoCoverage
import dev.sluide.rustcommon.CargoRoots
import dev.sluide.rustcommon.CargoSettings
import dev.sluide.rustcommon.CargoToolchain
import dev.sluide.rustcommon.CargoToolchains
import javafx.application.Platform
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.ConfigurationItem
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

private val log = System.getLogger(RustAnalyzerSpec::class.java.name)

/**
 * Rust through rust-analyzer (ADR 0215), one per window, as it runs with the window's cargo ([CargoToolchains]): in
 * folders mode with an empty working folder, each covered Cargo workspace a workspace folder of its own as its files
 * open, Rust files outside one not served; it starts only once the cargo trust check allows it (build scripts and proc
 * macros run on load). Its status ([RustSession]) shows on the status line, a missing cargo as a notice.
 */
@Component
@Scope("window")
class RustAnalyzerSpec internal constructor(
    override val installer: RustAnalyzerInstaller,
    private val settings: RustSettings,
    private val cargoSettings: CargoSettings,
    private val findToolchain: () -> CargoToolchain?,
    private val forgetToolchain: () -> Unit,
    private val cacheRoot: Path,
    private val dispatch: (Runnable) -> Unit,
) : LanguageServerSpec {
    @Autowired
    constructor(
        installer: RustAnalyzerInstaller,
        settings: RustSettings,
        cargoSettings: CargoSettings,
        toolchains: CargoToolchains,
    ) : this(
        installer,
        settings,
        cargoSettings,
        toolchains::find,
        toolchains::forget,
        DEFAULT_CACHE_ROOT,
        Platform::runLater,
    )

    override val id = "rust-analyzer"

    override val name = "rust-analyzer"

    override fun matches(file: Path): Boolean =
        file.fileName
            ?.toString()
            .orEmpty()
            .endsWith(".rs", ignoreCase = true)

    override fun languageId(file: Path) = "rust"

    override val runsProjectCode = true

    override val trustCheckIds: List<String> = listOf(CARGO_TRUST_CHECK_ID)

    override val workspaceFolderMode = WorkspaceFolderMode.ROOTS_ONLY

    override val gatesDocuments = true

    /** The cargo lookup of the latest start; null before the first. */
    @Volatile
    private var lookup: Lookup? = null

    /** Only whether rust-analyzer is available: the command of a start is [command] of its window folder. */
    override fun command(): ServerCommand? = installer.command()

    /**
     * rust-analyzer with the environment of the window's cargo, in an empty folder of the window (in folders mode it
     * loads the Cargo project of its working folder). Without cargo it starts all the same, with Thoreau's own
     * environment (and `RUSTUP_AUTO_INSTALL=0`): it then reports the failed load, and [environmentProblem] shows the
     * notice, which the editor shows only while the server runs. Looks for cargo, which blocks: off the FX thread, at each start.
     */
    override fun command(projectFolder: Path): ServerCommand? {
        val base = command() ?: return null
        val toolchain = findToolchain()
        lookup = Lookup(toolchain)
        val folder = workingFolder(projectFolder) ?: return null
        // Never install the toolchain a rust-toolchain.toml names, also with a cargo of Thoreau's own PATH.
        val environment = base.environment + toolchain?.environment.orEmpty() + (RUSTUP_AUTO_INSTALL to "0")
        return base.copy(environment = environment, workingDirectory = folder)
    }

    /**
     * `~/.sluide/cache/rust-analyzer/<hash of the window folder>`, created below the [StopperCrate]; null if either
     * cannot be.
     */
    private fun workingFolder(projectFolder: Path): Path? {
        val absolute = projectFolder.toAbsolutePath().normalize().toString()
        val hash =
            MessageDigest
                .getInstance("SHA-256")
                .digest(absolute.toByteArray(StandardCharsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(HASH_DIGITS)
        return try {
            // Without it, a Cargo.toml above the working folder would load without a trust question.
            StopperCrate.write(cacheRoot)
            Files.createDirectories(cacheRoot.resolve(hash))
        } catch (e: IOException) {
            log.log(System.Logger.Level.WARNING, "rust-analyzer's working folder for $projectFolder: $e")
            null
        }
    }

    /** rust-analyzer reads its settings only here at the start: it pulls no configuration then. */
    override fun initializationOptions(root: Path): Any = rustAnalyzerOptions(settings.checkCommand)

    /** The same settings: rust-analyzer pulls them (its `rust-analyzer` section) after each configuration change. */
    override fun configuration(item: ConfigurationItem): Any = rustAnalyzerOptions(settings.checkCommand)

    /** rust-analyzer sends its status ([RustSession]) only to a client that declares it. */
    override fun adjustCapabilities(capabilities: ClientCapabilities) {
        val experimental = capabilities.experimental as? JsonObject ?: JsonObject()
        experimental.addProperty("serverStatusNotification", true)
        capabilities.experimental = experimental
    }

    /**
     * The Cargo workspace of [file] (the package's root, or the workspace above it that does not exclude it), if the
     * cargo trust check covers it ([CargoCoverage]); null for a file outside any package. A few small reads.
     */
    override fun workspaceFolder(
        file: Path,
        projectFolder: Path,
    ): Path? {
        val packageRoot = CargoRoots.packageRoot(file, projectFolder) ?: return null
        val root = CargoRoots.workspaceRoot(packageRoot, projectFolder)
        return root.takeIf { CargoCoverage.covers(it, projectFolder) }
    }

    /**
     * Served only below a covered Cargo root: rust-analyzer knows nothing of a file outside its workspaces, and a root
     * the trust check did not see must not be loaded. The session asks only for Rust files ([matches]).
     */
    override fun gate(
        file: Path,
        projectFolder: Path,
    ): DocumentGate = if (workspaceFolder(file, projectFolder) != null) DocumentGate.SERVED else NOT_SERVED

    /** rust-analyzer watches the manifests itself; only where a manifest appears or goes can a file's root move. */
    override fun affectsWorkspaceFolders(change: Path): Boolean = change.fileName?.toString() == CARGO_TOML

    /**
     * `Cargo <name>` ([cargoName]); ` · loading…` while rust-analyzer loads, and once it is done ` · ⚠` with its
     * message in the tooltip if it warns or failed (while it loads, its health may still be an earlier load's). The
     * status is the server's, one for all its workspaces, so every folder's line shows it. A small read, for the FX
     * thread.
     */
    override fun workspaceStatus(
        folder: Path?,
        projectFolder: Path,
    ): WorkspaceStatus? {
        if (folder == null) return null
        val status = session?.status
        val loading = if (status != null && !status.quiescent) " · loading…" else ""
        val problem = status?.takeIf { it.quiescent && it.health != RustHealth.OK }
        val mark = if (problem != null) " · ⚠" else ""
        val tooltip = listOfNotNull(folder.toString(), problem?.message?.let(::tooltipMessage)).joinToString("\n")
        return WorkspaceStatus("Cargo ${cargoName(folder)}$loading$mark", folder, tooltip)
    }

    /**
     * "Rust toolchain not found" once a start looked for cargo and found none (the editor asks while the server runs,
     * so after the start's lookup, and only for served files, which the [gate] keeps to Cargo projects), with Install
     * Rust in a terminal and Retry (looks again and restarts). Reads only that lookup: for the FX thread.
     */
    override fun environmentProblem(
        file: Path,
        projectFolder: Path,
    ): EnvironmentProblem? {
        val found = lookup ?: return null
        if (found.toolchain != null) return null
        return EnvironmentProblem(
            projectFolder,
            "Rust toolchain not found",
            listOf(
                ProblemAction.Terminal("Install Rust…", "Install Rust", RUSTUP_INSTALL),
                ProblemAction.Callback("Retry") {
                    forgetToolchain()
                    session?.restart()
                },
            ),
        )
    }

    override fun sessionExtension(
        projectFolder: Path,
        access: SessionAccess,
    ): SessionExtension =
        RustSession(access, settings, cargoSettings, dispatch) { closed ->
            if (session === closed) session = null
        }.also { session = it }

    /** The window's Rust session while one is open. */
    @Volatile
    internal var session: RustSession? = null
        private set

    /** A cargo lookup's result, [toolchain] null for none found. */
    private class Lookup(
        val toolchain: CargoToolchain?,
    )

    internal companion object {
        /** The most of a server message the tooltip shows. */
        private const val MAX_MESSAGE = 500

        /** A Markdown link in a server message, its text in group 1 (backticks dropped). */
        private val LINK = Regex("""\[`?([^\[\]`]+)`?]\([^()\s]*\)""")

        /** [message] for the tooltip: links as their text, at most [MAX_MESSAGE] characters, then an ellipsis. */
        fun tooltipMessage(message: String): String {
            val plain = LINK.replace(message) { it.groupValues[1] }
            return if (plain.length > MAX_MESSAGE) plain.take(MAX_MESSAGE) + "…" else plain
        }

        private const val HASH_DIGITS = 16
        private const val CARGO_TOML = "Cargo.toml"
        private const val RUSTUP_AUTO_INSTALL = "RUSTUP_AUTO_INSTALL"
        private val NOT_SERVED = DocumentGate(false)

        /** rustup's own install command (rustup.rs), run in a terminal on the user's click. */
        private const val RUSTUP_INSTALL = "curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh"

        val DEFAULT_CACHE_ROOT: Path = Path.of(System.getProperty("user.home"), ".sluide", "cache", "rust-analyzer")
    }
}
