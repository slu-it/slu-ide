package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.highlight.assertFast
import dev.sluide.editors.core.highlight.lines
import kotlin.test.Test

/**
 * AsciiDoc highlights large files and long lines in time linear in their size: no regex that backtracks over a long
 * line, no search for a closing bracket from every opener. The bounds are generous, so that a slow machine does not
 * fail them; a quadratic version takes from 5 to over 30 seconds (see [assertFast]).
 */
class AsciidocPerformanceTest {
    private val adoc = AsciidocHighlighter { null }
    private val n = 80_000

    /** Its source blocks of `asciidoc` are AsciiDoc again. */
    private val nesting: AsciidocHighlighter = AsciidocHighlighter { if (it == "asciidoc") nesting else null }

    @Test
    fun `AsciiDoc large files`() {
        assertFast("AsciiDoc lines", adoc, lines("Some *bold* and _it_ `code` {name} link:x[y] <<id>> text +"))
        assertFast("AsciiDoc document", adoc, document(4_000))
        assertFast("AsciiDoc unclosed block", adoc, "----\n" + document(4_000))
        assertFast("AsciiDoc unclosed comment block", adoc, "////\n" + document(4_000))
        assertFast("AsciiDoc unclosed table", adoc, "|===\n" + lines("a|== t\n|b *c* |d", 20_000))
        assertFast("AsciiDoc list items", adoc, lines("* [x] item *a* :: b"))
        assertFast("AsciiDoc one paragraph", adoc, lines("a *b _c d_ e f"))
        assertFast("AsciiDoc attribute lines", adoc, lines("[source,java]\n[.role]\n.Title"))
    }

    @Test
    fun `AsciiDoc long lines of one character`() {
        for (c in listOf("*", "_", "`", "[", "{", "<", " ", "+", "#", "|", ":", "\\", "-", ".", "(", "h", "1")) {
            assertFast("AsciiDoc $n of $c", adoc, c.repeat(n) + "\n" + c.repeat(n))
        }
    }

    @Test
    fun `AsciiDoc long lines of hostile pieces`() {
        assertFast("AsciiDoc blanks", adoc, " ".repeat(n) + "*" + " ".repeat(n) + "\n" + " ".repeat(n))
        assertFast("AsciiDoc long URL", adoc, "https://" + "a.b/c_d_".repeat(n / 8) + "\n")
        assertFast("AsciiDoc URLs", adoc, "http://".repeat(n / 7) + "\n")
        assertFast("AsciiDoc URL dots", adoc, "https://a" + ".".repeat(n) + "\n")
        assertFast("AsciiDoc macro names", adoc, "link:".repeat(200_000) + "\n")
        assertFast("AsciiDoc macros without closing bracket", adoc, "xref:a[".repeat(150_000) + "\n")
        assertFast("AsciiDoc macros without brackets", adoc, "xref:a ".repeat(n / 7) + "\n")
        assertFast("AsciiDoc macros with brackets", adoc, "xref:a[b] ".repeat(n / 10) + "\n")
        assertFast("AsciiDoc opening brackets", adoc, "[.a".repeat(350_000) + "\n")
        assertFast("AsciiDoc anchors", adoc, "[[a".repeat(350_000) + "\n")
        assertFast("AsciiDoc cross references", adoc, "<<a".repeat(350_000) + "\n")
        assertFast("AsciiDoc closed cross references", adoc, "<<a ".repeat(n / 4) + ">>\n")
        assertFast("AsciiDoc references", adoc, "{a".repeat(n / 2) + "\n" + "{a}".repeat(n / 3) + "\n")
        assertFast("AsciiDoc long reference", adoc, "{" + "a".repeat(n) + "\n")
        assertFast("AsciiDoc words", adoc, "a".repeat(n) + " " + "http".repeat(n / 4) + ":\n")
        assertFast("AsciiDoc marks", adoc, "*a ".repeat(n / 3) + "\n" + "_a_ ".repeat(n / 4) + "\n")
        assertFast("AsciiDoc nested marks", adoc, "*a _b `c +d ".repeat(n / 12) + "d+ c` b_ a*\n")
        assertFast("AsciiDoc role prefixes", adoc, "[.r]#a ".repeat(n / 7) + "#\n")
        assertFast("AsciiDoc escapes", adoc, "\\*".repeat(n / 2) + "\n")
        assertFast("AsciiDoc list markers", adoc, "*".repeat(n) + " item\n" + "1".repeat(n) + ". item\n")
        assertFast("AsciiDoc description markers", adoc, "a::".repeat(n / 3) + "\n" + ":".repeat(n) + "\n")
        assertFast("AsciiDoc semicolons", adoc, ";".repeat(n) + "\n" + "a;;;".repeat(n / 4) + "\n")
        assertFast(
            "AsciiDoc table separators",
            adoc,
            "|===\n" + "|a".repeat(n / 2) + "\n" + "a".repeat(n) + "|\n|===\n",
        )
        assertFast("AsciiDoc table specs", adoc, "|===\n" + "2+|".repeat(n / 3) + "\n|===\n")
        assertFast("AsciiDoc table escapes", adoc, "|===\n" + "\\|".repeat(n / 2) + "\n|===\n")
        assertFast("AsciiDoc AsciiDoc cells", adoc, "|===\n" + "a|*a*\n".repeat(20_000) + "|===\n")
    }

    @Test
    fun `AsciiDoc macro names whose bracket never closes`() {
        assertFast("AsciiDoc xref targets", adoc, "xref:".repeat(200_000) + "[\n]")
        assertFast("AsciiDoc kbd targets", adoc, "kbd:".repeat(200_000) + "[")
    }

    @Test
    fun `AsciiDoc openers whose closers are far away`() {
        assertFast("AsciiDoc unclosed cross references", adoc, "<<a".repeat(350_000) + "\n>>")
        assertFast("AsciiDoc unclosed anchors", adoc, "[[a".repeat(350_000) + "\n]]")
    }

    @Test
    fun `AsciiDoc long attribute entries and blocks`() {
        assertFast("AsciiDoc attribute value", adoc, ":a: " + "x".repeat(n) + " \\\n" + "y".repeat(n) + "\n")
        assertFast("AsciiDoc continued attribute value", adoc, ":a: x \\\n" + "y \\\n".repeat(50_000) + "z\n")
        assertFast("AsciiDoc attribute names", adoc, ":" + "a".repeat(n) + ":\n:" + "a".repeat(n) + "\n")
        assertFast("AsciiDoc long delimiter", adoc, "-".repeat(n) + "\ncode\n" + "-".repeat(n - 1) + "\n")
        assertFast("AsciiDoc many delimiters", adoc, lines("----\ncode\n------", 10_000))
        assertFast("AsciiDoc fences", adoc, lines("```\nx", 20_000))
        assertFast("AsciiDoc long attribute line", adoc, "[" + "a,".repeat(n / 2) + "]\n----\nx\n----\n")
        assertFast("AsciiDoc deep brackets", adoc, "[".repeat(n) + "]".repeat(n) + "\n")
        assertFast("AsciiDoc source paragraphs", adoc, lines("[source,java]\nint x;\n", 20_000))
        assertFast("AsciiDoc nested blocks", nesting, nested(300))
    }

    /** About [count] times 8 lines of every block kind. */
    private fun document(count: Int) =
        (1..count).joinToString("") { k ->
            "== Title $k\n\n:attr$k: value $k\n\nNOTE: Some *bold* text with {attr$k} and xref:a[b].\n\n" +
                "[source,java]\n----\nint x = $k;\n----\n\n* item one\n** item two\n\n|===\n|a |b\n|===\n\n"
        }

    /** Source blocks of AsciiDoc in each other, each in a longer delimiter. */
    private fun nested(depth: Int): String {
        var text = "== core"
        for (level in 1..depth) text = "[source,asciidoc]\n${"-".repeat(level + 3)}\n$text\n${"-".repeat(level + 3)}"
        return text
    }
}
