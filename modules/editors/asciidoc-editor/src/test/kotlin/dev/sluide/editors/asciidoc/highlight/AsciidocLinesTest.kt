package dev.sluide.editors.asciidoc.highlight

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The line questions of the highlighter, asked directly with the line ending at the end of the text. */
class AsciidocLinesTest {
    private fun lines(text: String) = AsciidocLines(text)

    private fun listMarkerEnd(text: String) = lines(text).listMarkerEnd(0, text.length)

    @ParameterizedTest
    @CsvSource(
        "'* a', 1",
        "'** a', 2",
        "'***** a', 5",
        "'****** a', -1",
        "'- a', 1",
        "'-- a', -1",
        "'. a', 1",
        "'..... a', 5",
        "'...... a', -1",
        "'*', -1",
        "'*a', -1",
        "'* ', 1",
        "'*\ta', 1",
        "'+ a', -1",
        "'* [ ] a', 5",
        "'* [x] a', 5",
        "'* [*] a', 5",
        "'* [x]', 5",
        "'*  [x] a', 6",
        "'* [x]\ta', 5",
        "'- [x] a', 5",
        "'. [x] a', 1",
        "'* [y] a', 1",
        "'* [x]a', 1",
        "'* [ x] a', 1",
        "'* [x', 1",
        "'* [x ] a', 1",
        "'* x[x] a', 1",
    )
    fun `a symbol list marker ends where its text or checkbox starts`(
        text: String,
        end: Int,
    ) {
        assertEquals(end, listMarkerEnd(text))
    }

    @ParameterizedTest
    @CsvSource(
        "'1. a', 2",
        "'0. a', 2",
        "'9. a', 2",
        "'10. a', 3",
        "'123456789. a', 10",
        "'1234567890. a', 11",
        "'01. a', 3",
        "'1:. a', -1",
        "'1/. a', -1",
        "'19. a', 3",
        "'91. a', 3",
        "'99. a', 3",
        "'1x a', -1",
        "'1: a', -1",
        "'a. a', 2",
        "'z. a', 2",
        "'A. a', 2",
        "'Z. a', 2",
        "'i) a', 2",
        "'i. a', 2",
        "'I. a', 2",
        "'x. a', 2",
        "'1) a', -1",
        "'iv) a', 3",
        "'XII) a', 4",
        "'iiiii) a', 6",
        "'II. a', -1",
        "'mix. a', -1",
        "'iv. a', -1",
        "'XML. a', -1",
        "'ab. a', -1",
        "'abcd) a', -1",
        "'a) a', -1",
        "'m) a', -1",
        "'1.a', -1",
        "'1.', -1",
        "'1. ', 2",
        "'1.\ta', 2",
        "'1', -1",
        "'1 a', -1",
        "'a', -1",
        "'i.e. a', -1",
        "'1.) a', -1",
    )
    fun `an ordered list marker ends after its dot or parenthesis`(
        text: String,
        end: Int,
    ) {
        assertEquals(end, listMarkerEnd(text))
    }

    @ParameterizedTest
    @ValueSource(strings = ["/", ":", "@", "[", "`", "{", "<"])
    fun `a character next to the digits and letters is no list marker`(c: String) {
        assertEquals(-1, listMarkerEnd("$c. a"))
    }

    private fun description(text: String) = lines(text).descriptionMarker(0, text.length)

    @ParameterizedTest
    @CsvSource(
        "'a:: b', 1, 2",
        "'a::', 1, 2",
        "'a::: b', 1, 3",
        "'a:::: b', 1, 4",
        "'a;; b', 1, 2",
        "'a;;', 1, 2",
        "'a ::', 2, 3",
        "'a::b:: c', 4, 5",
        "'a:: b:: c', 1, 2",
        "'a::\tb', 1, 2",
        "'ab:b:: c', 4, 5",
    )
    fun `a description marker is found with its position`(
        text: String,
        first: Int,
        last: Int,
    ) {
        assertEquals(first..last, description(text))
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["a::::: b", "a;;; b", ":: a", ";; a", "a::b", "a;b", "a:", "a", "a:b:c", "", ":", "a:;", "a;:"],
    )
    fun `text without a valid description marker has none`(text: String) {
        assertNull(description(text))
    }

    private fun sectionTitle(text: String) = lines(text).isSectionTitle(0, text.length)

    @ParameterizedTest
    @ValueSource(strings = ["= a", "====== a", "=\ta", "# a", "###### a", "== a b"])
    fun `a marker run and a blank and text make a section title`(text: String) {
        assertTrue(sectionTitle(text), text)
    }

    @ParameterizedTest
    @ValueSource(strings = ["=a", "======= a", "####### a", "= ", "=", "=#a", "== ", "#"])
    fun `other lines are no section title`(text: String) {
        assertFalse(sectionTitle(text), text)
    }

    private fun attributeLine(text: String) = lines(text).isAttributeLine(0, text.length)

    @ParameterizedTest
    @ValueSource(strings = ["[a]", "[[a]]", "[a,b=\"c\"]", "[]", "[#id.role]", "[a[b]c]"])
    fun `one bracket pair around the whole line is an attribute line`(text: String) {
        assertTrue(attributeLine(text), text)
    }

    @ParameterizedTest
    @ValueSource(strings = ["[a] [b]", "[a]b]", "a]", "[a", "[[a]", "]", "[a]x", "x[a]", "[a][b]"])
    fun `other bracket lines are no attribute line`(text: String) {
        assertFalse(attributeLine(text), text)
    }

    private fun source(text: String) = lines(text).sourceOf(0, text.length)

    @ParameterizedTest
    @CsvSource(
        "'[source,java]', java",
        "'[ source , java ]', java",
        "'[source#a,java]', java",
        "'[source.a,java]', java",
        "'[source%a,java]', java",
        "'[source%a%b,c++]', c++",
        "'[,java]', java",
        "'[ , java ]', java",
        "'[plantuml]', plantuml",
        "'[mermaid]', mermaid",
        "'[plantuml,target=x]', plantuml",
        "'[mermaid#a]', mermaid",
        "'[mermaid.a]', mermaid",
        "'[plantuml%a]', plantuml",
    )
    fun `an attribute line names a source language`(
        text: String,
        language: String,
    ) {
        assertEquals(language, assertNotNull(source(text)).language)
    }

    @ParameterizedTest
    @ValueSource(strings = ["[source]", "[source,]", "[source, ]", "[source,x=y]", "[source,java=1]"])
    fun `a source attribute line without a language names none`(text: String) {
        assertNull(assertNotNull(source(text)).language)
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["[]", "[NOTE]", "[#id,java]", "[.role,java]", "[%a,java]", "[,]", "[,x=y]", "[sourcecode,java]"],
    )
    fun `other attribute lines name no source`(text: String) {
        assertNull(source(text), text)
    }

    @Test
    fun `a language name is trimmed and may not be empty or named`() {
        assertEquals("java", lines("").languageName(" java "))
        assertEquals("c++", lines("").languageName("c++"))
        assertNull(lines("").languageName(""))
        assertNull(lines("").languageName("  "))
        assertNull(lines("").languageName("a=b"))
    }

    @ParameterizedTest
    @CsvSource(
        "'[NOTE]', 1, 6, true",
        "'[NOTE,a]', 1, 8, true",
        "'[NOTES]', 1, 7, false",
        "'[NOTE', 1, 5, false",
        "'[NOTE:]', 1, 7, false",
    )
    fun `a label is followed by a closing bracket or a comma`(
        text: String,
        at: Int,
        end: Int,
        expected: Boolean,
    ) {
        assertEquals(expected, lines(text).isLabelAt("NOTE", at, end))
    }

    @Test
    fun `a label must be at the position`() {
        assertFalse(lines("[xNOTE]").isLabelAt("NOTE", 1, 7))
        assertTrue(lines("[xNOTE]").isLabelAt("NOTE", 2, 7))
    }

    @Test
    fun `a run is every character of the range`() {
        assertTrue(lines("----").isRun(0, 4, '-'))
        assertTrue(lines("a--b").isRun(1, 3, '-'))
        assertTrue(lines("abc").isRun(1, 1, 'x'))
        assertFalse(lines("--x-").isRun(0, 4, '-'))
        assertFalse(lines("x---").isRun(0, 4, '-'))
        assertFalse(lines("---x").isRun(0, 4, '-'))
    }

    @Test
    fun `the indent ends at the first character that is no blank`() {
        assertEquals(0, lines("a").indentEnd(0, 1))
        assertEquals(2, lines("  a").indentEnd(0, 3))
        assertEquals(2, lines(" \ta").indentEnd(0, 3))
        assertEquals(3, lines("   ").indentEnd(0, 3))
        assertEquals(2, lines("   ").indentEnd(0, 2))
        assertEquals(3, lines("x  y").indentEnd(1, 4))
    }

    @Test
    fun `the next line starts after the line feed and not after the end of the text`() {
        assertEquals(2, lines("a\nb").nextLine(1))
        assertEquals(3, lines("a\nb").nextLine(3))
        assertEquals(1, lines("a").nextLine(1))
        assertEquals(1, lines("\n\n").nextLine(0))
    }

    @Test
    fun `a line ends at its line feed or at the end of the text`() {
        assertEquals(1, lines("a\nb").lineEnd(0))
        assertEquals(1, lines("a\nb").lineEnd(1))
        assertEquals(3, lines("a\nb").lineEnd(2))
        assertEquals(3, lines("a\nb").lineEnd(3))
        assertEquals(0, lines("\nb").lineEnd(0))
    }

    @Test
    fun `a line is trimmed of blanks and carriage returns at its end only`() {
        assertEquals(1, lines("a \t\r\nb").trimmedLineEnd(0, 4))
        assertEquals(2, lines(" a\nb").trimmedLineEnd(0, 2))
        assertEquals(0, lines("  \nb").trimmedLineEnd(0, 2))
        assertEquals(3, lines("x  \nb").trimmedLineEnd(3, 3))
        assertEquals(2, lines("xy\r").trimmedLineEnd(0, 3))
        assertEquals(1, lines("a\tb\n").trimmedLineEnd(1, 2))
    }

    @Test
    fun `the line break before an end is taken away`() {
        assertEquals(1, lines("a\n").withoutBreak(2))
        assertEquals(1, lines("a\r\n").withoutBreak(3))
        assertEquals(1, lines("a").withoutBreak(1))
        assertEquals(2, lines("a\n\n").withoutBreak(3))
        assertEquals(0, lines("\n").withoutBreak(1))
        assertEquals(0, lines("\n").withoutBreak(0))
        assertEquals(1, lines("a\r").withoutBreak(2))
        assertEquals(0, lines("\r\n").withoutBreak(2))
    }

    @Test
    fun `two lines are the same if they have the same text`() {
        val text = "ab\nab\nac\nabc"
        assertTrue(lines(text).sameLine(3, 5, 0, 2))
        assertFalse(lines(text).sameLine(6, 8, 0, 2))
        assertFalse(lines(text).sameLine(9, 12, 0, 2))
        assertFalse(lines(text).sameLine(3, 4, 0, 2))
    }

    @Test
    fun `the closing line is the first line from the position that the check accepts`() {
        val text = "a\n--\nb\n--\n"
        val accepts = { start: Int, end: Int -> text.substring(start, end) == "--" }
        assertEquals(2, lines(text).closingLine(0, accepts))
        assertEquals(2, lines(text).closingLine(2, accepts))
        assertEquals(7, lines(text).closingLine(3, accepts))
        assertEquals(-1, lines(text).closingLine(8, accepts))
        assertEquals(-1, lines("a\n--").closingLine(0) { _, _ -> false })
    }

    @Test
    fun `the closing line check sees the line without its blanks and carriage return`() {
        val seen = mutableListOf<String>()
        val text = "a \r\n\r\n  \nb"
        lines(text).closingLine(0) { start, end -> seen.add(text.substring(start, end)).let { false } }
        assertEquals(listOf("a", "", "", "b"), seen)
    }

    @Test
    fun `a closing line at the end of the text is found and none after it`() {
        val text = "a\n"
        assertEquals(-1, lines(text).closingLine(2) { start, end -> end == start })
        assertEquals(0, lines(text).closingLine(0) { start, end -> end - start == 1 })
    }

    @ParameterizedTest
    @CsvSource(
        "'*\t[x] a', 5",
        "'* \t[x] a', 6",
        "'* (x] a', 1",
        "'* [x) a', 1",
        "'* [xx] a', 1",
        "'* [x]a', 1",
    )
    fun `a checklist box needs its brackets and a blank after it`(
        text: String,
        end: Int,
    ) {
        assertEquals(end, listMarkerEnd(text))
    }
}
