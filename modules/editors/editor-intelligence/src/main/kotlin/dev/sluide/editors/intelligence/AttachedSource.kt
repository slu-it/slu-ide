package dev.sluide.editors.intelligence

import javafx.scene.control.MenuItem

/**
 * What an in-process source (diagnostics, ADR 0196; key paths, ADR 0197; formats, ADR 0198; symbols, ADR 0201; hover
 * and status, ADR 0145 amendment) adds to one editor, until closed.
 * [fileChanged]: the editor's file was renamed and the same source still applies, so what shows was made for the old
 * name (a source may read the name, as JSON's dialect from the extension) and the source runs again.
 */
internal interface AttachedSource : AutoCloseable {
    fun fileChanged()

    /** The items the editor's context menu shows while this is attached (a diagnostics source's quick fixes). */
    fun menuItems(): List<MenuItem>

    /**
     * The source's answers may differ for the same text and name now ([CodeIntelligence.refreshSources]): it runs again
     * at once. Nothing by default (key paths, formats).
     */
    fun refresh() {}
}

/** What a status source adds to one editor: its status bar item, which [keepLast] puts after the others again. */
internal interface AttachedStatus : AttachedSource {
    /** Moves the status item to the end of the status bar, behind an item added since (the key path crumbs). */
    fun keepLast()
}

/** What a symbol source adds to one editor (ADR 0201): its context menu items act at the right-click's place. */
internal interface AttachedSymbols : AttachedSource {
    /** The items the editor's context menu shows for a right-click at [offset]. */
    fun menuItems(offset: Int): List<MenuItem>
}
