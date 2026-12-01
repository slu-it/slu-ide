package dev.sluide.editors.core.code

import dev.sluide.editors.core.SyntaxHighlighter
import org.fxmisc.richtext.CodeArea
import org.fxmisc.richtext.model.StyleSpans

/**
 * The styles of a code view's [area], from the bottom up: the tokens of [highlighter] (none without one), the matches
 * of [findBar] and the extensions' overlay [layers]. [highlight] styles a text at once, [restyle] is what background
 * highlighting ([BackgroundHighlighting]) adds to its token styles. FX thread.
 */
internal class CodeViewStyles(
    private val area: CodeArea,
    private val highlighter: SyntaxHighlighter?,
    private val findBar: FindBar,
    private val layers: OverlayLayers,
) {
    /** Highlights [text], the area's text, at once, with everything that goes over the tokens. */
    fun highlight(text: String) {
        if (text.isNotEmpty() && highlighter != null) {
            area.restyleKeepingView(0, restyle(codeStyleSpans(text, highlighter)))
        }
    }

    /** [spans], the token styles of the text, with the find bar's matches and the overlay layers added. */
    fun restyle(spans: StyleSpans<Collection<String>>): StyleSpans<Collection<String>> =
        layers.applyTo(findBar.overlay(spans))
}
