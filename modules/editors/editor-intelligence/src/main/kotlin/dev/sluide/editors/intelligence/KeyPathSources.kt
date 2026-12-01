package dev.sluide.editors.intelligence

import java.nio.file.Path

/** A registered key path source; told apart by identity, so one source may be added twice. */
internal class KeyPathSourceEntry(
    val appliesTo: (Path) -> Boolean,
    /** The format's name in the menu items, `JSON` or `YAML`. */
    val name: String,
    val source: KeyPathSource,
)

/**
 * The window's key path sources in the order registered (ADR 0197); [changed] is told after each one is added or
 * removed, so the editors attach the one that applies now. FX thread.
 */
internal class KeyPathSources(
    private val changed: () -> Unit,
) {
    private val entries = mutableListOf<KeyPathSourceEntry>()

    /** Registers [source] for the files it [appliesTo] until the handle is closed. */
    fun add(
        appliesTo: (Path) -> Boolean,
        name: String,
        source: KeyPathSource,
    ): AutoCloseable {
        val entry = KeyPathSourceEntry(appliesTo, name, source)
        entries += entry
        changed()
        return AutoCloseable {
            entries -= entry
            changed()
        }
    }

    /** The source of the editors of [file]: the first registered that applies to it. */
    fun sourceFor(file: Path): KeyPathSourceEntry? = entries.firstOrNull { it.appliesTo(file) }
}
