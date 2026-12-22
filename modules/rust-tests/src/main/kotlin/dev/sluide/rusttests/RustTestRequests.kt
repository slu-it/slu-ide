package dev.sluide.rusttests

import dev.sluide.cargo.model.CargoCommands
import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.model.TargetKind
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestRunRequest
import dev.sluide.testruns.WindowForm
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * Builds the [TestRunRequest]s of one [workspace] (ADR 0217): the command line with the [cargoPath] (null: `cargo` of
 * the login shell), the parser that knows the workspace's crate names, the links into its files and [navigate]. A
 * request's `rerunFailed` builds the request for the failed tests, which has its own.
 */
internal class RustTestRequests(
    private val workspace: CargoWorkspace,
    /** The workspace's paths as the window names them; the request hands the window nothing else. */
    private val form: WindowForm,
    private val cargoPath: String?,
    private val navigate: (TestId) -> Unit,
) {
    /** Every target's crate name (the older executable layout names them all) to its package. */
    private val crateToPackage: Map<String, String> =
        buildMap {
            for (pkg in workspace.packages) {
                for (target in pkg.targets) putIfAbsent(target.name.replace('-', '_'), pkg.name)
            }
        }

    /** The crates doc tests belong to are the libraries'. */
    private val docCrateToPackage: Map<String, String> =
        buildMap {
            for (pkg in workspace.packages) {
                for (target in pkg.targets.filter { it.kind == TargetKind.LIB }) {
                    putIfAbsent(target.name.replace('-', '_'), pkg.name)
                }
            }
        }

    fun request(command: RustTestCommand): TestRunRequest =
        TestRunRequest(
            label = command.label,
            folder = form.of(workspace.root),
            commandLine = CargoCommands.commandLine(cargoPath, command.arguments),
            environment = mapOf("CARGO_TERM_COLOR" to "never"),
            unsavedRoot = form.of(workspace.root),
            parser = { LibtestParser(command.spansPackages(workspace), crateToPackage, docCrateToPackage) },
            rerunFailed = { failed -> request(command.rerunFailed(failed.map { it.name })) },
            navigate = navigate,
            resolveLink = ::resolveLink,
            verb = if (command.benchmark) "Run" else "Test",
        )

    /** The file a path of the output stands for: relative to the workspace root, then to the package roots. */
    private fun resolveLink(text: String): Path? =
        try {
            // resolve() of an absolute path is that path, so one list serves both kinds.
            val given = Path.of(text)
            val candidates =
                (
                    listOf(
                        workspace.root,
                    ) + workspace.packages.map { it.manifest.parent }
                ).map { it.resolve(given) }
            candidates
                .map { it.normalize() }
                .firstOrNull { it.startsWith(workspace.root.normalize()) && Files.isRegularFile(it) }
                ?.let(form::of)
        } catch (_: InvalidPathException) {
            null
        } catch (_: IOException) {
            null
        }
}
