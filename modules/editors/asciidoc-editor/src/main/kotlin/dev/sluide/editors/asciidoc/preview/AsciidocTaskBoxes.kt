package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.editing.parseListLine
import dev.sluide.editors.markupediting.DocLine
import dev.sluide.editors.markupediting.splitLines
import dev.sluide.editors.preview.TaskBox
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

/**
 * The task boxes of the AsciiDoc preview (ADR 0214): [show] turns the markers Asciidoctor writes before the text of a
 * checklist item into the `disabled` checkboxes a click on the page flips, [at] finds the box in the source.
 */
internal object AsciidocTaskBoxes {
    private const val CHECKED_GLYPH = '✓'
    private const val UNCHECKED_GLYPH = '❏'

    /**
     * Replaces the marker that starts the first paragraph of an item of a `ul.checklist` in [body], the page of [text],
     * by a `disabled` checkbox, only if the item's own line (`data-line`) has a [box][at] of the state the marker
     * shows: the glyph `✓`/`❏` (the default), the font icon (`icons=font`) or the enabled input of an `%interactive`
     * list. So a box shows exactly where a click can flip it: an item from an `include::` (its line is the include
     * line), a bullet our parser does not know (`•`, `******`) and a glyph typed into an item keep what Asciidoctor
     * wrote; in an `%interactive` list they keep a disabled box that does nothing. The text after the marker stays.
     * Boxes only in the preview's page: the export keeps Asciidoctor's markers.
     */
    fun show(
        body: Element,
        text: String,
    ) {
        // An enabled box would flip itself in the page, whether or not a click can reach the source.
        body.select("ul.checklist > li > p:first-child > input[type=checkbox]").forEach { it.attr("disabled", true) }
        // Split once: a page can hold thousands of items.
        val lines = splitLines(text)
        for (paragraph in body.select("ul.checklist > li > p:first-child")) {
            val line = paragraph.parent()?.attr("data-line")?.toIntOrNull() ?: continue
            val checked = at(text, lines, line)?.checked ?: continue
            when (val marker = paragraph.childNodes().firstOrNull()) {
                is TextNode -> glyphBox(marker, checked)
                is Element -> elementBox(marker, checked)
            }
        }
    }

    private fun glyphBox(
        marker: TextNode,
        checked: Boolean,
    ) {
        val text = marker.wholeText
        if (!text.startsWith(if (checked) CHECKED_GLYPH else UNCHECKED_GLYPH)) return
        marker.before(box(checked))
        marker.text(text.substring(1))
    }

    private fun elementBox(
        marker: Element,
        checked: Boolean,
    ) {
        if (marker.`is`(if (checked) "i.fa.fa-check-square-o" else "i.fa.fa-square-o")) {
            marker.replaceWith(box(checked))
        }
    }

    private fun box(checked: Boolean): Element {
        val box = Element("input").attr("type", "checkbox")
        if (checked) box.attr("checked", true)
        return box.attr("disabled", true)
    }

    /**
     * The box of the checklist item that starts on [line] (0-based) of [text]: `[ ]`, `[x]` or `[*]` and a space,
     * behind a `*`..`*****` or `-` marker, as Asciidoctor reads a checklist; null for any other line, numbered items
     * included, and for a line beyond the text. A line inside a delimited block (a listing that holds `* [ ] a`) is not
     * told apart: the page renders no box there, so it never names that line.
     */
    fun at(
        text: String,
        line: Int,
    ): TaskBox? = at(text, splitLines(text), line)

    /** [at] with the [lines] of [text] already split. */
    private fun at(
        text: String,
        lines: List<DocLine>,
        line: Int,
    ): TaskBox? {
        val range = lines.getOrNull(line) ?: return null
        val parsed = parseListLine(range.of(text))
        if (!parsed.isBullet || parsed.box == null || !parsed.boxGap.startsWith(' ')) return null
        val start = range.start + parsed.boxStart
        return TaskBox(start, start + parsed.box.length, parsed.box[1] != ' ')
    }
}
