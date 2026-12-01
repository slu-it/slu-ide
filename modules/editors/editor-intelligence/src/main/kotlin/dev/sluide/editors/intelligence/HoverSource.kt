package dev.sluide.editors.intelligence

import java.nio.file.Path

/**
 * What the hover popup shows about a place in the text of an editor no language server serves (ADR 0145 amendment):
 * a section after the diagnostics' section, on the mouse's rest and on F1. Registered with
 * [CodeIntelligence.addHoverSource].
 */
fun interface HoverSource {
    /**
     * Markdown about [offset] (a whole-document UTF-16 offset into [text]), `null` for nothing. Off the FX thread on a
     * snapshot of the editor's text; returns early (any result) once [cancelled] is true: the mouse moved on, the text
     * changed.
     */
    fun hover(
        file: Path,
        text: String,
        offset: Int,
        cancelled: () -> Boolean,
    ): String?
}
