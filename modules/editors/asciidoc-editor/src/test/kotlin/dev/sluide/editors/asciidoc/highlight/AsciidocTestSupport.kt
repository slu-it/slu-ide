package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.highlight.Highlighted
import kotlin.test.assertEquals

/** [text] highlighted as AsciiDoc; the languages of its source blocks are looked up in [languages]. */
internal fun adoc(
    text: String,
    languages: (String) -> SyntaxHighlighter? = { null },
) = Highlighted(text, AsciidocHighlighter(languages))

/** The [occurrence]th [snippet] has no style at all. */
internal fun Highlighted.assertUnstyled(
    snippet: String,
    occurrence: Int = 0,
) = assertEquals(emptySet(), stylesOf(snippet, occurrence), "$snippet (#$occurrence)")

/** No span of [style] anywhere in the text. */
internal fun Highlighted.assertNoStyle(style: TokenStyle) =
    assertEquals(emptyList(), spans.filter { it.style == style }, "spans of $style")
