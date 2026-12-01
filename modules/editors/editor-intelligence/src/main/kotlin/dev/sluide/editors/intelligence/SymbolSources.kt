package dev.sluide.editors.intelligence

import java.nio.file.Path

/** A registered symbol source; told apart by identity, so one source may be added twice. */
internal class SymbolSourceEntry(
    val appliesTo: (Path) -> Boolean,
    val source: SymbolSource,
)

/**
 * The window's symbol sources in the order registered (ADR 0201); [changed] is told after each one is added or
 * removed, so the editors attach the one that applies now. FX thread.
 */
internal class SymbolSources(
    private val changed: () -> Unit,
) {
    private val entries = mutableListOf<SymbolSourceEntry>()

    /** Registers [source] for the files it [appliesTo] until the handle is closed. */
    fun add(
        appliesTo: (Path) -> Boolean,
        source: SymbolSource,
    ): AutoCloseable {
        val entry = SymbolSourceEntry(appliesTo, source)
        entries += entry
        changed()
        return AutoCloseable {
            entries -= entry
            changed()
        }
    }

    /** The source of the editors of [file]: the first registered that applies to it. */
    fun sourceFor(file: Path): SymbolSourceEntry? = entries.firstOrNull { it.appliesTo(file) }
}

/**
 * Gives editors whose file [appliesTo] (and that no language server serves) the symbols of [source] (ADR 0201): Go to
 * Definition, Find Usages, the occurrences at the caret and Rename, with their keys, the Shortcut+click link, the
 * context menu items and the Navigate menu's items, until the handle is closed. The first registered that applies
 * wins. FX thread.
 */
fun CodeIntelligence.addSymbolSource(
    appliesTo: (Path) -> Boolean,
    source: SymbolSource,
): AutoCloseable = symbolSources.add(appliesTo, source)
