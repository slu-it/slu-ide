package dev.sluide.cargo.view

import dev.sluide.cargo.model.CargoPackage
import dev.sluide.cargo.model.CargoTarget
import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.model.TargetKind
import java.nio.file.Path

/** A package row of the Cargo tree with its target rows; [label] is what the row shows. */
internal data class TreePackage(
    val pkg: CargoPackage,
    val label: String,
    val expanded: Boolean,
    val targets: List<TreeTarget>,
)

/**
 * A target row of the Cargo tree: the [kind] label (`bin`) before the target's name, and the features cargo needs for it
 * dimmed after it (`(features: extra)`), `null` without any.
 */
internal data class TreeTarget(
    val pkg: CargoPackage,
    val target: CargoTarget,
    val kind: String,
    val features: String?,
)

/** How a target row names its kind. */
internal fun kindLabel(kind: TargetKind): String =
    when (kind) {
        TargetKind.LIB -> "lib"
        TargetKind.BIN -> "bin"
        TargetKind.EXAMPLE -> "example"
        TargetKind.TEST -> "test"
        TargetKind.BENCH -> "bench"
    }

/**
 * The Cargo tree of [workspace]: its packages in the workspace's order (by name), each with its targets in the model's
 * order (by kind, then name). One package is expanded; of several only the one whose manifest is [manifest] (the file
 * the view shows, a real path as cargo lists them).
 */
internal fun packageTree(
    workspace: CargoWorkspace,
    manifest: Path,
): List<TreePackage> {
    val single = workspace.packages.size == 1
    return workspace.packages.map { pkg ->
        TreePackage(
            pkg,
            "${pkg.name} ${pkg.version}",
            expanded = single || pkg.manifest == manifest,
            targets = pkg.targets.map { TreeTarget(pkg, it, kindLabel(it.kind), featuresOf(it)) },
        )
    }
}

private fun featuresOf(target: CargoTarget): String? =
    target.requiredFeatures.takeIf { it.isNotEmpty() }?.joinToString(", ", "(features: ", ")")
