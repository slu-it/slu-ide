package dev.sluide.cargo.view

import dev.sluide.commandruns.RunJob

/** A run of the Cargo view; its texts name cargo's arguments without the Arguments field's ([label]). */
internal data class CargoJob(
    val run: CargoRun,
) : RunJob {
    override val label: String = run.arguments(emptyList()).joinToString(" ")

    override val backgroundName: String get() = "Cargo: $label"

    // The Arguments field is typed by the user and can carry secrets (a registry token in `--config`), as Gradle's.
    override val processLabel = "Cargo"
}
