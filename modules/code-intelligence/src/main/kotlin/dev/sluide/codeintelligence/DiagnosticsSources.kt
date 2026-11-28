package dev.sluide.codeintelligence

import javafx.scene.control.MenuItem
import java.nio.file.Path

/** A registered diagnostics source; told apart by identity, so one source may be added twice. */
internal class DiagnosticsSourceEntry(
    val appliesTo: (Path) -> Boolean,
    /** Shown as the diagnostics' source in the hover, e.g. `JSON`. */
    val name: String,
    val source: DiagnosticsSource,
)

/**
 * A diagnostics source's findings shown in one editor until closed. [fileChanged]: the editor's file was renamed and
 * the same source still applies, so what shows was found for the old name (a source may read the name, as JSON's
 * dialect from the extension) and the source analyses again.
 */
internal interface AttachedDiagnostics : AutoCloseable {
    fun fileChanged()

    /** The items the editor's context menu shows while this is attached (the source's quick fixes). */
    fun menuItems(): List<MenuItem>
}

/**
 * The window's diagnostics sources in the order registered (ADR 0196); [changed] is told after each one is added or
 * removed, so the editors attach the one that applies now. FX thread.
 */
internal class DiagnosticsSources(
    private val changed: () -> Unit,
) {
    private val entries = mutableListOf<DiagnosticsSourceEntry>()

    /** Registers [source] for the files it [appliesTo] until the handle is closed. */
    fun add(
        appliesTo: (Path) -> Boolean,
        name: String,
        source: DiagnosticsSource,
    ): AutoCloseable {
        val entry = DiagnosticsSourceEntry(appliesTo, name, source)
        entries += entry
        changed()
        return AutoCloseable {
            entries -= entry
            changed()
        }
    }

    /** The source of the editors of [file]: the first registered that applies to it. */
    fun sourceFor(file: Path): DiagnosticsSourceEntry? = entries.firstOrNull { it.appliesTo(file) }
}
