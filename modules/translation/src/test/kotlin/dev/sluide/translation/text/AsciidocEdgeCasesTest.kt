package dev.sluide.translation.text

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.assertEquals

/**
 * The edges of the AsciiDoc rules: the text goes through an identity-case "translation" (every sentence in upper
 * case), so what stays lower case was kept, and a kept line that ends a paragraph shows as a line break where a
 * merged paragraph shows a space.
 */
class AsciidocEdgeCasesTest {
    private fun upper(
        text: String,
        markup: Markup = Markup.ASCIIDOC,
    ) = TranslationText.assemble(text, TranslationText.segments(text, markup)) { it.text.uppercase() }

    private fun spans(
        text: String,
        markup: Markup = Markup.ASCIIDOC,
    ) = TranslationText
        .segments(text, markup)
        .filterIsInstance<Segment.Sentence>()
        .flatMap { it.spans }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    fun `the lines keep or translate as the rules say`(
        name: String,
        text: String,
        expected: String,
    ) {
        assertEquals(expected, upper(text), name)
        assertRoundTrip(text, Markup.ASCIIDOC)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("spanCases")
    fun `inline spans are found where the rules say`(
        name: String,
        text: String,
        expected: List<String>,
    ) {
        assertEquals(expected, spans(text), name)
        assertRoundTrip(text, Markup.ASCIIDOC)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("modeCases")
    fun `a URL ends where the mode says`(
        markup: Markup,
        text: String,
        expected: List<String>,
    ) {
        assertEquals(expected, spans(text, markup), "$markup <$text>")
    }

    @Test
    fun `a macro text, an anchor and a cross reference are read up to 500 chars`() {
        // kbd:[ + n chars + ]: the closing bracket may be 500 chars after the opening one.
        assertEquals(listOf("kbd:[" + "a".repeat(499) + "]"), spans("kbd:[" + "a".repeat(499) + "] x"))
        assertEquals(emptyList(), spans("kbd:[" + "a".repeat(500) + "] x"))
        assertEquals(listOf("https://a.b[", "]"), spans("https://a.b[" + "a".repeat(499) + "] x").shorten())
        assertEquals(listOf("https://a.b"), spans("https://a.b[" + "a".repeat(500) + "] x"))
        assertEquals(listOf("[[" + "a".repeat(498) + "]]"), spans("[[" + "a".repeat(498) + "]] x"))
        assertEquals(emptyList(), spans("[[" + "a".repeat(499) + "]] x"))
        assertEquals(listOf("<<" + "a".repeat(498) + ">>"), spans("<<" + "a".repeat(498) + ">> x"))
        assertEquals(emptyList(), spans("<<" + "a".repeat(499) + ">> x"))
    }

    @Test
    fun `macro names and plus runs at their edges`() {
        assertEquals(listOf("a:t[x]", "z:t[x]"), spans("see a:t[x] z:t[x] now"))
        assertEquals(listOf("a0:t[x]", "b9:t[x]", "bz:t[x]"), spans("see a0:t[x] b9:t[x] bz:t[x] now"))
        assertEquals(listOf("b_:t[x]", "b-:t[x]"), spans("see b_:t[x] b-:t[x] now"))
        assertEquals(emptyList(), spans("see aZ:t[x] Za:t[x] now"))
        assertEquals(emptyList(), spans("see http:a[b] https:a[b] now"))
        assertEquals(emptyList(), spans("Compute a+b+c now."))
        assertEquals(listOf("++b++"), spans("a++b++c now"))
        assertEquals(listOf("+a+"), spans("see +a+ now"))
    }

    @Test
    fun `an attribute list is read up to 500 chars`() {
        assertEquals(listOf("[" + "a".repeat(499) + "]"), spans("[" + "a".repeat(499) + "]#x# y"))
        assertEquals(emptyList(), spans("[" + "a".repeat(500) + "]#x# y"))
    }

    @Test
    fun `spans are found far from the start of the stretch`() {
        val far = "x".repeat(600) + " "

        assertEquals(listOf("kbd:[a]"), spans(far + "kbd:[a] y"))
        assertEquals(listOf("link:a[", "]"), spans(far + "link:a[b] y"))
        assertEquals(listOf("https://a.b[", "]"), spans(far + "https://a.b[c] y"))
        assertEquals(listOf("[[a]]"), spans(far + "[[a]] y"))
        assertEquals(listOf("<<a>>"), spans(far + "<<a>> y"))
    }

    @Test
    fun `a description list with semicolons sends term and description apart`() {
        assertEquals(listOf("Term", "d"), sentences("Term;; d", Markup.ASCIIDOC))
        assertEquals(listOf("Term", "d"), sentences("Term:::: d", Markup.ASCIIDOC))
        assertEquals(listOf("Term;;; d"), sentences("Term;;; d", Markup.ASCIIDOC))
    }

    private fun List<String>.shorten() = map { it.take(SHORT) }

    private companion object {
        const val SHORT = 12

        private fun case(
            name: String,
            text: String,
            expected: String,
        ) = Arguments.of(name, text, expected)

        private fun spanCase(
            name: String,
            text: String,
            vararg spans: String,
        ) = Arguments.of(name, text, spans.toList())

        @JvmStatic
        fun modeCases() =
            listOf(
                Arguments.of(Markup.ASCIIDOC, "see https://a.b/c]d now", listOf("https://a.b/c")),
                Arguments.of(Markup.MARKDOWN, "see https://a.b/c]d now", listOf("https://a.b/c")),
                Arguments.of(Markup.PLAIN, "see https://a.b/c]d now", listOf("https://a.b/c]d")),
                Arguments.of(Markup.ASCIIDOC, "see https://a.b[x y] now", listOf("https://a.b[", "]")),
                Arguments.of(Markup.MARKDOWN, "see https://a.b[x] now", listOf("https://a.b[x")),
                Arguments.of(Markup.PLAIN, "see https://a.b[x] now", listOf("https://a.b[x]")),
                Arguments.of(Markup.ASCIIDOC, "see https://a.b[x now", listOf("https://a.b")),
                Arguments.of(Markup.ASCIIDOC, "see https://a.b[=] now", listOf("https://a.b[=]")),
                Arguments.of(Markup.ASCIIDOC, "see https://a.b[] now", listOf("https://a.b[]")),
                Arguments.of(Markup.PLAIN, "see https://a.b<c now", listOf("https://a.b")),
                Arguments.of(Markup.ASCIIDOC, "see https://a.b<c now", listOf("https://a.b")),
                Arguments.of(Markup.PLAIN, "see https://a.b>c now", listOf("https://a.b")),
                Arguments.of(Markup.ASCIIDOC, "see https://a.b>c now", listOf("https://a.b")),
                Arguments.of(Markup.PLAIN, "see https://a.b\"c now", listOf("https://a.b")),
                Arguments.of(Markup.ASCIIDOC, "see https://a.b\"c now", listOf("https://a.b")),
                Arguments.of(Markup.PLAIN, "see {name} and xref:a[b] now", emptyList<String>()),
                Arguments.of(Markup.MARKDOWN, "see {name} and +a+ now", emptyList<String>()),
            )

        @JvmStatic
        fun cases() =
            listOf(
                case("a leading line break", "\nProse here.", "\nPROSE HERE."),
                case("CRLF lines keep their break", "== Title\r\nProse here.\r\n", "== TITLE\r\nPROSE HERE.\r\n"),
                case("a trailing line break", "Prose here.\n", "PROSE HERE.\n"),
                case(
                    "a block macro between two lines stays in the output",
                    "We use the\nmyMacro::x[]\npicture below.",
                    "WE USE THE\nmyMacro::x[]\nPICTURE BELOW.",
                ),
                case("a leading line break before an attribute", "\n:a: b\nProse.", "\n:a: b\nPROSE."),
                case(
                    "CRLF delimiters",
                    "Intro\r\n----\r\ncode.\r\n----\r\nOutro.",
                    "INTRO\r\n----\r\ncode.\r\n----\r\nOUTRO.",
                ),
                case("four equal letters are text", "aaaa", "AAAA"),
                case("a letter and equal signs are text", "a====", "A===="),
                case("a dot item wraps", "Intro\n. item\nmore", "INTRO\n. ITEM MORE"),
                case("two dots item wraps", "Intro\n.. item\nmore", "INTRO\n.. ITEM MORE"),
                case("a letter, a digit and an angle bracket are text", "Intro\na1> b", "INTRO A1> B"),
                case("an unclosed task box at the end of the text", "Intro\n* [x", "INTRO\n* [X"),
                case("a bracket in a word after a marker", "Intro\n* ax] b", "INTRO\n* AX] B"),
                case("a task box missing its bracket", "Intro\n* [x  a", "INTRO\n* [X  A"),
                case("a task box followed by a tab", "Intro\n* [x]\ttext", "INTRO\n* [x]\tTEXT"),
                case("a hard break at the end of the text", "a b +", "A B +"),
                case("a name and two blanks are text", "Intro\n:name  x", "INTRO :NAME  X"),
                case("a spec at the end of the last cell is text", "|===\n|cell 2+\n|===", "|===\n|CELL 2+\n|==="),
                case("a letter at the end of the last cell is text", "|===\n|text a\n|===", "|===\n|TEXT A\n|==="),
                case("a spec after text in a cell after a pipe", "|===\n|x a| y\n|===", "|===\n|X a| Y\n|==="),
                case(
                    "an attribute value goes on over a line",
                    ":long: first \\\nsecond line.\nNext prose.",
                    ":long: first \\\nsecond line.\nNEXT PROSE.",
                ),
                case(
                    "an attribute value goes on over three lines",
                    ":a: x \\\n  y \\\n  z.\nProse.",
                    ":a: x \\\n  y \\\n  z.\nPROSE.",
                ),
                case("a blank line ends an attribute value", ":a: x \\\n\nProse.", ":a: x \\\n\nPROSE."),
                case(
                    "a header attribute value goes on",
                    "= Title\n:a: x \\\ny\n\nBody text.",
                    "= TITLE\n:a: x \\\ny\n\nBODY TEXT.",
                ),
                case(
                    "a blank line after a backslash ends the header",
                    "= Title\n:a: x \\\n\nBody text.",
                    "= TITLE\n:a: x \\\n\nBODY TEXT.",
                ),
                case(
                    "a literal paragraph of three lines",
                    "  a. b\n  c. d\n  e. f\n\nProse.",
                    "  a. b\n  c. d\n  e. f\n\nPROSE.",
                ),
                case(
                    "a source paragraph of three lines",
                    "[source]\nl1. a\nl2. b\nl3. c\n\nProse.",
                    "[source]\nl1. a\nl2. b\nl3. c\n\nPROSE.",
                ),
                case(
                    "a block title between a style and its code is a title",
                    "[source]\n.Some title\nprint(1)\n\nProse.",
                    "[source]\n.SOME TITLE\nprint(1)\n\nPROSE.",
                ),
                case("a style that is no code style", "[NOTE]\nText here.", "[NOTE]\nTEXT HERE."),
                case("a style in upper case", "[Source]\ncode. x\n", "[Source]\ncode. x\n"),
                case("a style with options", "[source%linenums]\ncode. x\n", "[source%linenums]\ncode. x\n"),
                case(
                    "a style after other attribute lines",
                    "[source,java]\n[[id]]\ncode here\n",
                    "[source,java]\n[[id]]\ncode here\n",
                ),
                case("a blank line keeps the style", "[source]\n\nCode here.", "[source]\n\nCode here."),
                case("an empty attribute line is no style", "[]\ncode here.", "[]\nCODE HERE."),
                case("a longer name is no style", "[sourcex]\ntext here.", "[sourcex]\nTEXT HERE."),
                case(
                    "a comment between a style and its code",
                    "[source]\n// c\ncode x.\n",
                    "[source]\n// c\ncode x.\n",
                ),
                case(
                    "an indented line continues a paragraph",
                    "Line one\n  continued here.",
                    "LINE ONE CONTINUED HERE.",
                ),
                case(
                    "an indented paragraph after a list item is a literal",
                    "* item\n\n  continued text here.",
                    "* ITEM\n\n  continued text here.",
                ),
                case(
                    "an indented line after a paragraph that follows a list is literal",
                    "* item\n\nProse.\n\n  literal here.",
                    "* ITEM\n\nPROSE.\n\n  literal here.",
                ),
                case(
                    "an indented paragraph after a wrapped list item is a literal",
                    "* item\nwrap\n\n  indented text.",
                    "* ITEM WRAP\n\n  indented text.",
                ),
                case("an indented delimiter is literal text", "  ----\n\nProse text.", "  ----\n\nPROSE TEXT."),
                case("a comment ends a paragraph", "Line one\n// c\nline two", "LINE ONE\n// c\nLINE TWO"),
                case("a slash is text", "/ slash prose.", "/ SLASH PROSE."),
                case("a slash and a letter is text", "/x prose", "/X PROSE"),
                case("a comment line", "//c\nProse.", "//c\nPROSE."),
                case("a comment line of three slashes", "///three\nProse.", "///three\nPROSE."),
                case(
                    "a listing delimiter closes only with the same line",
                    "----\na\n-----\nb. c\n----\nEnd.",
                    "----\na\n-----\nb. c\n----\nEND.",
                ),
                case(
                    "a literal delimiter closes only with the same line",
                    "....\na\n.....\nb. c\n....\nEnd.",
                    "....\na\n.....\nb. c\n....\nEND.",
                ),
                case("a closing delimiter may have trailing blanks", "----\na\n----  \nEnd.", "----\na\n----  \nEND."),
                case(
                    "an opening delimiter may have trailing blanks",
                    "----  \ncode\n----\nEnd.",
                    "----  \ncode\n----\nEND.",
                ),
                case(
                    "a listing ends a paragraph",
                    "Intro\n----\ncode\n----\nOutro.",
                    "INTRO\n----\ncode\n----\nOUTRO.",
                ),
                case(
                    "a passthrough ends a paragraph",
                    "Intro\n++++\ncode\n++++\nOutro.",
                    "INTRO\n++++\ncode\n++++\nOUTRO.",
                ),
                case(
                    "a comment block ends a paragraph",
                    "Intro\n////\ncode\n////\nOutro.",
                    "INTRO\n////\ncode\n////\nOUTRO.",
                ),
                case(
                    "an example block ends a paragraph",
                    "Intro\n====\nBody text.\n====\nOutro.",
                    "INTRO\n====\nBODY TEXT.\n====\nOUTRO.",
                ),
                case(
                    "an open block ends a paragraph",
                    "Intro\n--\nBody text.\n--\nOutro.",
                    "INTRO\n--\nBODY TEXT.\n--\nOUTRO.",
                ),
                case(
                    "a sidebar ends a paragraph",
                    "Intro\n****\nBody text.\n****\nOutro.",
                    "INTRO\n****\nBODY TEXT.\n****\nOUTRO.",
                ),
                case("four equal signs and text are a title", "==== Four", "==== FOUR"),
                case("four stars and text are a list item", "Intro\n**** item", "INTRO\n**** ITEM"),
                case("underscores and a letter are text", "____x", "____X"),
                case("two dashes and a word are text", "-- word", "-- WORD"),
                case("a letter and a dash are text", "a-", "A-"),
                case("a dash and a letter are text", "-a", "-A"),
                case("a table delimiter with a letter is text", "|===x", "|===X"),
                case("a colon delimiter with a letter is text", ":===y", ":===Y"),
                case("a comma delimiter with a letter is text", ",===z", ",===Z"),
                case("a page break with a letter is text", "<<<x", "<<<X"),
                case("a page break ends a paragraph", "Before\n<<<\nAfter", "BEFORE\n<<<\nAFTER"),
                case("a thematic break ends a paragraph", "Before\n'''\nAfter", "BEFORE\n'''\nAFTER"),
                case("a thematic break with a letter is text", "'''a", "'''A"),
                case("two quotes are text", "Before\n''\nAfter", "BEFORE '' AFTER"),
                case("a block title of one letter", "Intro\n.x", "INTRO\n.X"),
                case("a block title starting with a digit", "Intro\n.5 apples", "INTRO\n.5 APPLES"),
                case("two dots and a letter are text", "Intro\n..x", "INTRO ..X"),
                case("a dot alone is text", "Intro\n.", "INTRO ."),
                case("a dot and a space is a list item", "Intro\n. item", "INTRO\n. ITEM"),
                case("two dots and a space are a list item", "Intro\n.. item", "INTRO\n.. ITEM"),
                case("an admonition ends a paragraph", "Intro\nNOTE: text here.", "INTRO\nNOTE: TEXT HERE."),
                case(
                    "an admonition label may be followed by a tab",
                    "Intro\nNOTE:\ttab text",
                    "INTRO\nNOTE:\tTAB TEXT",
                ),
                case("an admonition label needs a blank", "Intro\nNOTE:text", "INTRO NOTE:TEXT"),
                case("an admonition label is upper case", "Intro\nnote: x", "INTRO NOTE: X"),
                case("an admonition label alone is text", "Intro\nNOTE: ", "INTRO NOTE: "),
                case("a tip", "Intro\nTIP: t", "INTRO\nTIP: T"),
                case("an important", "Intro\nIMPORTANT: t", "INTRO\nIMPORTANT: T"),
                case("a warning", "Intro\nWARNING: t", "INTRO\nWARNING: T"),
                case("a caution", "Intro\nCAUTION: t", "INTRO\nCAUTION: T"),
                case("an equal sign and a letter are text", "Intro\n=x", "INTRO =X"),
                case("seven equal signs are text", "Intro\n======= seven", "INTRO ======= SEVEN"),
                case("six equal signs are a title", "Intro\n====== six", "INTRO\n====== SIX"),
                case("a title may be marked with a tab", "Intro\n==\ttab", "INTRO\n==\tTAB"),
                case("an equal sign alone is text", "Intro\n=", "INTRO ="),
                case("a level 2 title opens no header", "== Title\nAuthor.", "== TITLE\nAUTHOR."),
                case("a level 0 title opens the header", "= Title\nAuthor.", "= TITLE\nAuthor."),
                case("a late title opens no header", "Intro.\n\n= Title\nAuthor.", "INTRO.\n\n= TITLE\nAUTHOR."),
                case(
                    "an attribute before the title keeps the header",
                    ":a: b\n= Title\nAuthor.",
                    ":a: b\n= TITLE\nAuthor.",
                ),
                case("a comment before the title keeps the header", "// c\n= Title\nAuthor.", "// c\n= TITLE\nAuthor."),
                case(
                    "an attribute line before the title ends the header",
                    "[abstract]\n= Title\nAuthor.",
                    "[abstract]\n= TITLE\nAUTHOR.",
                ),
                case("a list marker of one star", "Intro\n* a", "INTRO\n* A"),
                case("a list marker of two stars", "Intro\n** a", "INTRO\n** A"),
                case("a list marker of five stars", "Intro\n***** a", "INTRO\n***** A"),
                case("six stars are text", "Intro\n****** a", "INTRO ****** A"),
                case("a list marker of a dash", "Intro\n- a", "INTRO\n- A"),
                case("a list marker of a dot", "Intro\n. a", "INTRO\n. A"),
                case("a list marker of five dots", "Intro\n..... a", "INTRO\n..... A"),
                case("a list marker of a number", "Intro\n1. a", "INTRO\n1. A"),
                case("a list marker of two digits", "Intro\n12. a", "INTRO\n12. A"),
                case("a number and a letter are text", "Intro\n1.a", "INTRO 1.A"),
                case("a number without a dot is text", "Intro\n1 a", "INTRO 1 A"),
                case("a dash and a letter are no list item", "Intro\n-a", "INTRO -A"),
                case("a star and a letter are no list item", "Intro\n*a", "INTRO *A"),
                case("a callout", "Intro\n<1> a", "INTRO\n<1> A"),
                case("a callout of two digits", "Intro\n<12> a", "INTRO\n<12> A"),
                case("an automatic callout", "Intro\n<.> a", "INTRO\n<.> A"),
                case("an empty callout is text", "Intro\n<> a", "INTRO <> A"),
                case("a callout with a letter is text", "Intro\n<1x> a", "INTRO <1X> A"),
                case("an unclosed callout is text", "Intro\n<1 a", "INTRO <1 A"),
                case("an open task box", "Intro\n* [ ] a", "INTRO\n* [ ] A"),
                case("a done task box", "Intro\n* [x] a", "INTRO\n* [x] A"),
                case("a starred task box", "Intro\n* [*] a", "INTRO\n* [*] A"),
                case("a task box after a dash", "Intro\n- [x] a", "INTRO\n- [x] A"),
                case("another letter is no task box", "Intro\n* [y] a", "INTRO\n* [Y] A"),
                case("a task box needs a blank after it", "Intro\n* [x]a", "INTRO\n* [X]A"),
                case("a task box alone", "Intro\n* [x]\nMore text.", "INTRO\n* [x]\nMORE TEXT."),
                case("a task box alone at the end", "Intro\n* [x]", "INTRO\n* [x]"),
                case("an item with a tab after the marker", "Intro\n*\ta", "INTRO\n*\tA"),
                case("a description list line", "Intro\nTerm:: desc here", "INTRO\nTERM:: DESC HERE"),
                case("a description term alone", "Intro\nTerm::", "INTRO\nTERM::"),
                case("a description term with a semicolon marker", "Intro\nTerm;; d", "INTRO\nTERM;; D"),
                case("a description term with four colons", "Intro\nTerm:::: d", "INTRO\nTERM:::: D"),
                case("five colons are text", "Intro\nTerm::::: d", "INTRO TERM::::: D"),
                case("three semicolons are text", "Intro\nTerm;;; d", "INTRO TERM;;; D"),
                case("colons without a blank after are text", "Intro\na::b c", "INTRO A::B C"),
                case("colons at the start are text", "Intro\n:: x", "INTRO :: X"),
                case("a description term with blanks before the colons", "Intro\nTerm :: d", "INTRO\nTERM :: D"),
                case("a description with a tab after the colons", "Intro\nTerm::\td", "INTRO\nTERM::\tD"),
                case("a hard break", "a +\nb", "A +\nB"),
                case("a plus without a blank before is no break", "a+\nb", "A+ B"),
                case("a hard break after a tab", "a\t+\nb", "A\t+\nB"),
                case("a plus after plus is no break", "C++\nb", "C++ B"),
                case("a hard break in a list item", "* a +\nb", "* A +\nB"),
                case("a plus with text is text", "Intro\n+ text", "INTRO + TEXT"),
                case("a list continuation ends a paragraph", "Intro\n+\nNext.", "INTRO\n+\nNEXT."),
                case("one letter continues a paragraph", "Intro\na", "INTRO A"),
                case("a table cell per pipe", "|===\n|a|b\n|===", "|===\n|A|B\n|==="),
                case("a table row with a closing pipe", "|===\n| a | b |\n|===", "|===\n| A | B |\n|==="),
                case("a table cell with a spec", "|===\na| x\n|===", "|===\na| X\n|==="),
                case("a table cell with text and a spec", "|===\n|text 2+| more\n|===", "|===\n|TEXT 2+| MORE\n|==="),
                case("a letter after a blank is a spec", "|===\n| Name a| x\n|===", "|===\n| NAME a| X\n|==="),
                case("a letter after a pipe is text", "|===\n|a|b\n|===", "|===\n|A|B\n|==="),
                case("a letter after a pipe and a blank is a spec", "|===\n| a|b\n|===", "|===\n| a|B\n|==="),
                case("two letters are no spec", "|===\nab| x\n|===", "|===\nAB| X\n|==="),
                case("another letter is no spec", "|===\nx| y\n|===", "|===\nX| Y\n|==="),
                case("a digit and a letter are no spec", "|===\n9x| c\n|===", "|===\n9X| C\n|==="),
                case("an empty cell", "|===\n|a||b\n|===", "|===\n|A||B\n|==="),
                case(
                    "a cell continues on a line without a pipe",
                    "|===\n|a\nmore text\n|b\n|===",
                    "|===\n|A\nMORE TEXT\n|B\n|===",
                ),
                case("a longer table delimiter", "|====\n|a\n|====", "|====\n|A\n|===="),
                case(
                    "a table delimiter of other length is a row",
                    "|===\n|a\n|====\n|b\n|===\nAfter.",
                    "|===\n|A\n|====\n|B\n|===\nAFTER.",
                ),
                case("a table ends a paragraph", "Intro\n|===\n|a\n|===\nAfter.", "INTRO\n|===\n|A\n|===\nAFTER."),
                case("blank lines in a table", "|===\n|a\n\n|b\n|===", "|===\n|A\n\n|B\n|==="),
                case("a header attribute entry ends no paragraph twice", "Intro\n:a: b\nMore.", "INTRO\n:a: b\nMORE."),
                case("an attribute entry", "Intro\n:name: v\nMore.", "INTRO\n:name: v\nMORE."),
                case(
                    "an attribute entry with an exclamation mark after",
                    "Intro\n:name!:\nMore.",
                    "INTRO\n:name!:\nMORE.",
                ),
                case(
                    "an attribute entry with an exclamation mark before",
                    "Intro\n:!name:\nMore.",
                    "INTRO\n:!name:\nMORE.",
                ),
                case(
                    "an attribute entry with dashes and underscores",
                    "Intro\n:a-b_c: v\nMore.",
                    "INTRO\n:a-b_c: v\nMORE.",
                ),
                case("an attribute entry with digits", "Intro\n:n1: v\nMore.", "INTRO\n:n1: v\nMORE."),
                case("an attribute entry without a value", "Intro\n:name:\nMore.", "INTRO\n:name:\nMORE."),
                case("an attribute entry with a tab", "Intro\n:name:\tv\nMore.", "INTRO\n:name:\tv\nMORE."),
                case("a name and a colon without a blank are text", "Intro\n:name:x", "INTRO :NAME:X"),
                case("a name without a closing colon is text", "Intro\n:name", "INTRO :NAME"),
                case("two colons are text", "Intro\n:: x", "INTRO :: X"),
                case("a colon and a blank are text", "Intro\n: x", "INTRO : X"),
                case("a bang without a name is text", "Intro\n:!: x", "INTRO :!: X"),
                case("a bang after a name and a letter is text", "Intro\n:name!x:", "INTRO :NAME!X:"),
                case("a blank in the name is text", "Intro\n:a b:", "INTRO :A B:"),
                case("a block macro", "Intro\nimage::a.png[Alt]\nMore.", "INTRO\nimage::a.png[Alt]\nMORE."),
                case("a block macro without brackets is text", "Intro\nimage::a.png", "INTRO IMAGE::A.PNG"),
                case("a conditional", "Intro\nifdef::a[]\nMore.", "INTRO\nifdef::a[]\nMORE."),
                case("a closing conditional", "Intro\nendif::[]\nMore.", "INTRO\nendif::[]\nMORE."),
                case(
                    "a header after the title",
                    "= T\nAuthor <a@b.c>\nv1.0\n:a: b\n\nBody.",
                    "= T\nAuthor <a@b.c>\nv1.0\n:a: b\n\nBODY.",
                ),
            )

        @JvmStatic
        fun spanCases() =
            listOf(
                spanCase("an escaped reference", "\\{name} x"),
                spanCase("a reference", "a {name}", "{name}"),
                spanCase("an empty reference", "{} x"),
                spanCase("a reference starting with a dash", "{-a} x"),
                spanCase("a reference starting with an underscore", "{_a} x", "{_a}"),
                spanCase("a reference with a blank", "{a b} x"),
                spanCase("a reference with dashes, underscores and colons", "{a-b_c:d} x", "{a-b_c:d}"),
                spanCase("an unclosed reference", "x {a"),
                spanCase("an opening brace at the end", "x {"),
                spanCase("a reference in braces", "{{a}} x", "{a}"),
                spanCase("a reference of a digit", "{1} x", "{1}"),
                spanCase("an anchor", "[[a]] x", "[[a]]"),
                spanCase("an empty anchor", "[[]] x"),
                spanCase("an unclosed anchor", "[[a x"),
                spanCase("an anchor closed by one bracket", "[[a] x"),
                spanCase("an anchor with a text", "x [[a,b c]]", "[[a,b c]]"),
                spanCase("single brackets", "[a] [b] x"),
                spanCase("three opening brackets", "[[[a]]] x", "[[[a]]"),
                spanCase("a cross reference", "<<a>> x", "<<a>>"),
                spanCase("a cross reference text", "<<a,b c>> x", "<<a,", ">>"),
                spanCase("a cross reference without an id", "<<,b>> x", "<<,b>>"),
                spanCase("a cross reference without a text", "<<a,>> x", "<<a,>>"),
                spanCase("an empty cross reference", "<<>> x"),
                spanCase("an unclosed cross reference", "<<a> x"),
                spanCase("a cross reference with two commas", "<<a,b,c>> x", "<<a,", ">>"),
                spanCase("a cross reference after a letter", "x<<a>>", "<<a>>"),
                spanCase("closers without openers", "a >> b ]] c"),
                spanCase(
                    "a macro in a cross reference text",
                    "<<id,see link:a[x] here>> y",
                    "<<id,",
                    "link:a[",
                    "]",
                    ">>",
                ),
                spanCase("an xref", "xref:a[b c] d", "xref:a[", "]"),
                spanCase("a macro name in capitals", "XREF:a[b] c", "XREF:a[", "]"),
                spanCase("an unknown macro is kept whole", "foo:a[b] c", "foo:a[b]"),
                spanCase("an unclosed macro", "xref:a[b c"),
                spanCase("a macro target with a blank", "xref:a b[c] d"),
                spanCase("a macro with a blank after the colon", "xref: a[b] c"),
                spanCase("a macro name at the end", "see xref:"),
                spanCase("a macro without brackets", "see xref:a"),
                spanCase("a longer word is another macro, kept whole", "xrefx:a[b] c", "xrefx:a[b]"),
                spanCase("a digit before a macro name", "1xref:a[b] c"),
                spanCase("letters before a macro name are part of its name", "xxxlink:a[b] c", "xxxlink:a[b]"),
                spanCase("a macro in parentheses", "(xref:a[b]) c", "xref:a[", "]"),
                spanCase("an escaped macro", "\\xref:a[b] c"),
                spanCase("a macro with an attribute is kept whole", "link:a[b=c] d", "link:a[b=c]"),
                spanCase("a macro without text is kept whole", "link:a[] d", "link:a[]"),
                spanCase("a mailto macro", "mailto:a@b.c[mail me] d", "mailto:a@b.c[", "]"),
                spanCase("a footnote", "a footnote:[b c] d", "footnote:[", "]"),
                spanCase("a footnote with an attribute", "a footnote:[b=c] d", "footnote:[b=c]"),
                spanCase("an image", "x image:t[c] y", "image:t[c]"),
                spanCase("a kbd", "x kbd:t[c] y", "kbd:t[c]"),
                spanCase("a btn", "x btn:t[c] y", "btn:t[c]"),
                spanCase("a menu", "x menu:t[c] y", "menu:t[c]"),
                spanCase("an anchor macro", "x anchor:t[c] y", "anchor:t[c]"),
                spanCase("a pass macro", "x pass:t[c] y", "pass:t[c]"),
                spanCase("a stem", "x stem:t[c] y", "stem:t[c]"),
                spanCase("a latexmath", "x latexmath:t[c] y", "latexmath:t[c]"),
                spanCase("an asciimath", "x asciimath:t[c] y", "asciimath:t[c]"),
                spanCase("an indexterm", "x indexterm:t[c] y", "indexterm:t[c]"),
                spanCase("an indexterm2", "x indexterm2:t[c] y", "indexterm2:t[c]"),
                spanCase("an icon", "x icon:t[c] y", "icon:t[c]"),
                spanCase("an audio", "x audio:t[c] y", "audio:t[c]"),
                spanCase("a video", "x video:t[c] y", "video:t[c]"),
                spanCase("a footnoteref", "x footnoteref:t[c] y", "footnoteref:t[c]"),
                spanCase("an escaped bracket in a macro", "pass:[a\\]b] c", "pass:[a\\]b]"),
                spanCase(
                    "several macros",
                    "link:a[b] and link:c[d] and kbd:[x] z",
                    "link:a[",
                    "]",
                    "link:c[",
                    "]",
                    "kbd:[x]",
                ),
                spanCase("a macro at the start", "link:a[b] x", "link:a[", "]"),
                spanCase("a backslash at the end", "x \\"),
                spanCase("a bare URL before a bracket text", "https://a.b[c d] e", "https://a.b[", "]"),
                spanCase("an e-mail address", "a a@b.org x", "a@b.org"),
                spanCase("a www address", "see www.x.org now", "www.x.org"),
                spanCase("www without a name", "see www. now"),
                spanCase("a scheme without a name", "go to https:// now"),
                spanCase("a passthrough", "x +a.b+ y", "+a.b+"),
                spanCase("a double passthrough", "x ++a.b++ y", "++a.b++"),
                spanCase("a triple passthrough", "x +++a.b+++ y", "+++a.b+++"),
                spanCase("four pluses are no passthrough", "x ++++a++++ y"),
                spanCase("an escaped plus", "x \\+a+ y"),
                spanCase("a plus after a letter is no opening", "a+b+c x"),
                spanCase("a passthrough with blanks", "x +a b+ y", "+a b+"),
                spanCase("a plus before a blank is no opening", "x + a+ y"),
                spanCase("a plus after a blank is no closing", "x +a + y"),
                spanCase("a plus before a letter is no closing", "x +a+b y"),
                spanCase("a double plus inside a word", "a++b++c x", "++b++"),
                spanCase("pluses of two lengths", "x +a++ y"),
                spanCase("two passthroughs", "x +a+ +b+ y", "+a+", "+b+"),
                spanCase("a passthrough around a plus", "x +a +b+ y", "+a +b+"),
                spanCase("an escaped plus does not close", "x +a\\+ b+ y", "+a\\+ b+"),
                spanCase("an unclosed passthrough", "x +a y"),
                spanCase(
                    "an attribute list before a mark",
                    "This is [.underline]#important# and [#anchor-id]*bold*.",
                    "[.underline]",
                    "[#anchor-id]",
                ),
                spanCase(
                    "attribute lists before other marks",
                    "[.a]_x_ and [.b]^y^ and [.c]~z~",
                    "[.a]",
                    "[.b]",
                    "[.c]",
                ),
                spanCase("an attribute list before a monospace span", "[.a]`x` y", "[.a]", "`x`"),
                spanCase("an attribute list not before a mark", "see [a] now"),
                spanCase("an attribute list at the end of the text", "see [a]"),
                spanCase("an empty attribute list before a mark", "see []#a# now"),
                spanCase("a bracket inside an attribute list", "see [a[b]#c# now", "[b]"),
                spanCase(
                    "unknown macros are kept whole",
                    "Fixed in issue:123[] and see javadoc:java.util.List[].",
                    "issue:123[]",
                    "javadoc:java.util.List[]",
                ),
                spanCase("an unknown macro keeps its text whole", "a custom:t[some text] b", "custom:t[some text]"),
                spanCase(
                    "an unknown macro name may hold a dash and an underscore",
                    "a my-macro:t[x] and my_macro:u[y]",
                    "my-macro:t[x]",
                    "my_macro:u[y]",
                ),
                spanCase("an unknown macro needs a lower case name", "see Issue:123[] now"),
                spanCase("an unknown macro needs a target", "see foo:[x] now"),
                spanCase("an unknown macro target holds no blank", "see a:b c[d] now"),
                spanCase("an unknown macro needs its brackets", "see issue:123 now"),
                spanCase("a URL with a text is no unknown macro", "see https://a.b[text] now", "https://a.b[", "]"),
                spanCase("a plus between letters is no passthrough", "Compute a+b+c now."),
                spanCase(
                    "a link text that starts with a number",
                    "*AsciiDoc.py* was started from https://github.com/asciidoc-py/asciidoc-py2/blob/HEAD/CHANGELOG.txt[2002 to 2013] and has",
                    "https://github.com/asciidoc-py/asciidoc-py2/blob/HEAD/CHANGELOG.txt[",
                    "]",
                ),
                spanCase(
                    "an attribute reference with a path and a link text",
                    "Read {url-docs}/asciidoctor/latest/[Asciidoctor Documentation] now",
                    "{url-docs}/asciidoctor/latest/[",
                    "]",
                ),
                spanCase(
                    "an attribute reference and a link text",
                    "Read {url-repo}[Asciidoctor] now",
                    "{url-repo}[",
                    "]",
                ),
                spanCase(
                    "an attribute reference with a file and a link text",
                    "{url-rel-file-base}README-de.adoc[Deutsch] now",
                    "{url-rel-file-base}README-de.adoc[",
                    "]",
                ),
                spanCase(
                    "an attribute reference link with an attribute is kept whole",
                    "Read {url-repo}[x,window=_blank] now",
                    "{url-repo}[x,window=_blank]",
                ),
                spanCase(
                    "an attribute reference link with no text is kept whole",
                    "Read {url-repo}[] now",
                    "{url-repo}[]",
                ),
                spanCase("a lone attribute reference", "Read {url-repo} now", "{url-repo}"),
                spanCase(
                    "an attribute reference before a blank and a bracket is no link",
                    "Read {url-repo} [x] now",
                    "{url-repo}",
                ),
                spanCase(
                    "an attribute reference with a target that holds a blank is no link",
                    "Read {url-repo}a b[x] now",
                    "{url-repo}",
                ),
                spanCase("a bracket in a mark is prose", "This is *[Deprecated]* since 2.0 and _[optional]_ value."),
                spanCase("an attribute list before a mark that opens", "He said [sic]*really* so", "[sic]"),
                spanCase("an attribute list before a mark and a blank is prose", "He said [sic]* really* so"),
                spanCase("a www in a URL is part of it", "see https://a.b/?q=www.c.d now", "https://a.b/?q=www.c.d"),
                spanCase("a www in a URL before a bracket", "see https://a.b/www.x.y[ z", "https://a.b/www.x.y"),
                spanCase("a www in a URL with a text", "see https://a.b/www.x.y[text] z", "https://a.b/www.x.y[", "]"),
                spanCase("a known macro name in capitals", "press KBD:[Ctrl] now", "KBD:[Ctrl]"),
                spanCase("a scheme is no unknown macro", "see http:a[b] https:a[b] ftp:a[b] file:a[b] c"),
                spanCase("an unknown macro name with edge letters", "see a:t[x] z:t[x] now", "a:t[x]", "z:t[x]"),
                spanCase(
                    "an unknown macro name with edge digits",
                    "see a0:t[x] b9:t[x] bz:t[x] ba:t[x] now",
                    "a0:t[x]",
                    "b9:t[x]",
                    "bz:t[x]",
                    "ba:t[x]",
                ),
                spanCase(
                    "an unknown macro name with a dash or underscore at its end",
                    "see b_:t[x] b-:t[x] now",
                    "b_:t[x]",
                    "b-:t[x]",
                ),
                spanCase("an unknown macro name with a capital", "aZ:t[x] aA:t[x] Za:t[x]"),
                spanCase("a backtick at the end of an attribute list", "[a`]#x# y` z", "[a`]"),
                spanCase("a plus at the end of a macro target", "x link:a-+[b+] y", "link:a-+[", "]"),
                spanCase("a backtick in a whole macro", "press kbd:[`] then y` z", "kbd:[`]"),
                spanCase("a backtick at the end of an anchor", "[[a`]] x` y z", "[[a`]]"),
                spanCase("a backtick at the end of a cross reference", "<<a`>> x` y z", "<<a`>>"),
                spanCase("a backtick before the comma of a cross reference", "<<a`,b>> x` y z", "<<a`,", ">>"),
                spanCase("a backtick in a URL before a bracket", "see https://a.b/`x[ y` z", "https://a.b/`x"),
                spanCase("a backtick in a URL with a text", "see https://a.b/`x[y] z` w", "https://a.b/`x[", "]"),
                spanCase("an attribute list far from the start", "x".repeat(600) + " [.a]#b#", "[.a]"),
                spanCase(
                    "a URL ends at the blank before a macro",
                    "Visit https://example.org and xref:a.adoc[the page].",
                    "https://example.org",
                    "xref:a.adoc[",
                    "]",
                ),
                spanCase("a plus after a letter before a closing plus", "a+b+ c x"),
                spanCase("a macro name and a blank", "see link a[b] c"),
                spanCase("a macro name at the end", "see link"),
                spanCase("a target ending in a bracket", "link:a][b] c", "link:a][", "]"),
                spanCase("a target ending in an equal sign", "link:a=[x y] z", "link:a=[", "]"),
                spanCase("an anchor after closing brackets", "a ]][[b]] c", "[[b]]"),
                spanCase("a cross reference after closing angle brackets", "a >><<b>> c", "<<b>>"),
                spanCase(
                    "a cross reference in a macro text",
                    "link:a[x <<b,c>> d] e",
                    "link:a[",
                    "<<b,",
                    ">>",
                    "]",
                ),
                spanCase("a URL at the end", "see https://a.b", "https://a.b"),
                spanCase("monospace", "x `a b` y", "`a b`"),
            )
    }
}
