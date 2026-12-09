package dev.sluide.texttypes.rules

import dev.sluide.texttypes.TextType
import dev.sluide.texttypes.TypeScore
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals

/** The rules that count: Markdown's and AsciiDoc's kinds, SQL's statements, the weights of the keyword heuristics. */
class CountingRulesTest {
    @ParameterizedTest
    @MethodSource("markdown")
    fun `Markdown scores by the number of kinds of its syntax`(
        text: String,
        expected: String,
    ) {
        assertEquals(expected, MarkdownRule.scored(text))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "- a\n- b", "1. a\n2) b", "[docs](docs/a.md)", "![logo](logo.png)", "| a | b |\n|---|:---:|",
            "**bold**", "> quoted", "Title\n=====", "---\ntitle: x\n---",
        ],
    )
    fun `each kind of Markdown counts as one before a heading`(kind: String) {
        assertEquals("md 60", MarkdownRule.scored("$kind\n\n# Heading\n"))
    }

    @ParameterizedTest
    @MethodSource("asciidoc")
    fun `AsciiDoc scores by the number of kinds of its syntax`(
        text: String,
        expected: String,
    ) {
        assertEquals(expected, AsciidocRule.scored(text))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "== Section", ":toc:", ":!toc:", ":imagesdir: img", "[source,kotlin]", "[NOTE]", "[[intro]]", "[#intro]",
            "NOTE: be careful", "TIP: x", "IMPORTANT: x", "WARNING: x", "CAUTION: x", "xref:a.adoc[A]",
            "link:a.html[A]", "see (link:a.html[A])", "see https://x.org[X]", "image::a.png[A]",
            "include::a.adoc[]", "https://x.org[X]", "* item", "** item", ". item", ".. item",
        ],
    )
    fun `each kind of AsciiDoc counts as one next to the title`(kind: String) {
        assertEquals("adoc 60", AsciidocRule.scored("= Title\n\n$kind\n"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "key: value", "[core]", "NOTE x", "note: x", "Note: x", "TODO: x", "- item", "*", "...and then",
            "http://x.org", "mylink:a.html[A]", "x-https://x.org[X]", ":tada:", ":PROPERTIES:", ":ID: 123",
            ":END:", ".. toctree::", "= Another title", "   == Indented", "====== ", ":not an attribute",
        ],
    )
    fun `lines that look a little like AsciiDoc do not count`(line: String) {
        assertEquals("", AsciidocRule.scored("= Title\n\n$line\n"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["----", "-----", "====", "****", "____", "....", "++++", "|===", "|====", "////"])
    fun `a delimiter line counts when the same line closes the block`(delimiter: String) {
        assertEquals("adoc 80", AsciidocRule.scored("= Title\n\n$delimiter\nx\n$delimiter\n"))
        assertEquals("", AsciidocRule.scored("= Title\n\n$delimiter\nx\n"))
    }

    @ParameterizedTest
    @MethodSource("sql")
    fun `SQL counts statements at statement starts that are not sentences`(
        text: String,
        expected: String,
    ) {
        assertEquals(expected, SqlRule.scored(text))
    }

    @Test
    fun `a signal counts its weight once however often it is found`() {
        val signals = listOf(Signal("a", 10), Signal("b", 5), Signal("c", 1))
        assertEquals(15, weigh("a a a b", signals))
        assertEquals(0, weigh("xyz", signals))
    }

    @Test
    fun `a heuristic's score is capped at 90 and a weight of 0 is no score`() {
        val type = TextType("CSS", "css")
        assertEquals(emptyList(), heuristic(type, 0))
        assertEquals(listOf(TypeScore(type, 1)), heuristic(type, 1))
        assertEquals(listOf(TypeScore(type, 90)), heuristic(type, 90))
        assertEquals(listOf(TypeScore(type, 90)), heuristic(type, 91))
    }

    companion object {
        @JvmStatic
        fun markdown(): List<Arguments> =
            cases(
                "# Title\n# Other" to "",
                "- a\n- b" to "",
                "# Title\n\n- a\n- b" to "md 60",
                "# Title\n\n- a\n- [b](c.md)" to "md 80",
                "# Title\n\n- a\n- [b](c.md)\n\n**bold**" to "md 90",
                "Run it:\n\n```\nx\n```\n\nSee [docs](d.md)." to "md 90",
                "```\ncode\n```" to "",
                "```\n# Title\n- a" to "md 60",
            )

        @JvmStatic
        fun asciidoc(): List<Arguments> =
            cases(
                "= Title" to "",
                "= Title\n\n== Section" to "adoc 60",
                "\n\n= Title\n\nNOTE: x" to "adoc 60",
                "intro\n\n= Title\n\n" to "",
                "intro\n\n= Title\n\n== Section" to "",
                "= Title\r\n\r\n== Section\r\n" to "adoc 60",
                ":a: 1\n:b: 2" to "",
                ":a: 1\n\n== Section" to "adoc 60",
                "key: value\nother: x\n\n== Section" to "",
                "* a\n* b" to "",
                "= Title\n\n== S\n\nNOTE: x" to "adoc 80",
                "= Title\n\n== S\n\nNOTE: x\n\n* a\n" to "adoc 90",
                "= Title\n\n== S\n\n[source,sh]\n----\n# comment\n----" to "adoc 90",
                "= Title\n\n.Example\n====\nx\n====" to "adoc 80",
                "= Title\n\n----\nx\n====" to "",
                "----\nx\n----\n\n== Section" to "adoc 80",
                "= Title\n// note\n----\nx\n----" to "adoc 80",
                "= Title\n\n. item\n----\nx\n----" to "adoc 60",
                "= Title\n\n...\n----\nx\n----" to "",
                "= Title\n\n.\n----\nx\n----" to "",
                "= Title\n\n|====\nx\n|====" to "adoc 80",
                "= Title\n\n////\nx\n////" to "adoc 80",
                "= Title\n\n== S\n\n----\n# heading" to "",
                "= Title\n\n== S\n\n----\nplain code\n" to "adoc 60",
                "= Title\n\ntext\n----\nx\n----" to "",
                "Title\n=====\n\nOther\n=====\n" to "",
                "= Title\n\n== S\n\nsee [a](b.md)" to "",
                "= Title\n\n== S\n\nNOTE: x\n\n[a](b.md)" to "",
                "= Title\n\n== S\n\n```\nx\n```" to "",
                "= Title\n\n== S\n\n# Heading" to "",
                // Horizontal rules, not blocks: a delimiter line followed by a blank line opens nothing.
                "Notes\n\n----\n\n* one\n* two\n**Important** stuff\n\n----\n" to "",
                "Intro text\n\n----\n\n# Section\n\n* one\n* two\n\n----" to "",
                "= Title\n\n----\n\n* one\n\n----" to "adoc 60",
                "----\nx\n----" to "",
                "========\n Build summary\n========" to "",
                "======\nFAIL: test_add (tests.CalcTest)\n------\nTraceback\n\n======\nFAIL: test_sub\n======" to "",
                "==========\nMy Project\n==========\n\n.. toctree::\n   :maxdepth: 2\n\n   intro\n" to "",
                "= Title\n\n.. note::\n   text" to "",
                "* TODO Buy milk\n:PROPERTIES:\n:ID: 123\n:END:\n** Sub" to "",
                ":Author: Me\n.. note::\n   Careful" to "",
                ":tada:\n:rocket:\n\n* one\n* two" to "",
                // Known losses (ADR 0187), pinned.
                "NOTE: remember the milk\n* one\n* two" to "adoc 60",
                "=====\nTitle\n=====\n\n:author: me" to "adoc 80",
                "= Title\n:toc:\n\n== Section\n\nNOTE: x\n\n* a\n\n[source]\n----\nx\n----\n\n" +
                    "see [a](b.md) and [c](d.md)" to "",
                "= Title\n\n== S\n\n----\n# comment\n----\n\n# Heading" to "",
            )

        @JvmStatic
        fun sql(): List<Arguments> =
            cases(
                "select a from t;" to "sql 80",
                "SELECT a FROM t" to "sql 80",
                "select * from t" to "sql 80",
                "select a from t where b = 1" to "sql 80",
                "select a from t" to "",
                "Select a from t" to "",
                "-- the report\n\nSELECT a FROM t" to "sql 80",
                "-- the report\nSELECT a FROM t" to "sql 80",
                "SELECT a\n-- the total\nFROM t" to "sql 80",
                "SELECT a FROM t\n\nSELECT b FROM u" to "sql 90",
                "SELECT a FROM t;\nSELECT b FROM u;" to "sql 90",
                "SELECT a FROM t\nSELECT b FROM u" to "sql 80",
                "x = 1\nSELECT a FROM t" to "",
                "INSERT INTO t VALUES (1)" to "sql 80",
                "UPDATE t SET a = 1" to "sql 80",
                "DELETE FROM t" to "sql 80",
                "CREATE TABLE t (a INT)" to "sql 80",
                "CREATE OR REPLACE VIEW v AS SELECT 1" to "sql 80",
                "CREATE UNIQUE INDEX i ON t (a)" to "sql 80",
                "ALTER TABLE t ADD b INT" to "sql 80",
                "WITH x AS (SELECT 1) SELECT * FROM x" to "sql 80",
                "Select the files from the list." to "",
                "Create table of contents." to "",
                "SELECTED items FROM the shop" to "",
                "select count(*) from orders" to "sql 80",
                "select t.* from t" to "sql 80",
                "select a from t where b like '*'" to "",
                "Delete from the drive anything where size > 1 GB." to "",
                "Select a seat from the plan where row = 5, please." to "",
                "SELECT a FROM t WHERE b = 1?" to "",
                "SELECT a FROM t WHERE b = 1!" to "",
            )
    }
}
