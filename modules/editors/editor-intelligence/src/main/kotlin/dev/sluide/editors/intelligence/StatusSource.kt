package dev.sluide.editors.intelligence

import dev.sluide.editors.core.ExtensibleCodeEditor
import java.nio.file.Path

/**
 * A status of the text of an editor no language server serves (ADR 0145 amendment), such as the schema that applies:
 * a label in the editor's status line before its metrics (ADR 0213), with a menu of actions, and an optional banner
 * above the text.
 * Registered with [CodeIntelligence.addStatusSource]; asked once when an editor attaches, then after each change with
 * the delay of the key paths, at most once at a time per editor.
 */
interface StatusSource {
    /** Off the FX thread on a snapshot, after the key-path delay; returns early once [cancelled]; `null` hides the item. */
    fun status(
        file: Path,
        text: String,
        cancelled: () -> Boolean,
    ): SourceStatus?
}

/**
 * What a [StatusSource] shows: [label] in the status line, [tooltip] on it, [actions] in the menu a click on it opens,
 * and [banner] above the text (`null`: none).
 */
data class SourceStatus(
    val label: String,
    val tooltip: String?,
    val actions: List<StatusAction>,
    val banner: SourceBanner?,
)

/** One action of a status menu or banner, shown as [label]; [run] is called on the FX thread with the editor. */
data class StatusAction(
    val label: String,
    val run: (ExtensibleCodeEditor) -> Unit,
)

/** A banner above the text with [message] and a button per action. */
data class SourceBanner(
    val message: String,
    val actions: List<StatusAction>,
)
