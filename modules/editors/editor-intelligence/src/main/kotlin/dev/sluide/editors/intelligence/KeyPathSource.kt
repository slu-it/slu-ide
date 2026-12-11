package dev.sluide.editors.intelligence

import java.nio.file.Path

/**
 * The key paths of a structured text (JSON, YAML) for editors no language server serves (ADR 0197): the path of the
 * value at the caret in the status line, with crumbs that jump to its ancestors. Registered with
 * [CodeIntelligence.addKeyPathSource]; asked once when an editor attaches, then after each change with a delay that
 * grows with the text, at most once at a time per editor.
 */
fun interface KeyPathSource {
    /** Off the FX thread on a snapshot; returns early (any result) once [cancelled] is true. */
    fun index(
        file: Path,
        text: String,
        cancelled: () -> Boolean,
    ): KeyPathLookup?
}

/**
 * The index a [KeyPathSource] built of one text: immutable, its offsets whole-document UTF-16 offsets into that text.
 * Queried on the FX thread, so each query is fast (a search, not a parse).
 */
interface KeyPathLookup {
    /** The place of the innermost node at [offset], ends included; `null` where none is (blank text, after an error). */
    fun at(offset: Int): KeyPathPlace?

    /** Where [query] (a path in one of the source's notations) leads in the document that holds [near]. */
    fun find(
        query: String,
        near: Int,
    ): KeyPathTarget
}

/**
 * The path of one node: [prefix] before the crumbs (`doc 2`, `line 3`; `null` for none), the [crumbs] from the
 * outermost, the [copies] of the path in the source's notations (the first is the default) and a [tooltip] (the full
 * path) for the status item, if any.
 */
data class KeyPathPlace(
    val prefix: String?,
    val crumbs: List<KeyPathCrumb>,
    val copies: List<KeyPathCopy>,
    val tooltip: String?,
)

/** One segment of a path as shown ([label]) and the [offset] a click on it jumps to (its key, else its value). */
data class KeyPathCrumb(
    val label: String,
    val offset: Int,
)

/** The path in one notation: [label] (`jq / yq`) and [text], or why it cannot be written ([disabledReason]). */
data class KeyPathCopy(
    val label: String,
    val text: String?,
    val disabledReason: String? = null,
)

/** Where a [KeyPathLookup.find] query leads. */
sealed interface KeyPathTarget {
    /** The node's key for a member, else its value start. */
    data class Found(
        val offset: Int,
    ) : KeyPathTarget

    /** Nowhere: [message] says why, e.g. the first segment without a match. */
    data class NotFound(
        val message: String,
    ) : KeyPathTarget
}
