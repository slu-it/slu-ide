package dev.sluide.cargo.session

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.cargo.model.CargoMetadata
import dev.sluide.cargo.model.CargoMetadataException
import dev.sluide.projecttrust.ProjectTrust
import dev.sluide.rustcommon.CARGO_TRUST_CHECK_ID
import dev.sluide.rustcommon.CargoCoverage
import dev.sluide.rustcommon.CargoToolchain
import dev.sluide.rustcommon.CargoToolchains
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * What the Cargo views of one IDE window share: per Cargo root (a workspace or package root, by real path) the
 * workspace `cargo metadata` listed, whether a Cargo file changed since, and what keeps a root from loading. Loads
 * happen only when a view asks (opening it, Refresh); a saved Cargo file only marks its root stale. A load runs on the
 * session's own thread, one root at a time and at most one load per root.
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class CargoSession internal constructor(
    private val find: () -> CargoToolchain?,
    private val forget: () -> Unit,
    private val allows: () -> Boolean,
    private val folder: () -> Path?,
    private val covers: (root: Path, projectFolder: Path) -> Boolean,
    private val timeout: Duration,
    /** Subscribes to every forget of the cargo lookup, wherever it comes from (Retry elsewhere, a new cargo path). */
    onForget: (() -> Unit) -> AutoCloseable = { AutoCloseable {} },
) : AutoCloseable {
    @Autowired
    constructor(projectTrust: ProjectTrust, toolchains: CargoToolchains) : this(
        toolchains::find,
        toolchains::forget,
        { projectTrust.allows(CARGO_TRUST_CHECK_ID) },
        projectTrust::folder,
        CargoCoverage::covers,
        60.seconds,
        toolchains::onForget,
    )

    /**
     * A load in progress: the root as the view named it (the coverage compares it with the window's folder in that form),
     * what it showed before, and its process once there is one. [savedDuring] (guarded by the session's lock) is set by
     * a save of a Cargo file under the root while the load runs: what the load reads may be older.
     */
    private class Run(
        val root: Path,
        val before: CargoLoad,
    ) {
        var savedDuring = false

        @Volatile var process: CargoProcess? = null

        @Volatile var cancelled = false
    }

    private val executor: ExecutorService = NamedThreads.single("Cargo")
    private val lock = Any()
    private val states = mutableMapOf<Path, CargoLoad>()
    private val runs = mutableMapOf<Path, Run>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    private var closed = false

    private val forgetSubscription = onForget { resetNoToolchain() }

    /** What [root] shows now; any thread, cheap (one real-path lookup). */
    fun state(root: Path): CargoLoad = synchronized(lock) { states[realPath(root)] ?: CargoLoad.NotLoaded }

    /**
     * Starts loading [root] (a Cargo root in the window's folder, the one [ProjectTrust] opened) unless a load of it
     * runs; loading a loaded root again is the refresh. Checks the coverage and the trust before it looks for cargo,
     * and ends in one of the states of [CargoLoad]. Returns at once; [onChange] tells when the state changes.
     */
    fun load(root: Path) {
        val key = realPath(root)
        synchronized(lock) {
            if (closed || key in runs) return
            val run = Run(root.toAbsolutePath().normalize(), states[key] ?: CargoLoad.NotLoaded)
            runs[key] = run
            states[key] = CargoLoad.Loading
            executor.execute { execute(key, run) }
        }
        changed()
    }

    /** The load of [key] on the session's thread. What a stopped run ends with is dropped by [finish]. */
    private fun execute(
        key: Path,
        run: Run,
    ) {
        val result =
            try {
                val windowFolder = folder()
                if (windowFolder == null) {
                    CargoLoad.Untrusted
                } else if (!covers(run.root, windowFolder.toAbsolutePath().normalize())) {
                    CargoLoad.OutsideCoverage
                } else if (!allows()) {
                    CargoLoad.Untrusted
                } else {
                    val toolchain = find()
                    if (toolchain == null) CargoLoad.NoToolchain else metadata(key, toolchain, run)
                }
            } catch (e: RuntimeException) {
                CargoLoad.Failed("Unexpected error: ${e.message ?: e.javaClass.simpleName}")
            } catch (_: InterruptedException) {
                // close() interrupts the thread: the work ends, nobody is waiting for its result.
                Thread.currentThread().interrupt()
                return
            }
        finish(key, run, result)
    }

    /** `cargo metadata` in [key]. */
    private fun metadata(
        key: Path,
        toolchain: CargoToolchain,
        run: Run,
    ): CargoLoad {
        val command =
            listOf(
                toolchain.cargo.toString(),
                "metadata",
                "--no-deps",
                "--format-version",
                "1",
                "--manifest-path",
                key.resolve("Cargo.toml").toString(),
            )
        // A project's `[term]` table may colour or link stderr even into a pipe; the environment wins over it.
        val environment =
            toolchain.environment + mapOf("CARGO_TERM_COLOR" to "never", "CARGO_TERM_HYPERLINKS" to "false")
        val process = CargoProcess(command, key, environment, timeout)
        run.process = process
        // Cancelled while cargo was being found: the process did not exist for the cancel to stop.
        if (run.cancelled) process.stop()
        return when (val outcome = process.run()) {
            MetadataRun.Stopped -> {
                CargoLoad.NotLoaded
            }

            is MetadataRun.Failure -> {
                CargoLoad.Failed(outcome.message)
            }

            is MetadataRun.Output -> {
                try {
                    CargoLoad.Loaded(CargoMetadata.parse(outcome.json), stale = false)
                } catch (e: CargoMetadataException) {
                    CargoLoad.Failed(e.message)
                }
            }
        }
    }

    private fun finish(
        key: Path,
        run: Run,
        result: CargoLoad,
    ) {
        synchronized(lock) {
            if (runs[key] !== run) return
            runs.remove(key)
            states[key] = if (result is CargoLoad.Loaded && run.savedDuring) result.copy(stale = true) else result
        }
        changed()
    }

    /** Stops the load of [root], if one runs (cargo and what it started are destroyed); the root shows what it did before. */
    fun cancel(root: Path) {
        val key = realPath(root)
        val run =
            synchronized(lock) {
                val run = runs.remove(key) ?: return
                run.cancelled = true
                states[key] =
                    run.before.let { if (it is CargoLoad.Loaded && run.savedDuring) it.copy(stale = true) else it }
                run
            }
        run.process?.stop()
        changed()
    }

    /**
     * A file was saved: a `Cargo.toml` or `.cargo/config(.toml)` under the root of a loaded workspace makes it stale
     * until it is loaded again; so is a load running meanwhile, even if cargo read the file just after the save, which is
     * on the safe side. Nothing reloads by itself. Resolves the file's real path: a few stats on the calling
     * thread.
     */
    fun fileSaved(path: Path) {
        if (!isCargoFile(path)) return
        val file = realPath(path)
        val marked =
            synchronized(lock) {
                runs.filterKeys { file.startsWith(it) }.values.forEach { it.savedDuring = true }
                val hit =
                    states.entries.filter { (key, state) ->
                        state is CargoLoad.Loaded && !state.stale && file.startsWith(key)
                    }
                hit.forEach { states[it.key] = (it.value as CargoLoad.Loaded).copy(stale = true) }
                hit.isNotEmpty()
            }
        if (marked) changed()
    }

    /**
     * Retry: looks for cargo again. The roots that found none go back to not loaded, here and whoever forgot the
     * lookup ([onForget]); a view shows them as it likes.
     */
    fun forgetToolchain() = forget()

    /** The lookup was forgotten, here or elsewhere: the roots that found no cargo are not loaded. */
    private fun resetNoToolchain() {
        val reset =
            synchronized(lock) {
                val hit = states.filterValues { it == CargoLoad.NoToolchain }.keys
                hit.forEach { states[it] = CargoLoad.NotLoaded }
                hit.isNotEmpty()
            }
        if (reset) changed()
    }

    /**
     * Calls [listener] after every change of a root's state, on the thread that made the change (the session's, or the
     * caller's of [cancel], [fileSaved] and a forget of the lookup), until the returned handle is closed. Views hop to the
     * FX thread.
     */
    fun onChange(listener: () -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }

    private fun changed() = listeners.forEach { it() }

    /** Stops every load (as [cancel] does), forgets the listeners and ends the session's thread. */
    override fun close() {
        val running =
            synchronized(lock) {
                closed = true
                runs.keys.toList()
            }
        running.forEach(::cancel)
        forgetSubscription.close()
        executor.shutdownNow()
        listeners.clear()
    }
}

/** Whether saving [path] can change what `cargo metadata` lists. */
internal fun isCargoFile(path: Path): Boolean =
    path.endsWith("Cargo.toml") || path.endsWith(".cargo/config.toml") || path.endsWith(".cargo/config")

/** [path] with links resolved; absolute and normalized if it does not exist. */
internal fun realPath(path: Path): Path =
    try {
        path.toRealPath()
    } catch (_: IOException) {
        path.toAbsolutePath().normalize()
    }
