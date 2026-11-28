package dev.sluide.jsonyaml

/** Reformat for YAML: layout only, comments, scalars, tags, anchors and aliases stay exactly as written. */
object YamlFormat {
    /**
     * Lays out the YAML in [text]: block children one indentation unit ([FormatIndent.size] spaces; YAML never uses
     * tabs) deeper than their parent, `key: value` and `- item` with one space, one-line flow collections with
     * normalized spacing, trailing whitespace and blank-line runs removed. [scope] (the selection) is widened to the
     * smallest node covering it; none means the whole text. [caret] stays on the same character. Null once
     * [cancelled] says true.
     */
    fun reformat(
        text: String,
        indent: FormatIndent,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean = { false },
    ): FormatOutcome? = YamlFormatEngine().reformat(text, indent, scope, caret, cancelled)
}
