package dev.sluide.editors.intelligence

import java.nio.file.Path

/** A registered format source; told apart by identity, so one source may be added twice. */
internal class FormatSourceEntry(
    val appliesTo: (Path) -> Boolean,
    val source: FormatSource,
)

/**
 * The window's format sources in the order registered (ADR 0198); [changed] is told after each one is added or
 * removed, so the editors attach the one that applies now. FX thread.
 */
internal class FormatSources(
    private val changed: () -> Unit,
) {
    private val entries = mutableListOf<FormatSourceEntry>()

    /** Registers [source] for the files it [appliesTo] until the handle is closed. */
    fun add(
        appliesTo: (Path) -> Boolean,
        source: FormatSource,
    ): AutoCloseable {
        val entry = FormatSourceEntry(appliesTo, source)
        entries += entry
        changed()
        return AutoCloseable {
            entries -= entry
            changed()
        }
    }

    /** The source of the editors of [file]: the first registered that applies to it. */
    fun sourceFor(file: Path): FormatSourceEntry? = entries.firstOrNull { it.appliesTo(file) }
}
