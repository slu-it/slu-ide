package dev.sluide.cargo.view

import dev.sluide.cargo.model.CargoCommands
import dev.sluide.cargo.model.CargoPackage
import dev.sluide.cargo.model.CargoTarget
import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.model.PackageAction
import dev.sluide.cargo.model.TargetKind
import java.nio.file.Path

/** What a run of the Cargo view runs, given the words of the Arguments field, which come last. */
internal sealed interface CargoRun {
    val pkg: CargoPackage

    /** cargo's arguments with [user]'s words at the end. */
    fun arguments(user: List<String>): List<String>

    /** A package action of the toolbar or a context menu ([CargoCommands.packageArguments]). */
    data class Action(
        val action: PackageAction,
        override val pkg: CargoPackage,
    ) : CargoRun {
        override fun arguments(user: List<String>): List<String> = CargoCommands.packageArguments(action, pkg, user)
    }

    /** A target's own run: run, test or bench it ([CargoCommands.targetArguments]). */
    data class Target(
        override val pkg: CargoPackage,
        val target: CargoTarget,
    ) : CargoRun {
        override fun arguments(user: List<String>): List<String> = CargoCommands.targetArguments(pkg, target, user)
    }
}

/**
 * What a double-click or Enter on a tree [row] runs: a target its own run; a package nothing, as the projects of the
 * Gradle view (the double-click expands or collapses it).
 */
internal fun defaultRun(row: Any?): CargoRun? = (row as? TreeTarget)?.let { CargoRun.Target(it.pkg, it.target) }

/** How a context menu names a target's own run. */
internal fun defaultRunLabel(kind: TargetKind): String =
    when (kind) {
        TargetKind.BIN, TargetKind.EXAMPLE -> "Run"
        TargetKind.LIB, TargetKind.TEST -> "Test"
        TargetKind.BENCH -> "Bench"
    }

/** An item of a tree row's context menu. */
internal data class MenuEntry(
    val label: String,
    val run: CargoRun,
)

/**
 * The context menu of a tree [row]: a package's actions; a target's own run, a separator (`null`) and its package's
 * actions. Nothing for anything else.
 */
internal fun menuEntries(row: Any?): List<MenuEntry?> =
    when (row) {
        is TreePackage -> {
            actionEntries(row.pkg)
        }

        is TreeTarget -> {
            listOf(MenuEntry(defaultRunLabel(row.target.kind), CargoRun.Target(row.pkg, row.target)), null) +
                actionEntries(row.pkg)
        }

        else -> {
            emptyList()
        }
    }

private fun actionEntries(pkg: CargoPackage): List<MenuEntry> =
    PackageAction.entries.map { MenuEntry(it.label, CargoRun.Action(it, pkg)) }

/**
 * The package the toolbar's actions act on: the selected [row]'s (a package, or a target's package), else the package
 * whose manifest is [manifest] (the file the view shows); `null` without either or while nothing is loaded.
 */
internal fun actionPackage(
    row: Any?,
    workspace: CargoWorkspace?,
    manifest: Path,
): CargoPackage? =
    when (row) {
        is TreePackage -> row.pkg
        is TreeTarget -> row.pkg
        else -> workspace?.let { loaded -> loaded.packages.firstOrNull { it.manifest == manifest } }
    }
