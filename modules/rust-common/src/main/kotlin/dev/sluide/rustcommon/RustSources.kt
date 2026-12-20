package dev.sluide.rustcommon

import java.nio.file.Path

/** rust-analyzer's language server id: `RustAnalyzerSpec`'s, and the one other modules add binding features for. */
const val RUST_ANALYZER_ID = "rust-analyzer"

/**
 * rust-analyzer's own notification of its state (an LSP extension, sent once the client declares it): `RustSession`
 * shows it, and the runnables are asked again when it says the server became quiescent.
 */
const val SERVER_STATUS = "experimental/serverStatus"

/** Whether [file] is a Rust source, as rust-analyzer serves them: its name ends in `.rs`, in any case. */
fun isRustSource(file: Path): Boolean =
    file.fileName
        ?.toString()
        .orEmpty()
        .endsWith(".rs", ignoreCase = true)
