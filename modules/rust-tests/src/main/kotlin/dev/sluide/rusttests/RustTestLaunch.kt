package dev.sluide.rusttests

import dev.sluide.testruns.TestRunRequest
import java.nio.file.Path

/** What kind of thing rust-analyzer's runnable runs; the label's prefix (`test`, `test-mod`, `doctest`, `bench`, `run`). */
enum class RunnableKind { TEST, MODULE, DOC_TEST, BENCH, BINARY }

/**
 * One of rust-analyzer's `experimental/runnables` as a gutter ▶ or menu item needs it (ADR 0217). Lines are 0-based
 * document lines.
 */
data class RustRunnable(
    val kind: RunnableKind,
    /** The label without its prefix: `tests::it_works`, `a`, `add_one`, `bench_add`, `demo`. */
    val name: String,
    /** The line of the ▶: the name's line. */
    val nameLine: Int,
    /** The lines of its whole range, attributes included. */
    val lines: IntRange,
    /** Covers the file from its first character: a crate root or a file module; run through the path mapping instead. */
    val wholeFile: Boolean,
    val cargoArgs: List<String>,
    val executableArgs: List<String>,
    val workspaceRoot: Path,
)

/** What a launch comes to: a run for the Tests tab, a terminal command, or a reason it cannot start. */
sealed interface RustTestLaunch {
    data class Tests(
        val request: TestRunRequest,
    ) : RustTestLaunch

    /** `cargo run` of a binary, for a terminal tab named [name] in [folder] ("Run demo"). */
    data class Terminal(
        val folder: Path,
        val name: String,
        val commandLine: String,
    ) : RustTestLaunch

    /** Nothing can run: [text] says why, [actions] are the ways on. */
    data class Problem(
        val text: String,
        val actions: List<ProblemAction>,
    ) : RustTestLaunch
}

/**
 * A way on from a [RustTestLaunch.Problem]: review the trust, install Rust, look for cargo again and launch again
 * ([RETRY], no cargo found), or load the workspace again and launch again ([RELOAD], a failed or stopped load).
 */
enum class ProblemAction { REVIEW_TRUST, INSTALL_RUST, RETRY, RELOAD }
