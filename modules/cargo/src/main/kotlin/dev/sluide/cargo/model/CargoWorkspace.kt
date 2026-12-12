package dev.sluide.cargo.model

import java.nio.file.Path

/** The members of a Cargo workspace (or the one package of a plain package) as `cargo metadata` lists them, sorted by name. */
data class CargoWorkspace(
    val root: Path,
    val packages: List<CargoPackage>,
)

/**
 * A workspace member. Cargo refuses two members of one name, so `-p <name>` selects it.
 */
data class CargoPackage(
    val name: String,
    val version: String,
    val manifest: Path,
    val targets: List<CargoTarget>,
)

/** A build target of a package; [requiredFeatures] are the features cargo needs enabled to build it. */
data class CargoTarget(
    val name: String,
    val kind: TargetKind,
    val source: Path,
    val requiredFeatures: List<String>,
)

/** The kinds of target the Cargo view shows, in the order a package lists them. */
enum class TargetKind { LIB, BIN, EXAMPLE, TEST, BENCH }
