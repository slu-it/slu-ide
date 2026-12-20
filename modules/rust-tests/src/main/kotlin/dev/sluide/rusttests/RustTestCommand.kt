package dev.sluide.rusttests

import dev.sluide.cargo.model.CargoCommands
import dev.sluide.cargo.model.CargoWorkspace

private const val SHOW_OUTPUT = "--show-output"
private const val NO_CAPTURE = "--nocapture"
private const val NO_FAIL_FAST = "--no-fail-fast"
private const val INCLUDE_IGNORED = "--include-ignored"

/**
 * One `cargo test` or `cargo bench` run (ADR 0217): the [verb], the [selection] (`-p demo --lib`) and what follows the
 * `--` ([executableArgs]: libtest's filters and flags, ending in `--show-output`, which keeps the output of passing
 * tests). Every run adds `--no-fail-fast`, or cargo stops after the first failing test binary.
 */
internal class RustTestCommand(
    val verb: String,
    val selection: List<String>,
    val executableArgs: List<String>,
) {
    /** The arguments cargo gets. */
    val arguments: List<String> =
        listOf(verb, NO_FAIL_FAST) + selection + listOf("--") + executableArgs

    /** The run as the user would type it: without `--no-fail-fast` and `--show-output`, which every run adds. */
    val label: String =
        CargoCommands.commandLine(null, listOf(verb) + selection + afterSeparator(executableArgs - SHOW_OUTPUT))

    /** A benchmark run, which the questions before it call Run, not Test. */
    val benchmark: Boolean = verb == "bench"

    /** The same selection, running only the tests named [names] (as libtest prints them) and nothing else. */
    fun rerunFailed(names: List<String>): RustTestCommand {
        if (names.isEmpty()) return this
        val ignored = executableArgs.filter { it == INCLUDE_IGNORED }
        return RustTestCommand(verb, selection, names.distinct() + "--exact" + ignored + SHOW_OUTPUT)
    }

    /** Whether the run covers several packages, whose suites then show their package. */
    fun spansPackages(workspace: CargoWorkspace): Boolean {
        val named = selection.count { it == "-p" || it == "--package" }
        return if ("--workspace" in selection || "--all" in selection) workspace.packages.size > 1 else named > 1
    }

    companion object {
        /** The run of a file or folder's [scope]. */
        fun forScope(scope: TestScope): RustTestCommand =
            RustTestCommand("test", scope.selection, listOfNotNull(scope.filter, SHOW_OUTPUT))

        /**
         * The run of a rust-analyzer runnable, from its own cargo arguments; null for a binary, which runs in a terminal.
         * `--nocapture` becomes `--show-output` (it breaks the result lines of tests that run in parallel), and a
         * module's filter gets `::` so that `a` does not also run `b::a_thing`.
         */
        fun forRunnable(runnable: RustRunnable): RustTestCommand? {
            if (runnable.kind == RunnableKind.BINARY) return null
            val verb = runnable.cargoArgs.firstOrNull() ?: "test"
            val filtered =
                runnable.executableArgs.mapIndexedNotNull { i, arg ->
                    when {
                        arg == NO_CAPTURE -> SHOW_OUTPUT
                        runnable.kind == RunnableKind.MODULE && i == 0 && !arg.startsWith("-") -> moduleFilter(arg)
                        else -> arg
                    }
                }
            val withOutput = filtered.distinct().let { if (SHOW_OUTPUT in it) it else it + SHOW_OUTPUT }
            return RustTestCommand(verb, runnable.cargoArgs.drop(1), withOutput)
        }

        /** The filter of a module `a::b`: `a::b::`; none for the crate root's empty one. */
        private fun moduleFilter(name: String): String? = if (name.isEmpty()) null else name.removeSuffix("::") + "::"
    }
}

private fun afterSeparator(args: List<String>): List<String> = if (args.isEmpty()) emptyList() else listOf("--") + args
