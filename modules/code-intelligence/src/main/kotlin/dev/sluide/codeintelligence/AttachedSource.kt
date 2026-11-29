package dev.sluide.codeintelligence

import javafx.scene.control.MenuItem

/**
 * What an in-process source (diagnostics, ADR 0196; key paths, ADR 0197; formats, ADR 0198; hover, ADR 0145
 * amendment) adds to one editor, until closed.
 * [fileChanged]: the editor's file was renamed and the same source still applies, so what shows was made for the old
 * name (a source may read the name, as JSON's dialect from the extension) and the source runs again.
 */
internal interface AttachedSource : AutoCloseable {
    fun fileChanged()

    /** The items the editor's context menu shows while this is attached (a diagnostics source's quick fixes). */
    fun menuItems(): List<MenuItem>
}
