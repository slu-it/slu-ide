package dev.sluide.cargo.view

import dev.sluide.cargo.session.CargoLoad
import dev.sluide.projecttrust.ProjectTrustState

/** A link of a note in the place of the Cargo tree. */
internal enum class NoteLink(
    val text: String,
) {
    REVIEW("Review…"),
    INSTALL("Install Rust…"),
    RETRY("Retry"),
}

/** What the Cargo side shows instead of the tree, with its links and, below the text, cargo's own [details]. */
internal data class CargoNote(
    val text: String,
    val links: List<NoteLink> = emptyList(),
    val details: String? = null,
)

/** The first line of a failed load's note. */
internal const val FAILED_NOTE = "Could not load the packages — Refresh to try again."

/** Above the tree once a Cargo file under the root was saved after the load. */
internal const val STALE_NOTE = "Manifest changed — Refresh to reload."

/**
 * The note in the place of the tree while the folder's [trust] is being checked or the root's [load] shows no packages;
 * `null` once they are loaded.
 */
internal fun cargoNote(
    trust: ProjectTrustState,
    load: CargoLoad,
): CargoNote? =
    if (trust == ProjectTrustState.Checking) {
        CargoNote("Checking project trust…")
    } else {
        when (load) {
            CargoLoad.NotLoaded -> CargoNote("The packages are not loaded — Refresh to load them.")

            CargoLoad.Loading -> CargoNote("Loading…")

            is CargoLoad.Loaded -> null

            // A fixed first line that names the next step; below it cargo's output (it may start with warnings and run
            // to 20 lines) or the session's own sentence ("cargo did not start: …").
            is CargoLoad.Failed -> CargoNote(FAILED_NOTE, details = load.message)

            CargoLoad.NoToolchain -> CargoNote("No cargo found.", listOf(NoteLink.INSTALL, NoteLink.RETRY))

            CargoLoad.Untrusted -> CargoNote("Cargo is off until the folder is trusted.", listOf(NoteLink.REVIEW))

            CargoLoad.OutsideCoverage -> CargoNote("This Cargo project is outside what the trust check covers.")
        }
    }

/**
 * When a Cargo view asks the window's session to load its root; the views of one root share its state, so a root that
 * another view loaded or loads is not loaded again. One per view, FX thread.
 */
internal class LoadRule {
    /** A load ran when the trust came to allow cargo; its end decides. */
    private var waiting = false

    /** The state the view saw last: a root that found no cargo and goes back to not loaded is loaded again. */
    private var last: CargoLoad? = null

    /** The view opened: loads a root nobody asked about yet. */
    fun opened(state: CargoLoad): Boolean {
        last = state
        return state == CargoLoad.NotLoaded
    }

    /**
     * The folder's trust now allows cargo: loads a root that a load refused while it did not (or none asked about).
     * While a load runs, it may have been refused before the trust changed: [changed] checks when it ends.
     */
    fun trusted(state: CargoLoad): Boolean {
        last = state
        if (state == CargoLoad.Loading) waiting = true
        return state == CargoLoad.Untrusted || state == CargoLoad.NotLoaded
    }

    /**
     * The root's state changed: loads once more if a load that ran when the trust changed was refused, or if the root
     * went from no cargo back to not loaded (a Retry or a new cargo path anywhere).
     */
    fun changed(state: CargoLoad): Boolean {
        val retried = last == CargoLoad.NoToolchain && state == CargoLoad.NotLoaded
        last = state
        if (retried) return true
        if (!waiting || state == CargoLoad.Loading) return false
        waiting = false
        return state == CargoLoad.Untrusted
    }
}
