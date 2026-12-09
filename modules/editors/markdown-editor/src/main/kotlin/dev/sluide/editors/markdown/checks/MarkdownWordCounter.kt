package dev.sluide.editors.markdown.checks

import dev.sluide.editors.markdown.FrontMatterBlock
import dev.sluide.editors.markdown.MarkdownRenderer
import dev.sluide.editors.markdown.MathBlock
import dev.sluide.editors.markdown.MathInline
import dev.sluide.editors.markdown.Step
import dev.sluide.editors.markdown.walk
import dev.sluide.editors.markupediting.WordCountResult
import dev.sluide.editors.markupediting.WordCounter
import dev.sluide.editors.markupediting.WordRules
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

/**
 * The word count of a Markdown document (ADR 0206, ADR 0211): its commonmark walk and the selection as a fragment; what
 * a word is, is [WordRules]. FX-free.
 *
 * Words are counted over the text nodes of the parsed document, so that these are no words: fenced and indented
 * code, code spans, front matter, HTML (blocks and tags, not the text between tags), math, link reference
 * definitions, link destinations, autolinks (`<https://…>` and linkified URLs such as `www.example.com`: links
 * whose source does not start with a bracket) and the alt text of images. Text of emphasis and links continues a word
 * (`**bold**ing` is one), every other node (a table cell, a block, a code span, a line break) ends it.
 *
 */
internal object MarkdownWordCounter : WordCounter {
    override fun count(
        text: String,
        selection: IndexRange,
    ): WordCountResult = WordCountResult(words(text), selectedWords(text, selection))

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
        return WordRules.count(flow)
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
}
