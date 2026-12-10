package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.preview.Heading

/**
 * The section titles of AsciiDoc text for the table of contents ([dev.sluide.editors.preview.TableOfContents]), read
 * by a scanner on the FX thread without the engine, in one pass over the text, by Asciidoctor 2.0's rules (its
 * `parser.rb`):
 * - a title is a line that starts with one to six `=` (the document title is level 1) or Markdown's `#`, then a blank
 *   and its text, or a line of text underlined with `=`, `-`, `~`, `^` or `+` (levels 1 to 5) of about its length;
 * - a title starts a block: a line right after a paragraph line is more of the paragraph; block metadata (an anchor
 *   `[[id]]`, a block title `.Title`, an attribute entry `:name: value`, a block attribute line) does not end the start
 *   of a block, and preprocessor directives (`ifdef::`, `ifndef::`, `ifeval::`, `endif::`) are no lines at all;
 * - lines inside delimited blocks are none: a block runs to the first line equal to its delimiter, nested or not
 *   (Asciidoctor tracks no nesting), a fence to the first bare fence;
 * - `[discrete]` headings count too, since Asciidoctor renders them.
 */
internal object AsciidocOutline {
    /** Every title of [text] in document order with its 0-based line. */
    fun headings(text: String): List<Heading> {
        val scan = Scan()
        text.lineSequence().forEachIndexed { line, content -> scan.read(content.trimEnd(), line) }
        return scan.found
    }

    private class Scan {
        val found = mutableListOf<Heading>()

        /** The delimiter of the block the scanner is in; the first line equal to it closes the block. */
        private var open: String? = null

        /** Whether the last line was paragraph text, which the next line continues. */
        private var inParagraph = false

        /** The last line when it may be the text of an underlined title, and its index. */
        private var candidate: String? = null
        private var candidateLine = 0

        fun read(
            content: String,
            line: Int,
        ) {
            // Asciidoctor's preprocessor takes these lines out before the parser reads the text.
            if (DIRECTIVE.matches(content)) return
            val underlined =
                candidate?.let { text ->
                    underlineLevel(text, content)?.let { Heading(it, plain(text), candidateLine) }
                }
            candidate = null
            val delimiter = delimiterOf(content)
            when {
                open != null -> {
                    if (content == open) open = null
                }

                underlined != null -> {
                    found += underlined
                    inParagraph = false
                }

                delimiter != null -> {
                    open = delimiter
                    inParagraph = false
                }

                content.isEmpty() -> {
                    inParagraph = false
                }

                // A comment line goes, also from inside a paragraph, and leaves the scanner where it was.
                content.startsWith("//") && !content.startsWith("///") -> {}

                // A block attribute line ends a paragraph and belongs to the block after it.
                ATTRIBUTE_LINE.matches(content) -> {
                    inParagraph = false
                }

                // Block metadata: at a block start, the block after it still starts one; in a paragraph, it is more of
                // the paragraph, which this leaves as it is too.
                METADATA.matches(content) -> {}

                !inParagraph && titleOf(content, line)?.also(found::add) != null -> {}

                else -> {
                    // The text an underline may make a title of, as Asciidoctor's `SetextSectionTitleRx`.
                    if (!inParagraph && !content.startsWith(".") && content.any(Char::isLetterOrDigit)) {
                        candidate = content
                        candidateLine = line
                    }
                    inParagraph = true
                }
            }
        }
    }

    /**
     * The delimiter [line] opens a block with, or null, as Asciidoctor's `is_delimited_block?` reads it: four or more
     * of one of `-.=*_+/`, an open block's `--`, a table's `|===` (also `,===`, `:===` and `!===`), or three
     * backticks and a language (a fence, which a bare one closes).
     */
    private fun delimiterOf(line: String): String? =
        when {
            line.startsWith("```") && !line.startsWith("````") -> FENCE
            line == "--" || isRepeated(line) || isTable(line) -> line
            else -> null
        }

    private fun isRepeated(line: String) = line.length >= 4 && line[0] in BLOCK_CHARACTERS && line.all { it == line[0] }

    private fun isTable(line: String) =
        line.length >= 4 && line[0] in TABLE_CHARACTERS && line.substring(1).all { it == '=' }

    /**
     * The level of the title [text] when [underline] underlines it (Asciidoctor's `setext_section_title?`): one
     * character of `=-~^+` repeated, its length in characters less than two off the text's. The syntax highlighter
     * reads the same rule in `AsciidocLines.underlineLevel` (highlight package), on offsets instead of lines.
     */
    private fun underlineLevel(
        text: String,
        underline: String,
    ): Int? {
        val level = UNDERLINES.indexOf(underline.firstOrNull() ?: return null) + 1
        if (level == 0 || underline.any { it != underline[0] }) return null
        val difference = text.codePointCount(0, text.length) - underline.length
        return if (difference in -1..1) level else null
    }

    private fun titleOf(
        content: String,
        line: Int,
    ): Heading? {
        // The caller passes no empty line.
        val marker = content[0]
        if (marker != '=' && marker != '#') return null
        val level = content.takeWhile { it == marker }.length
        if (level > 6 || level == content.length || !content[level].isWhitespace()) return null
        var rest = content.substring(level)
        // A closing run is the opening markers again after a blank and some text; `== x=` keeps its `=`, `== ==` is
        // the title "==". The rest starts with a blank, so a closing run leaves a character before it.
        val closing = content.substring(0, level)
        val kept = rest.dropLast(level)
        if (rest.endsWith(closing) && rest[kept.length - 1].isWhitespace() && kept.isNotBlank()) rest = kept
        val text = plain(rest.trim())
        return if (text.isEmpty()) null else Heading(level, text, line)
    }

    /**
     * [title] without its inline marks of bold, italic, monospace and highlight: unconstrained pairs (`**un**bold`)
     * anywhere, constrained ones (`*bold*`) only at word boundaries, so `C#` and `snake_case` keep theirs.
     */
    private fun plain(title: String): String = withoutConstrained(UNCONSTRAINED.replace(title, "$2")).trim()

    /**
     * [text] without its constrained pairs, as Asciidoctor's constrained quote patterns read them: the opening mark not
     * after a word character or one of `;:}`, a text that neither starts nor ends with a blank, the closing mark not
     * before a word character. One pass with the next possible closing per mark looked up, so a line of unclosed marks
     * takes linear time.
     */
    private fun withoutConstrained(text: String): String {
        val closings = MARKS.associateWith { mark -> closingsOf(text, mark) }
        val plain = StringBuilder()
        var at = 0
        while (at < text.length) {
            val next = closings[text[at]]
            val close = if (next != null && opens(text, at)) next[at + 2] else -1
            if (close == -1) {
                plain.append(text[at])
                at++
            } else {
                plain.append(text, at + 1, close)
                at = close + 1
            }
        }
        return plain.toString()
    }

    private fun opens(
        text: String,
        at: Int,
    ) = (at == 0 || !(isWord(text[at - 1]) || text[at - 1] in ";:}")) &&
        at + 1 < text.length && !text[at + 1].isWhitespace()

    /** For each index, the first index from there on where [mark] can close a pair, or -1. */
    private fun closingsOf(
        text: String,
        mark: Char,
    ): IntArray {
        val next = IntArray(text.length + 1) { -1 }
        for (at in text.length - 1 downTo 1) {
            val closes =
                text[at] == mark && !text[at - 1].isWhitespace() &&
                    (at + 1 == text.length || !isWord(text[at + 1]))
            next[at] = if (closes) at else next[at + 1]
        }
        return next
    }

    private fun isWord(character: Char) = character.isLetterOrDigit() || character == '_'

    private const val FENCE = "```"

    private const val BLOCK_CHARACTERS = "-.=*_+/"

    private const val TABLE_CHARACTERS = "|,:!"

    private const val UNDERLINES = "=-~^+"

    /** A block attribute line, `[discrete]` or `[source,kotlin]`, as Asciidoctor's `BlockAttributeLineRx`. */
    private val ATTRIBUTE_LINE = Regex("""\[(?:|[\p{L}\p{N}_.#%{,"'].*)]""")

    /**
     * Block metadata other than an attribute line: a block anchor, a block title and an attribute entry, as
     * Asciidoctor's `BlockAnchorRx`, `BlockTitleRx` and `AttributeEntryRx`.
     */
    private val METADATA =
        Regex("""\[\[(?:|[\p{L}_:][\p{L}\p{N}_:.-]*(?:, *.+)?)]]|\.\.?[^ \t.].*|:!?[\p{L}\p{N}_][^:]*:(?:[ \t]+.*)?""")

    /** A preprocessor conditional, as Asciidoctor's `ConditionalDirectiveRx` (an escaped one is text). */
    private val DIRECTIVE = Regex("""(?:ifdef|ifndef|ifeval|endif)::\S*\[.*]""")

    private val UNCONSTRAINED = Regex("""(\*\*|__|``|##)(.+?)\1""")

    private const val MARKS = "*_`#"
}

/**
 * Matches what asks for STEM: the attribute `:stem:` set, an inline `stem:[`, `latexmath:[` or `asciimath:[`, or a
 * block of the style `[stem]`, `[latexmath]` or `[asciimath]`.
 */
private val STEM = Regex("""(?m)^:stem:|(?:stem|latexmath|asciimath):\[|^\[(?:stem|latexmath|asciimath)[],#.%]""")

/** Why the preview of [text] shows STEM formulas as their source (no STEM this round, the user decided), or null. */
internal fun stemLimitation(text: String): String? =
    if (STEM.containsMatchIn(text)) "STEM formulas are shown as source text" else null
