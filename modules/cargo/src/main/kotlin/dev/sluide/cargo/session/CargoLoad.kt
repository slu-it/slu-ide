package dev.sluide.cargo.session

import dev.sluide.cargo.model.CargoWorkspace

/** Where the load of one Cargo root stands. */
sealed interface CargoLoad {
    /** Nothing asked for it yet. */
    data object NotLoaded : CargoLoad

    /** `cargo metadata` runs, or the cargo to run is being found. */
    data object Loading : CargoLoad

    /** The workspace; [stale] once a Cargo file under the root was saved after the load. */
    data class Loaded(
        val workspace: CargoWorkspace,
        val stale: Boolean,
    ) : CargoLoad

    /** Cargo failed or its output was unusable; [message] is an excerpt of its stderr or the parse message. */
    data class Failed(
        val message: String,
    ) : CargoLoad

    /** No cargo was found. */
    data object NoToolchain : CargoLoad

    /** The `cargo` trust check does not allow the project folder. */
    data object Untrusted : CargoLoad

    /** The trust check's walk does not reach the root, so nothing vouches for what cargo would run there. */
    data object OutsideCoverage : CargoLoad
}
