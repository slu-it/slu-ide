package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.isUrl
import javafx.scene.control.IndexRange

/**
 * Makes the selection a link (ADR 0212): with a [url] `url[selection]`, the caret behind the `]`; without (null)
 * `link:[selection]` with the caret after `link:`, where a path is typed. A selection that is itself a URL becomes
 * `url[]` with the caret in the brackets, whatever [url] is. An empty selection gives `url[]` with the caret in the
 * brackets, or `link:[]`. A `]` in the text is written `\]`.
 */
internal fun insertLink(
    text: String,
    selection: IndexRange,
    url: String?,
): TextChange {
    val start = selection.start
    val end = selection.end
    val selected = text.substring(start, end)
    if (selection.length > 0 && isUrl(selected)) {
        val caret = end + 1
        return TextChange(listOf(OffsetEdit(end, end, "[]")), IndexRange(caret, caret))
    }
    val label = selected.replace("]", "\\]")
    if (url == null) {
        val caret = start + "link:".length
        return TextChange(listOf(OffsetEdit(start, end, "link:[$label]")), IndexRange(caret, caret))
    }
    val written = "$url[$label]"
    val caret = if (selection.length == 0) start + url.length + 1 else start + written.length
    return TextChange(listOf(OffsetEdit(start, end, written)), IndexRange(caret, caret))
}
