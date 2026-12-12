package dev.sluide.cargo.view

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.cargo.session.CargoSession
import dev.sluide.cargo.versions.CrateVersionChecks
import dev.sluide.commandruns.CommandRunSession
import dev.sluide.projecttrust.ProjectTrust
import dev.sluide.rustcommon.CargoRoots
import dev.sluide.rustcommon.CargoSettings
import dev.sluide.rustcommon.usableCargo
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.nio.file.Path
import java.util.concurrent.Executor

/**
 * What the Cargo views of one IDE window share (a window service, ADR 0070): the window's [session] of loaded
 * workspaces, its trust, its run session, the chosen cargo and its [crateChecks], and the two ways into the window that `ide` sets:
 * [reviewTrust] and [runInTerminal].
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class CargoViews(
    val session: CargoSession,
    internal val projectTrust: ProjectTrust,
    /** The window's terminals, background tasks and stop thread, which the views' runners use (ADR 0088). */
    internal val runSession: CommandRunSession,
    private val settings: CargoSettings,
    /** The window's Check Crate Versions (ADR 0216), which the view's button and the Code menu start. */
    val crateChecks: CrateVersionChecks,
) {
    /** Opens the trust dialog of the window (Review…); set by the window. */
    var reviewTrust: () -> Unit = {}

    /** Runs a constant command in a new terminal tab named `name` in `folder` (Install Rust…); set by the window. */
    var runInTerminal: (folder: Path, name: String, command: String) -> Unit = { _, _, _ -> }

    /**
     * Where the views find their workspace roots: reading the manifests up to the project folder is file work, kept off
     * the FX thread and off the session's thread, which runs `cargo metadata` for up to a minute. Tests replace it.
     */
    internal var lookups: Executor = NamedThreads.single("Cargo roots")

    /** The workspace root of a manifest in a project folder ([CargoRoots]); on [lookups]. Tests replace it. */
    internal var findRoot: (manifest: Path, folder: Path) -> Path? = { manifest, folder ->
        CargoRoots.packageRoot(manifest, folder)?.let { CargoRoots.workspaceRoot(it, folder) }
    }

    /**
     * The cargo the runs start: the one chosen in the settings if it is usable ([usableCargo], as the lookup takes it),
     * else `null` for `cargo` of the login shell's `PATH`.
     */
    internal val cargoPath: String? get() = usableCargo(settings.path)?.toString()
}
