package dev.sluide.editors.intelligence

import java.nio.file.Path

/** A registered status source; told apart by identity, so one source may be added twice. */
internal class StatusSourceEntry(
    val appliesTo: (Path) -> Boolean,
    val source: StatusSource,
)

/**
 * The window's status sources in the order registered (ADR 0145 amendment); [changed] is told after each one is added
 * or removed, so the editors attach the one that applies now. FX thread.
 */
internal class StatusSources(
    private val changed: () -> Unit,
) {
    private val entries = mutableListOf<StatusSourceEntry>()

    /** Registers [source] for the files it [appliesTo] until the handle is closed. */
    fun add(
        appliesTo: (Path) -> Boolean,
        source: StatusSource,
    ): AutoCloseable {
        val entry = StatusSourceEntry(appliesTo, source)
        entries += entry
        changed()
        return AutoCloseable {
            entries -= entry
            changed()
        }
    }

    /** The source of the editors of [file]: the first registered that applies to it. */
    fun sourceFor(file: Path): StatusSourceEntry? = entries.firstOrNull { it.appliesTo(file) }
}
