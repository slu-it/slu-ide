package dev.sluide.jsonyaml

import org.yaml.snakeyaml.error.Mark
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.parser.ParserException
import org.yaml.snakeyaml.reader.ReaderException
import kotlin.test.Test
import kotlin.test.assertEquals

/** How a SnakeYAML exception becomes a message and an offset, also for the shapes real text rarely raises. */
class YamlProblemTest {
    // Three lines: "ab\n" (0..2), "cd\n" (3..5), "ef" (6..7)
    private val text = "ab\ncd\nef"
    private val offsets = YamlOffsets(text)

    private fun mark(index: Int) = Mark("t", index, 0, 0, IntArray(0), 0)

    private fun problem(e: YAMLException) = yamlProblem(e, offsets, text.length)

    @Test
    fun `a context on an earlier line is named as the thing that started there`() {
        val p = problem(ParserException("while parsing a block mapping", mark(0), " boom ", mark(4)))
        assertEquals(4, p.offset)
        assertEquals("boom; the block mapping started on line 1", p.message)
    }

    @Test
    fun `the article of the context is dropped`() {
        val p = problem(ParserException("while scanning an anchor", mark(3), "boom", mark(7)))
        assertEquals("boom; the anchor started on line 2", p.message)
    }

    @Test
    fun `a context that is not a while phrase is quoted with its line`() {
        val p = problem(ParserException("somewhere", mark(0), "boom", mark(4)))
        assertEquals("boom; somewhere on line 1", p.message)
    }

    @Test
    fun `a context on the line of the problem is left out`() {
        assertEquals("boom", problem(ParserException("while parsing a flow node", mark(3), "boom", mark(4))).message)
    }

    @Test
    fun `without a problem the context is the message and no line is named`() {
        val p = problem(ParserException("while parsing a block mapping", mark(0), null, mark(4)))
        assertEquals("while parsing a block mapping", p.message)
        assertEquals(4, p.offset)
    }

    @Test
    fun `without a context no line is named`() {
        assertEquals("boom", problem(ParserException(null, mark(0), "boom", mark(4))).message)
    }

    @Test
    fun `without a context mark no line is named`() {
        assertEquals("boom", problem(ParserException("while parsing a flow node", null, "boom", mark(4))).message)
    }

    @Test
    fun `without a problem mark the context mark places the problem`() {
        assertEquals(3, problem(ParserException("while parsing a flow node", mark(3), "boom", null)).offset)
    }

    @Test
    fun `without any mark the problem is at the end of the text`() {
        val p = problem(ParserException("while parsing a flow node", null, "boom", null))
        assertEquals(text.length, p.offset)
        assertEquals("boom", p.message)
    }

    @Test
    fun `without a problem and a context it says invalid YAML`() {
        assertEquals("invalid YAML", problem(ParserException(null, null, null, null)).message)
    }

    @Test
    fun `a reader problem names the code point and sits at its position`() {
        val withEmoji = YamlOffsets("😀\u0001")
        val p = yamlProblem(ReaderException("t", 1, 1, "special characters are not allowed"), withEmoji, 3)
        assertEquals(2, p.offset)
        assertEquals("the character U+0001 is not allowed in YAML", p.message)
    }

    @Test
    fun `other exceptions say the first line of their message at the end`() {
        val p = problem(YAMLException("  first line \nsecond"))
        assertEquals(text.length, p.offset)
        assertEquals("first line", p.message)
    }

    @Test
    fun `an exception without a usable message says invalid YAML`() {
        assertEquals("invalid YAML", problem(YAMLException("  ")).message)
        assertEquals("invalid YAML", problem(YAMLException(null as String?)).message)
    }
}
