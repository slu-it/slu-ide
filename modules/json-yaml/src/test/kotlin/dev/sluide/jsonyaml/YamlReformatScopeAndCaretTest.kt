package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/** A case with markers: `«…»` is the selection, `‸` the caret (in the input and in the expected text). */
internal data class MarkedRow(
    val name: String,
    val input: String,
    val expected: String,
) {
    override fun toString() = name
}

/** The marked text after the reformat, the caret marked in it; "outcome: …" when nothing was replaced. */
internal fun MarkedRow.run(size: Int = 2): String {
    val text = StringBuilder()
    var from = -1
    var to = -1
    var caret = 0
    for (c in input) {
        when (c) {
            '«' -> from = text.length
            '»' -> to = text.length
            '‸' -> caret = text.length
            else -> text.append(c)
        }
    }
    val scope = if (from >= 0) FormatScope(from, to) else null
    return when (val outcome = YamlFormat.reformat(text.toString(), FormatIndent(false, size), scope, caret)) {
        is FormatOutcome.Changed -> {
            val after = StringBuilder(text).replace(outcome.start, outcome.end, outcome.text)
            after.insert(outcome.caret, '‸').toString()
        }

        FormatOutcome.Unchanged -> {
            text.insert(caret, '‸').toString()
        }

        else -> {
            "outcome: $outcome"
        }
    }
}

/** The scope a selection widens to, and where the caret lands. */
internal class YamlReformatScopeAndCaretTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("scopes")
    fun `formats the node around the selection`(row: MarkedRow) {
        assertEquals(row.expected.replace("‸", ""), row.run().replace("‸", ""))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("carets")
    fun `keeps the caret on its character`(row: MarkedRow) {
        assertEquals(row.expected, row.run())
    }

    companion object {
        @JvmStatic
        fun scopes() =
            listOf(
                MarkedRow(
                    "a selection over two entries formats their mapping",
                    y("¦a:\n¦    b:\n¦            «c: 1\n¦            d»:    2\n¦    e:     3"),
                    y("¦a:\n¦    b:\n¦            c: 1\n¦            d: 2\n¦    e:     3"),
                ),
                MarkedRow(
                    "the first line keeps its indentation and the rest follows by the rules",
                    y("¦x:\n¦  y:\n¦        «z:\n¦                w»: 1\n¦  q:    2"),
                    y("¦x:\n¦  y:\n¦        z:\n¦          w: 1\n¦  q:    2"),
                ),
                MarkedRow(
                    "a scalar scope formats its line only",
                    y("¦a:     «1»  \n¦b:    2"),
                    y("¦a: 1\n¦b:    2"),
                ),
                MarkedRow(
                    "a selection over the root formats the whole text",
                    y("¦«a:    1\n¦b:    2»"),
                    y("¦a: 1\n¦b: 2"),
                ),
                MarkedRow(
                    "a selection outside any node formats the whole text",
                    y("¦a:    1\n¦  «  »\n¦b:    2"),
                    y("¦a: 1\n¦\n¦b: 2"),
                ),
                MarkedRow(
                    "a selection across documents formats the whole text",
                    y("¦a:    1\n¦---\n¦b«:    2\n¦---\n¦c»:    3"),
                    y("¦a: 1\n¦---\n¦b: 2\n¦---\n¦c: 3"),
                ),
                MarkedRow(
                    "a selection outside any node of a document formats that document",
                    y("¦a:    1\n¦---\n¦«#» c\n¦b:    2"),
                    y("¦a:    1\n¦---\n¦# c\n¦b: 2"),
                ),
                MarkedRow(
                    "a node in the second document",
                    y("¦a:    1\n¦---\n¦b:\n¦    c:    «2»"),
                    y("¦a:    1\n¦---\n¦b:\n¦    c: 2"),
                ),
                MarkedRow(
                    "a node in the third document",
                    y("¦x:    1\n¦---\n¦y:    2\n¦---\n¦z:\n¦  w:    «3»\n¦  v:     5"),
                    y("¦x:    1\n¦---\n¦y:    2\n¦---\n¦z:\n¦  w: 3\n¦  v:     5"),
                ),
                MarkedRow(
                    "a selection outside any node of the only document drops trailing blank lines",
                    y("¦«#» c\n¦a:    1\n¦\n¦"),
                    y("¦# c\n¦a: 1"),
                ),
                MarkedRow(
                    "a selection in a multi-line flow collection formats its lines",
                    y("¦b:\n¦    c: [\n¦        «1,\n¦        2»\n¦    ]··\n¦d:    4"),
                    y("¦b:\n¦    c: [\n¦        1,\n¦        2\n¦    ]\n¦d:    4"),
                ),
                MarkedRow(
                    "the first document with an indented comment before the marker",
                    y("¦  «#» c\n¦  a:    1\n¦---\n¦b: 2"),
                    y("¦# c\n¦a: 1\n¦---\n¦b: 2"),
                ),
                MarkedRow(
                    "a byte order mark before a scope on a later line",
                    "\uFEFF" + y("¦a:\n¦    b:    «1»\n¦c:    2"),
                    "\uFEFF" + y("¦a:\n¦    b: 1\n¦c:    2"),
                ),
                MarkedRow(
                    "a scalar at the end of its line formats that line only",
                    y("¦a:     «1»\n¦b:    2"),
                    y("¦a: 1\n¦b:    2"),
                ),
                MarkedRow(
                    "a selection in the comment before the first marker formats the first document",
                    y("¦«#» c\n¦---\n¦a:    1\n¦---\n¦b:    2"),
                    y("¦# c\n¦---\n¦a: 1\n¦---\n¦b:    2"),
                ),
                MarkedRow(
                    "a selection on a document marker formats that document",
                    y("¦a:    1\n¦«---»\n¦b:    2"),
                    y("¦a:    1\n¦---\n¦b: 2"),
                ),
                MarkedRow(
                    "a selection that ends where the next document starts stays in its document",
                    y("¦a:  «  1\n¦»---\n¦b:    2"),
                    y("¦a: 1\n¦---\n¦b:    2"),
                ),
                MarkedRow(
                    "blank lines inside a block scalar move with the scope",
                    y("¦x:\n¦      «k: |\n¦          a\n¦      ·····\n¦          b\n¦      m: 1»"),
                    y("¦x:\n¦      k: |\n¦          a\n¦      ·····\n¦          b\n¦      m: 1"),
                ),
                MarkedRow(
                    "offsets count characters outside the basic plane",
                    y("¦a:   \"😀😀\"\n¦b:    «2»"),
                    y("¦a:   \"😀😀\"\n¦b: 2"),
                ),
            )

        @JvmStatic
        fun carets() =
            listOf(
                MarkedRow("at the very end without a final line break", yNoEol("¦a:    1‸"), yNoEol("¦a: 1‸")),
                MarkedRow(
                    "between two characters the caret stays before the second",
                    y("¦a: [1,‸2]"),
                    y("¦a: [1, ‸2]"),
                ),
                MarkedRow("on a key", y("¦a:\n¦    ‸b: 1"), y("¦a:\n¦  ‸b: 1")),
                MarkedRow("inside a scalar", y("¦a:    he‸llo world"), y("¦a: he‸llo world")),
                MarkedRow("inside a comment", y("¦a:    1 # my ‸note"), y("¦a: 1 # my ‸note")),
                MarkedRow("in removed whitespace it goes to the next token", y("¦a:   ‸  1"), y("¦a: ‸1")),
                MarkedRow("at the end of a line's content it stays there", y("¦a:    1‸\n¦b: 2"), y("¦a: 1‸\n¦b: 2")),
                MarkedRow("right after the colon", y("¦a:‸\n¦    b: 1"), y("¦a:‸\n¦  b: 1")),
                MarkedRow(
                    "after characters outside the basic plane",
                    y("¦a: \"😀\"\n¦b:     ‸2"),
                    y("¦a: \"😀\"\n¦b: ‸2"),
                ),
                MarkedRow(
                    "before the replaced range it stays",
                    y("¦x:    ‸1\n¦y:     «2»"),
                    y("¦x:    ‸1\n¦y: 2"),
                ),
                MarkedRow(
                    "after the replaced range it moves by the difference",
                    y("¦y:     «2»\n¦z:    ‸3"),
                    y("¦y: 2\n¦z:    ‸3"),
                ),
            )
    }
}
