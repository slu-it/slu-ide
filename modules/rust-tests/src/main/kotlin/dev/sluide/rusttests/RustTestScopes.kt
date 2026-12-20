package dev.sluide.rusttests

import dev.sluide.cargo.model.CargoCommands
import dev.sluide.cargo.model.CargoPackage
import dev.sluide.cargo.model.CargoTarget
import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.model.TargetKind
import java.nio.file.Path

/** What a file or folder runs: the cargo selection (`-p demo --lib`) and the libtest [filter] (`a::b::`), if any. */
internal data class TestScope(
    val selection: List<String>,
    val filter: String? = null,
)

/**
 * The path mapping of "Run Tests" on a file or folder (ADR 0217): which `cargo test` selection and which module filter
 * run the tests that live there, read from the targets `cargo metadata` listed, never from rust-analyzer. Pure: paths
 * are compared as given (normalized), nothing is read from the disk.
 *
 * Limits: libtest filters match substrings, so `a::b::` also runs `x::a::b::…`; `#[path]` modules are mapped by their
 * location only; a library at the package root owns no modules.
 */
internal object RustTestScopes {
    /** The folders of a package whose files are targets of their own (cargo discovers one target per file there). */
    private val FLAT = listOf("tests", "examples", "benches", "src/bin")

    /** Per conventional folder, what it runs for each kind of target the package has. */
    private val CONVENTIONAL: Map<String, List<Pair<TargetKind, List<String>>>> =
        mapOf(
            "src" to listOf(TargetKind.LIB to listOf("--lib"), TargetKind.BIN to listOf("--bins")),
            "src/bin" to listOf(TargetKind.BIN to listOf("--bins")),
            "tests" to listOf(TargetKind.TEST to listOf("--test", "*")),
            "examples" to listOf(TargetKind.EXAMPLE to listOf("--examples")),
            "benches" to listOf(TargetKind.BENCH to listOf("--benches")),
        )

    private val KIND_ORDER =
        listOf(TargetKind.LIB, TargetKind.BIN, TargetKind.TEST, TargetKind.EXAMPLE, TargetKind.BENCH)

    /** The scope of [path] (a folder if [directory]) in [workspace], or null if no tests live there. */
    fun scopeFor(
        workspace: CargoWorkspace,
        path: Path,
        directory: Boolean,
    ): TestScope? {
        val p = path.toAbsolutePath().normalize()
        if (directory && p == workspace.root.normalize()) return TestScope(listOf("--workspace"))
        val roots =
            workspace.packages.map {
                it to
                    it.manifest
                        .toAbsolutePath()
                        .normalize()
                        .parent
            }
        val own = roots.filter { p.startsWith(it.second) }.maxByOrNull { it.second.nameCount }
        if (directory) {
            if (own != null && own.second == p) return TestScope(listOf("-p", own.first.name))
            val below = roots.filter { it.second.startsWith(p) }
            if (below.isNotEmpty()) return TestScope(below.flatMap { listOf("-p", it.first.name) })
        }
        return own?.let { inPackage(it.first, it.second, p, directory) }
    }

    private fun inPackage(
        pkg: CargoPackage,
        root: Path,
        p: Path,
        directory: Boolean,
    ): TestScope? {
        val sources = pkg.targets.map { it to it.source.toAbsolutePath().normalize() }
        if (!directory) {
            sources.firstOrNull { it.second == p }?.let {
                return TestScope(
                    listOf("-p", pkg.name) + flags(pkg, it.first),
                )
            }
            if (p.fileName.toString().substringAfterLast('.', "") != "rs") return null
        } else {
            conventionalFolder(pkg, root.relativize(p).joinToString("/"))?.let { return it.scope }
            val inFolder = sources.filter { it.second.parent == p }.map { it.first }
            if (inFolder.isNotEmpty()) return TestScope(listOf("-p", pkg.name) + inFolder.flatMap { flags(pkg, it) })
        }
        return module(pkg, root, sources, p, directory)
    }

    /** What a folder every package has by convention runs; null if [relative] is not one of them. */
    private fun conventionalFolder(
        pkg: CargoPackage,
        relative: String,
    ): Folder? {
        val flags =
            (CONVENTIONAL[relative] ?: return null)
                .filter { (kind, _) -> pkg.targets.any { it.kind == kind } }
                .flatMap { (_, flags) -> flags }
        return Folder(TestScope(listOf("-p", pkg.name) + flags).takeUnless { flags.isEmpty() })
    }

    /** A folder's scope, which may be none: a conventional folder with no target of its kind runs nothing. */
    private class Folder(
        val scope: TestScope?,
    )

    /**
     * A module file or folder below the root folder of a target (`src/a/b.rs`, `src/a/b/mod.rs`, `src/a/b/`): that target
     * with the filter `a::b::`. The deepest root folder wins, the library before the binaries when both are in `src/`.
     */
    private fun module(
        pkg: CargoPackage,
        root: Path,
        sources: List<Pair<CargoTarget, Path>>,
        p: Path,
        directory: Boolean,
    ): TestScope? {
        val flat = FLAT.map { root.resolve(it) }
        val binFolder = root.resolve("src/bin")
        val owner =
            sources
                .filter { (_, source) ->
                    val folder = source.parent
                    folder != root && folder !in flat && p.startsWith(folder) &&
                        (!p.startsWith(binFolder) || folder.startsWith(binFolder))
                }.sortedWith(
                    compareBy<Pair<CargoTarget, Path>>(
                        { -it.second.parent.nameCount },
                        { KIND_ORDER.indexOf(it.first.kind) },
                    ),
                ).firstOrNull() ?: return null
        val segments =
            owner.second.parent
                .relativize(p)
                .map { it.toString() }
                .toMutableList()
        if (!directory) {
            segments[segments.lastIndex] = segments.last().removeSuffix(".rs")
            if (segments.last() == "mod") segments.removeLast()
        }
        if (segments.isEmpty()) return null
        return TestScope(listOf("-p", pkg.name) + flags(pkg, owner.first), segments.joinToString("::", postfix = "::"))
    }

    /** `--lib`, `--bin x`, `--test x`, … and the target's required features, as the Cargo view's runs spell them. */
    private fun flags(
        pkg: CargoPackage,
        target: CargoTarget,
    ): List<String> = CargoCommands.targetArguments(pkg, target, emptyList()).drop(3)
}
