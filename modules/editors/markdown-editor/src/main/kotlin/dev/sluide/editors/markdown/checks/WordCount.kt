package dev.sluide.editors.markdown.checks

import dev.sluide.editors.markdown.FrontMatterBlock
import dev.sluide.editors.markdown.MarkdownRenderer
import dev.sluide.editors.markdown.MathBlock
import dev.sluide.editors.markdown.MathInline
import dev.sluide.editors.markdown.Step
import dev.sluide.editors.markdown.walk
import javafx.scene.control.IndexRange
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import java.text.NumberFormat

/** Words a reader gets through in a minute, for the reading time. */
internal const val WORDS_PER_MINUTE = 200

/**
 * The word count of a Markdown document and the label that shows it (ADR 0206). FX-free.
 *
 * Words are counted over the text nodes of the parsed document, so that these are no words: fenced and indented
 * code, code spans, front matter, HTML (blocks and tags, not the text between tags), math, link reference
 * definitions, link destinations, autolinks (`<https://…>` and linkified URLs such as `www.example.com`: links
 * whose source does not start with a bracket) and the alt text of images. Text of emphasis and links continues a word
 * (`**bold**ing` is one), every other node (a table cell, a block, a code span, a line break) ends it.
 *
 * A word is a run of letters, digits and combining marks. Inside a run between two letters or digits, an apostrophe
 * (`'`, `’`) or a hyphen (`-`, U+2010, U+2011) continues the word (`don't`, `well-known`), and between two digits so
 * do `.` and `,` (`1,234.56`); an underscore ends it. Every Han ideograph is a word of its own and ends a run; kana and
 * Hangul count like other letters (their words are separated by spaces or not at all).
 */
internal object WordCount {
    /** The words of [markdown]; with [frontMatter], a block of front matter at its start is skipped. */
    fun words(
        markdown: String,
        frontMatter: Boolean = true,
    ): Int {
        val flow = StringBuilder()
        MarkdownRenderer.parse(markdown, frontMatter, inlines = true).walk { node ->
            when (node) {
                is Text -> {
                    flow.append(node.literal)
                    Step.OVER
                }

                is Emphasis, is StrongEmphasis, is Strikethrough -> {
                    Step.INTO
                }

                is Link -> {
                    if (!isWritten(node, markdown)) {
                        flow.append(' ')
                        Step.OVER
                    } else {
                        Step.INTO
                    }
                }

                is FencedCodeBlock, is IndentedCodeBlock, is HtmlBlock, is FrontMatterBlock,
                is LinkReferenceDefinition, is MathBlock, is MathInline, is Code, is HtmlInline, is Image,
                -> {
                    flow.append(' ')
                    Step.OVER
                }

                is SoftLineBreak, is HardLineBreak -> {
                    flow.append(' ')
                    Step.OVER
                }

                else -> {
                    flow.append(' ')
                    Step.INTO
                }
            }
        }
        return countWords(flow)
    }

    /**
     * The words of the [selection] of [text], counted as a Markdown fragment of its own (its markup and link
     * destinations are no words, and it has no front matter); none without a selection. The range is clamped to [text].
     */
    fun selectedWords(
        text: String,
        selection: IndexRange,
    ): Int? {
        if (selection.length == 0) return null
        val start = selection.start.coerceIn(0, text.length)
        val end = selection.end.coerceIn(start, text.length)
        return words(text.substring(start, end), frontMatter = false)
    }

    /**
     * Whether [link] is written as a link, `[text](…)` or `[text][ref]`: its source starts with a bracket. An autolink
     * (`<https://…>`) and a linkified URL or address (`https://…`, `www.…`, `me@example.com`) do not, and have no source
     * span at all when the parser gives none.
     */
    private fun isWritten(
        link: Link,
        markdown: String,
    ): Boolean = sourceStart(link)?.let { markdown.getOrNull(it) == '[' } == true

    /** The label of the status item: "1,234 words · 7 min" or, with [selected] words selected, "56 of 1,234 words". */
    fun label(
        words: Int,
        selected: Int? = null,
        format: NumberFormat = NumberFormat.getIntegerInstance(),
    ): String {
        val unit = if (words == 1) "word" else "words"
        val total = "${format.format(words.toLong())} $unit"
        if (selected != null) return "${format.format(selected.toLong())} of $total"
        return when {
            words == 0 -> total
            words < WORDS_PER_MINUTE -> "$total · < 1 min"
            else -> "$total · ${(words + WORDS_PER_MINUTE - 1) / WORDS_PER_MINUTE} min"
        }
    }

    private fun countWords(text: CharSequence): Int {
        var count = 0
        var inWord = false
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            val next = i + Character.charCount(cp)
            when {
                isIdeograph(cp) -> {
                    count++
                    inWord = false
                }

                isWordPart(cp) -> {
                    if (!inWord) count++
                    inWord = true
                }

                inWord && continuesWord(text, i, cp, next) -> {}

                else -> {
                    inWord = false
                }
            }
            i = next
        }
        return count
    }

    /** Whether [cp] at [at], inside a word, joins the letters or digits around it. */
    private fun continuesWord(
        text: CharSequence,
        at: Int,
        cp: Int,
        next: Int,
    ): Boolean {
        if (next >= text.length) return false
        val after = Character.codePointAt(text, next)
        if (!isWordPart(after) || isIdeograph(after)) return false
        val before = Character.codePointBefore(text, at)
        return when (cp) {
            '\''.code, '’'.code, '-'.code, 0x2010, 0x2011 -> {
                true
            }

            '.'.code, ','.code -> {
                Character.isDigit(before) && Character.isDigit(after)
            }

            else -> {
                false
            }
        }
    }

    private fun isIdeograph(cp: Int) = Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN

    private fun isWordPart(cp: Int): Boolean =
        Character.isLetterOrDigit(cp) ||
            when (Character.getType(cp).toByte()) {
                Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
                else -> false
            }
}
