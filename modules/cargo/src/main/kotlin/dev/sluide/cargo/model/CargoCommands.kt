package dev.sluide.cargo.model

import dev.sluide.commandruns.ShellWords

/** What the Cargo view's package actions run. */
enum class PackageAction(
    val label: String,
) {
    BUILD("Build"),
    CHECK("Check"),
    TEST("Test"),
    CLIPPY("Clippy"),
    DOC("Doc"),
    CLEAN("Clean"),
}

/** The cargo command lines of the Cargo view, as argument lists; the user's own arguments always come last, unchanged. */
object CargoCommands {
    /** `cargo build -p <pkg>`, check, test, clippy, `doc -p <pkg> --no-deps`, `clean -p <pkg>`, then [arguments]. */
    fun packageArguments(
        action: PackageAction,
        pkg: CargoPackage,
        arguments: List<String>,
    ): List<String> {
        val command =
            when (action) {
                PackageAction.BUILD -> listOf("build", "-p", pkg.name)
                PackageAction.CHECK -> listOf("check", "-p", pkg.name)
                PackageAction.TEST -> listOf("test", "-p", pkg.name)
                PackageAction.CLIPPY -> listOf("clippy", "-p", pkg.name)
                PackageAction.DOC -> listOf("doc", "-p", pkg.name, "--no-deps")
                PackageAction.CLEAN -> listOf("clean", "-p", pkg.name)
            }
        return command + arguments
    }

    /**
     * What a double-click on [target] runs: a bin or example `run`s, a test or bench `test`s or `bench`es that target, a
     * lib `test`s its unit tests (`--lib`); then the target's required features and [arguments], where the user types `-- foo` for the program's own.
     */
    fun targetArguments(
        pkg: CargoPackage,
        target: CargoTarget,
        arguments: List<String>,
    ): List<String> {
        val command =
            when (target.kind) {
                TargetKind.BIN -> listOf("run", "-p", pkg.name, "--bin", target.name)
                TargetKind.EXAMPLE -> listOf("run", "-p", pkg.name, "--example", target.name)
                TargetKind.TEST -> listOf("test", "-p", pkg.name, "--test", target.name)
                TargetKind.BENCH -> listOf("bench", "-p", pkg.name, "--bench", target.name)
                TargetKind.LIB -> listOf("test", "-p", pkg.name, "--lib")
            }
        return command + featuresOf(target) + arguments
    }

    /** `--features a,b` for a target cargo builds only with them. */
    private fun featuresOf(target: CargoTarget): List<String> =
        if (target.requiredFeatures.isEmpty()) {
            emptyList()
        } else {
            listOf(
                "--features",
                target.requiredFeatures.joinToString(","),
            )
        }

    /**
     * The shell line the run pane runs (through `$SHELL -l -i -c`) in the workspace root: `cargo`, or the custom
     * [cargoPath] when it is not blank, then every argument, each quoted for the shell.
     */
    fun commandLine(
        cargoPath: String?,
        arguments: List<String>,
    ): String {
        val program = cargoPath?.trim().takeUnless { it.isNullOrEmpty() } ?: "cargo"
        return (listOf(program) + arguments).joinToString(" ") { ShellWords.quote(it) }
    }
}
