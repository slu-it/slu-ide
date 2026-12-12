package dev.sluide.cargo.versions

import java.nio.file.Path

/** Whether [file] is named exactly `Cargo.toml`: where the crate version check and its marks apply (ADR 0216). */
fun isCargoToml(file: Path): Boolean = file.fileName?.toString() == "Cargo.toml"
