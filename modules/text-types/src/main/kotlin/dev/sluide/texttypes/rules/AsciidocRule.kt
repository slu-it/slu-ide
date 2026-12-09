package dev.sluide.texttypes.rules

import dev.sluide.texttypes.TextTypeSource
import dev.sluide.texttypes.TextTypes
import dev.sluide.texttypes.TypeScore

/**
 * AsciiDoc by how many kinds of its syntax appear, scored like [MarkdownRule]: the document title on the first
 * non-blank line, attribute entries (`:name: value`), section titles, block attribute lines, admonition paragraphs,
 * macros, list markers, and a delimited block (`----`, `====`, `****`, `____`, `....`, `++++`, `////`, `|===`) that
 * the same line closes (worth two, but only next to another kind: banners and test reports have such pairs). One kind
 * is not enough (`* item` is also Markdown).
 *
 * Markdown stays Markdown: a fence, a Markdown link or a `#` heading outside a delimited block (inside one it is a
 * code comment) rule AsciiDoc out. A delimiter line under a text line is a setext heading, and one followed by a
 * blank line a thematic break: neither opens a block. Attribute entries have lower-case names and a value; without
 * one only the common switches (`:toc:`) and the unset forms count, so `:tada:` and Org drawers do not.
 */
internal object AsciidocRule : TextTypeSource {
    private const val TWO_KINDS = 60
    private const val THREE_KINDS = 80
    private const val FOUR_KINDS = 90
    private const val BLOCK_WEIGHT = 2

    private val fence = Regex("""^[ \t]{0,3}(?:```|~~~)""", RegexOption.MULTILINE)
    private val markdownLink = Signal("""(?<![\w\])])!?\[[^\[\]\n]++]\([^()\s]++\)""", 1)
    private val atxHeading = Regex("""^#{1,6}[ \t]++\S""")
    private val delimiter = Regex("""-{4,}|={4,}|\*{4,}|_{4,}|\.{4,}|\+{4,}|/{4,}|\|={3,}""")

    private val kinds =
        listOf(
            Signal("""\A\s*+=[ \t]++[^\s=]""", 1),
            Signal(
                """^:(?:!?[a-z0-9_][a-z0-9_-]*+!?:[ \t]++\S[^\r\n]*+$""" +
                    """|(?:![a-z0-9_][a-z0-9_-]*+|[a-z0-9_][a-z0-9_-]*+!|toc|sectnums|sectanchors|sectlinks""" +
                    """|experimental|hardbreaks|nofooter|noheader|notitle|showtitle|stem|linkattrs):[ \t]*+$)""",
                1,
            ),
            Signal("""^={2,6}[ \t]++\S""", 1),
            Signal(
                """^\[(?:source|quote|verse|listing|literal|example|sidebar|abstract|partintro|cols|options""" +
                    """|NOTE|TIP|IMPORTANT|WARNING|CAUTION|%[\w-]+|\.[\w-]+|#[\w-]+)\b[^\]\n]*+]$""",
                1,
            ),
            Signal("""^\[\[[\w:.-]+(?:,[^\]\n]*+)?]]$""", 1),
            Signal("""^(?:NOTE|TIP|IMPORTANT|WARNING|CAUTION):[ \t]++\S""", 1),
            Signal("""^(?:include|image)::[^\s\[]++\[""", 1),
            // Only at the start of a run of non-space chars, after at most one `(`: a start at every `link:` or `(`
            // of a long repetition would rescan the rest of the run each time.
            Signal("""(?<![^\s])\(?+(?:(?:xref|link):[^\s\[]++|https?://[^\s\[\]]++)\[[^\]\n]*+]""", 1),
            // `.. name::` is a reStructuredText directive, not a list marker.
            Signal("""^(?:\*{1,5}|\.|\.\.(?![ \t]++[\w-]++::))[ \t]++\S""", 1),
        )

    override fun scores(text: String): List<TypeScore> {
        if (fence.containsMatchIn(text) || markdownLink.foundIn(text)) return emptyList()
        val blocks = scanBlocks(text)
        if (blocks.headingOutside) return emptyList()
        val kindsFound = weigh(text, kinds)
        if (kindsFound == 0) return emptyList()
        val found = kindsFound + if (blocks.closed) BLOCK_WEIGHT else 0
        val score =
            when {
                found >= 4 -> FOUR_KINDS
                found == 3 -> THREE_KINDS
                found == 2 -> TWO_KINDS
                else -> return emptyList()
            }
        return listOf(TypeScore(TextTypes.ASCIIDOC, score))
    }

    private class Blocks(
        val closed: Boolean,
        val headingOutside: Boolean,
    )

    private fun scanBlocks(text: String): Blocks {
        var open: String? = null
        var closed = false
        var headingOutside = false
        var headingInOpen = false
        val lines = text.lines().map(String::trimEnd)
        for ((index, line) in lines.withIndex()) {
            val opened = open
            if (opened == null) {
                if (delimiter.matches(line) && opensBlock(lines.getOrNull(index - 1), lines.getOrNull(index + 1))) {
                    open = line
                } else if (atxHeading.containsMatchIn(line)) {
                    headingOutside = true
                }
            } else if (line == opened) {
                closed = true
                headingInOpen = false
                open = null
            } else if (atxHeading.containsMatchIn(line)) {
                headingInOpen = true
            }
        }
        return Blocks(closed, headingOutside || headingInOpen)
    }

    /**
     * A delimiter line opens a block when its content follows directly and it comes after a blank line, a block
     * attribute line, a block title (`.Title`) or a comment.
     */
    private fun opensBlock(
        previous: String?,
        next: String?,
    ): Boolean = next?.isNotBlank() == true && startsBlock(previous)

    private fun startsBlock(previous: String?): Boolean =
        previous == null ||
            previous.isBlank() ||
            previous.startsWith("[") ||
            previous.startsWith("//") ||
            (previous.length > 1 && previous[0] == '.' && !previous[1].isWhitespace() && previous[1] != '.')
}
