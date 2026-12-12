package dev.sluide.rustcommon

import java.nio.file.Path

/** The name of a Cargo manifest. */
const val CARGO_TOML = "Cargo.toml"

/** Whether [file] is named exactly `Cargo.toml`: the one check of the roots, the trust check, rust-analyzer and the Cargo view (ADR 0216). */
fun isCargoToml(file: Path): Boolean = file.fileName?.toString() == CARGO_TOML
