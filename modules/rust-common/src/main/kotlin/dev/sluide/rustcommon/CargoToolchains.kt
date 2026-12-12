package dev.sluide.rustcommon

import dev.sluide.loginshell.loginShellPrints
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

private val log = System.getLogger("dev.sluide.rustcommon.CargoToolchains")

private const val FX_THREAD_NAME = "JavaFX Application Thread"

/** What the login shell prints for the lookup: its cargo, `PATH`, `CARGO_HOME` and `RUSTUP_HOME`, one `key=value` per line. */
internal const val LOGIN_SHELL_SCRIPT =
    "printf 'cargo='\ncommand -v cargo\nprintf '\\n'\n" +
        "printf 'path=%s\\n' \"\$PATH\"\n" +
        "printf 'cargo_home=%s\\n' \"\$CARGO_HOME\"\n" +
        "printf 'rustup_home=%s\\n' \"\$RUSTUP_HOME\""

/** rustup's own install command (rustup.rs), which Install Rust… runs in a terminal tab on the user's click. */
const val RUSTUP_INSTALL_COMMAND = "curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh"

/** A cargo found for the user, and the environment background calls (rust-analyzer, cargo metadata) run with. */
data class CargoToolchain(
    val cargo: Path,
    val environment: Map<String, String?>,
)

/**
 * Finds the user's cargo for one window. Thoreau started from the GUI may lack `~/.cargo/bin` and Homebrew on its
 * `PATH`, so it looks, in this order and taking the first executable `cargo`: the [CargoSettings] path, the user's
 * login shell (`command -v cargo`), `$CARGO_HOME/bin` and `$HOME/.cargo/bin` of Thoreau's own environment, and the
 * Homebrew locations. The result carries the environment that rust-analyzer and `cargo metadata` run with.
 */
@Component
@Scope("window")
class CargoToolchains internal constructor(
    private val settings: CargoSettings,
    private val loginShell: (script: String) -> String?,
    private val environment: Map<String, String>,
    private val home: Path,
    private val homebrew: List<Path>,
    /** Test seam: runs after a lookup, right before its result is written to the cache. */
    private val beforeCaching: () -> Unit = {},
) : DisposableBean {
    @Autowired
    constructor(settings: CargoSettings) : this(settings, System.getenv())

    /** The bean for [environment] (the process's, in the application): its login shell and PATH. */
    internal constructor(settings: CargoSettings, environment: Map<String, String>) : this(
        settings,
        loginShell(environment),
        environment,
        realHome(),
        HOMEBREW_CANDIDATES,
    )

    /** A lookup's result and the [generation] it was started in; [forget] makes older ones stale. */
    private class Lookup(
        val toolchain: CargoToolchain?,
        val generation: Int,
    )

    private val lock = Any()
    private val generation = AtomicInteger()

    @Volatile private var cached: Lookup? = null
    private val forgetListeners = CopyOnWriteArrayList<() -> Unit>()
    private val subscription = settings.onChange { forget() }

    /** Blocking, never on the FX thread; cached after the first lookup until [forget]. null: none found. */
    fun find(): CargoToolchain? {
        if (Thread.currentThread().name == FX_THREAD_NAME) {
            log.log(System.Logger.Level.WARNING, "Looking for cargo on the FX thread blocks the window")
        }
        current()?.let { return it.toolchain }
        synchronized(lock) {
            current()?.let { return it.toolchain }
            val started = generation.get()
            val found = lookup()
            // An interrupted thread's answer may be a cancelled shell's; not remembered. A forget after the start
            // leaves the entry with an older generation, which counts as absent.
            if (!Thread.currentThread().isInterrupted) {
                beforeCaching()
                cached = Lookup(found, started)
            }
            return found
        }
    }

    private fun current(): Lookup? = cached?.takeIf { it.generation == generation.get() }

    /** Drops the cached lookup (Retry, and a change of the cargo path setting); does not wait for a running lookup. */
    fun forget() {
        generation.incrementAndGet()
        forgetListeners.forEach { it() }
    }

    /** Calls [listener] after every [forget], on the thread that forgot; close the handle to stop. */
    fun onForget(listener: () -> Unit): AutoCloseable {
        forgetListeners.add(listener)
        return AutoCloseable { forgetListeners.remove(listener) }
    }

    override fun destroy() = subscription.close()

    private fun lookup(): CargoToolchain? {
        // The login shell is asked even for a chosen cargo: the setting only decides which cargo, not its environment.
        val shell = loginShell(LOGIN_SHELL_SCRIPT)?.let { parse(it) }
        settings.path?.let { executable(it) }?.let { return toolchain(it, shell) }
        shell?.get("cargo")?.let { executable(it) }?.let { return toolchain(it, shell) }
        val candidates =
            listOfNotNull(
                environment["CARGO_HOME"]?.let { Path.of(it, "bin", "cargo") },
                home.resolve(".cargo/bin/cargo"),
            ) + homebrew
        val found = candidates.firstOrNull { isExecutable(it) } ?: return null
        return toolchain(found, shell)
    }

    private fun executable(path: String): Path? =
        try {
            Path.of(path).takeIf { isExecutable(it) }
        } catch (_: InvalidPathException) {
            null
        }

    // Absolute only: a relative path would be looked up in the process's working directory.
    private fun isExecutable(path: Path) = path.isAbsolute && Files.isRegularFile(path) && Files.isExecutable(path)

    private fun toolchain(
        cargo: Path,
        shell: Map<String, String>?,
    ): CargoToolchain {
        val rest = shell?.get("path")?.takeIf { it.isNotEmpty() } ?: environment["PATH"]
        val path = listOfNotNull(cargoFolder(cargo).toString(), rest).joinToString(File.pathSeparator)
        val variables = mutableMapOf<String, String?>("PATH" to path)
        shell?.get("cargo_home")?.takeIf { it.isNotEmpty() }?.let { variables["CARGO_HOME"] = it }
        shell?.get("rustup_home")?.takeIf { it.isNotEmpty() }?.let { variables["RUSTUP_HOME"] = it }
        // Plain cargo installs the toolchain a rust-toolchain.toml names; background calls must not.
        variables["RUSTUP_AUTO_INSTALL"] = "0"
        return CargoToolchain(cargo, variables)
    }

    /** The folder holding [cargo], which needs `rustc` beside it; a link's target folder if `rustc` is not beside the link. */
    private fun cargoFolder(cargo: Path): Path {
        val beside = cargo.parent
        if (Files.isRegularFile(beside.resolve("rustc")) || !Files.isSymbolicLink(cargo)) return beside
        return try {
            cargo.toRealPath().parent
        } catch (_: IOException) {
            beside
        }
    }

    private fun parse(output: String): Map<String, String> =
        output
            .lines()
            .map { it.split('=', limit = 2) }
            .filter { it.size == 2 }
            .associate { (key, value) -> key to value.trim() }

    internal companion object {
        val HOMEBREW_CANDIDATES =
            listOf(
                "/opt/homebrew/opt/rustup/bin/cargo",
                "/opt/homebrew/bin/cargo",
                "/usr/local/opt/rustup/bin/cargo",
                "/usr/local/bin/cargo",
            ).map { Path.of(it) }

        fun realHome(): Path = Path.of(System.getProperty("user.home"))

        /** The login shell of [environment] running a script, as [loginShellPrints] does. */
        fun loginShell(environment: Map<String, String>): (String) -> String? =
            { script -> loginShellPrints(script, environment) }
    }
}
