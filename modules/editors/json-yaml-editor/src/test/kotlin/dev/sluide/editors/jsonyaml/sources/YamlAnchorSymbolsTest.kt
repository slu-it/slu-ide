package dev.sluide.editors.jsonyaml.sources

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.SourceRange
import dev.sluide.editors.intelligence.SourceRenameResult
import dev.sluide.editors.jsonyaml.schema.SCHEMA_TEXT_LIMIT
import dev.sluide.jsonyaml.YamlAnchors
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The mapping of the anchor index to symbols: what is found where, rename's edits and refusals, the cache. */
class YamlAnchorSymbolsTest {
    private val file = Path.of("/p/compose.yaml")
    private val symbols = YamlAnchorSymbols()

    private val sample = "base: &base\n  a: 1\nx:\n  <<: *base\ny:\n  <<: *base\n"

    private fun at(
        text: String,
        offset: Int,
    ) = symbols.symbolAt(file, text, offset) { false }

    private fun range(
        text: String,
        needle: String,
        from: Int = 0,
        skip: Int = 0,
    ): SourceRange {
        val start = text.indexOf(needle, from) + skip
        return SourceRange(start, start + needle.length - skip)
    }

    @Test
    fun `an alias with a bound anchor has the anchor's name as definition and all aliases as usages`() {
        val offset = sample.indexOf("*base") + 2

        val symbol = assertNotNull(at(sample, offset))

        assertEquals("base", symbol.name)
        assertEquals(range(sample, "*base", skip = 1), symbol.nameRange)
        assertEquals(range(sample, "&base", skip = 1), symbol.definition)
        val first = sample.indexOf("*base")
        val second = sample.indexOf("*base", first + 1)
        assertEquals(
            listOf(SourceRange(first + 1, first + 5), SourceRange(second + 1, second + 5)),
            symbol.usages,
        )
        assertTrue(symbol.renamable)
    }

    @Test
    fun `an anchor is its own definition and lists its aliases`() {
        val symbol = assertNotNull(at(sample, sample.indexOf("&base") + 1))

        val name = range(sample, "&base", skip = 1)
        assertEquals(name, symbol.nameRange)
        assertEquals(name, symbol.definition)
        assertEquals(2, symbol.usages.size)
        assertTrue(symbol.renamable)
    }

    @Test
    fun `an undefined alias has no definition and is not renamable, even when the name is defined later`() {
        val text = "a: *gone\nb: &gone 1\nc: *gone\n"

        val symbol = assertNotNull(at(text, text.indexOf("*gone") + 1))

        assertNull(symbol.definition)
        assertEquals(range(text, "*gone", skip = 1), symbol.nameRange)
        assertEquals(emptyList(), symbol.usages)
        assertTrue(!symbol.renamable)
    }

    @Test
    fun `an undefined alias lists the other undefined aliases of its document`() {
        val text = "a: *gone\nb: *gone\nc: *other\n"

        val symbol = assertNotNull(at(text, 4))

        val other = text.indexOf("*gone", 5) + 1
        assertEquals(listOf(SourceRange(other, other + 4)), symbol.usages)
    }

    @Test
    fun `nothing is found on a plain scalar or a key`() {
        assertNull(at(sample, sample.indexOf("a: 1")))
        assertNull(at(sample, 1))
    }

    @Test
    fun `a redefined anchor starts a new group`() {
        val text = "a: &x 1\nb: *x\nc: &x 2\nd: *x\n"

        val first = assertNotNull(at(text, text.indexOf("*x") + 1))
        val second = assertNotNull(at(text, text.lastIndexOf("*x") + 1))

        assertEquals(1, first.usages.size)
        assertEquals(SourceRange(text.indexOf("&x") + 1, text.indexOf("&x") + 2), first.definition)
        assertEquals(SourceRange(text.lastIndexOf("&x") + 1, text.lastIndexOf("&x") + 2), second.definition)
        assertEquals(listOf(SourceRange(text.lastIndexOf("*x") + 1, text.lastIndexOf("*x") + 2)), second.usages)
    }

    @Test
    fun `anchors do not cross documents`() {
        val text = "a: &x 1\n---\nb: *x\n"

        val symbol = assertNotNull(at(text, text.indexOf("*x") + 1))

        assertNull(symbol.definition)
    }

    @Test
    fun `a CRLF text, a BOM and a surrogate pair before the name keep the offsets of the text`() {
        val text = "\uFEFFk: \"😀\"\r\nb: &x 1\r\nc: *x\r\n"
        val anchor = text.indexOf("&x") + 1
        val alias = text.indexOf("*x") + 1

        val symbol = assertNotNull(at(text, alias))

        assertEquals(SourceRange(anchor, anchor + 1), symbol.definition)
        assertEquals(SourceRange(alias, alias + 1), symbol.nameRange)
    }

    @Test
    fun `a text over the schema limit has no symbol`() {
        val text = "a: &x 1\nb: *x\n" + "#".repeat(SCHEMA_TEXT_LIMIT)

        assertNull(at(text, text.indexOf("*x") + 1))
    }

    @Test
    fun `a text of exactly the limit still has symbols`() {
        val head = "a: &x 1\nb: *x\n#"
        val text = head + "#".repeat(SCHEMA_TEXT_LIMIT - head.length)

        assertNotNull(at(text, text.indexOf("*x") + 1))
    }

    @Test
    fun `nameError is the checks of the anchor names`() {
        assertEquals(YamlAnchors.nameError("a b"), symbols.nameError("a b"))
        assertNotNull(symbols.nameError("a b"))
        assertNull(symbols.nameError("ok"))
    }

    private fun rename(
        text: String,
        offset: Int,
        name: String,
    ): SourceRenameResult {
        val symbol = assertNotNull(at(text, offset))
        return symbols.rename(file, text, symbol, name)
    }

    @Test
    fun `renaming from an alias edits the anchor's name and its aliases in text order and leaves the signs`() {
        val result = rename(sample, sample.indexOf("*base") + 1, "common")

        val first = sample.indexOf("*base")
        val second = sample.indexOf("*base", first + 1)
        val anchor = sample.indexOf("&base")
        assertEquals(
            SourceRenameResult.Edits(
                listOf(
                    OffsetEdit(anchor + 1, anchor + 5, "common"),
                    OffsetEdit(first + 1, first + 5, "common"),
                    OffsetEdit(second + 1, second + 5, "common"),
                ),
            ),
            result,
        )
    }

    @Test
    fun `renaming a redefined anchor edits only its own group`() {
        val text = "a: &x 1\nb: *x\nc: &x 2\nd: *x\n"

        val result = rename(text, text.lastIndexOf("&x") + 1, "y")

        val edits = (result as SourceRenameResult.Edits).edits
        assertEquals(listOf(text.lastIndexOf("&x") + 1, text.lastIndexOf("*x") + 1), edits.map { it.start })
    }

    @Test
    fun `an incomplete index refuses`() {
        val text = "a: &x 1\nb: *x\nc: [\n"

        assertEquals(
            SourceRenameResult.Refused("Fix the syntax error first; the file may have more aliases after it."),
            rename(text, text.indexOf("*x") + 1, "y"),
        )
    }

    @Test
    fun `an invalid name refuses with the name check's message`() {
        assertEquals(
            SourceRenameResult.Refused(YamlAnchors.nameError("a b")!!),
            rename(sample, sample.indexOf("*base") + 1, "a b"),
        )
    }

    @Test
    fun `a name that is an anchor of the document refuses`() {
        val text = "a: &x 1\nb: &y 2\nc: *x\n"

        assertEquals(
            SourceRenameResult.Refused("&y already exists in this document."),
            rename(text, text.indexOf("*x") + 1, "y"),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["c: &y 2\n---\na: &x 1\nb: *x\n", "a: &x 1\nb: *x\n---\nc: &y 2\n"])
    fun `a name that is an anchor of another document is allowed, whichever document comes first`(text: String) {
        assertTrue(rename(text, text.indexOf("*x") + 1, "y") is SourceRenameResult.Edits)
    }

    @ParameterizedTest
    @CsvSource("first", "last")
    fun `an undefined alias lists no undefined alias of another document`(which: String) {
        val text = "a: *gone\n---\nb: *gone\n"
        val offset = if (which == "first") text.indexOf("*gone") else text.lastIndexOf("*gone")

        assertEquals(emptyList(), assertNotNull(at(text, offset + 1)).usages)
    }

    @Test
    fun `renaming an undefined alias is refused`() {
        val text = "a: *gone\n"

        assertTrue(rename(text, 4, "y") is SourceRenameResult.Refused)
    }

    @Test
    fun `the second question of the same text does not index again, a new text does`() {
        val count = AtomicInteger()
        val counting =
            YamlAnchorSymbols(
                YamlAnchorIndexCache { text, cancelled ->
                    count.incrementAndGet()
                    YamlAnchors.index(text, cancelled)
                },
            )

        counting.symbolAt(file, sample, 1) { false }
        counting.symbolAt(file, String(sample.toCharArray()), 2) { false }
        assertEquals(1, count.get())

        counting.symbolAt(file, "$sample#", 1) { false }
        assertEquals(2, count.get())
    }

    @Test
    fun `a cancelled index is not remembered`() {
        val count = AtomicInteger()
        val cache =
            YamlAnchorIndexCache { text, cancelled ->
                count.incrementAndGet()
                if (count.get() == 1) null else YamlAnchors.index(text, cancelled)
            }

        assertNull(cache.get(sample) { true })
        assertNotNull(cache.get(sample) { false })
        assertEquals(2, count.get())
    }

    @Test
    fun `an index that was stopped gives no symbol and refuses a rename`() {
        val stopped = YamlAnchorSymbols(YamlAnchorIndexCache { _, _ -> null })
        val symbol = assertNotNull(at(sample, sample.indexOf("*base") + 1))

        assertNull(stopped.symbolAt(file, sample, sample.indexOf("*base") + 1) { false })
        assertEquals(SourceRenameResult.Refused("No anchor found."), stopped.rename(file, sample, symbol, "x"))
    }

    @Test
    fun `rename never tells the index to stop`() {
        var stop = true
        val asking =
            YamlAnchorSymbols(
                YamlAnchorIndexCache { text, cancelled ->
                    stop = cancelled()
                    YamlAnchors.index(text, cancelled)
                },
            )
        val symbol = assertNotNull(at(sample, sample.indexOf("*base") + 1))

        assertTrue(asking.rename(file, sample, symbol, "x") is SourceRenameResult.Edits)
        assertEquals(false, stop)
    }

    @Test
    fun `a text of the same length but other characters is indexed again`() {
        val count = AtomicInteger()
        val counting =
            YamlAnchorSymbols(
                YamlAnchorIndexCache { text, cancelled ->
                    count.incrementAndGet()
                    YamlAnchors.index(text, cancelled)
                },
            )

        counting.symbolAt(file, "a: &x 1\nb: *x\n", 1) { false }
        counting.symbolAt(file, "a: &y 1\nb: *y\n", 1) { false }

        assertEquals(2, count.get())
    }

    @Test
    fun `renaming from an alias renames the anchor of that alias, not the first one`() {
        val text = "a: &x 1\nb: *x\nc: &y 2\nd: *y\n"

        val result = rename(text, text.indexOf("*y") + 1, "z")

        val anchor = text.indexOf("&y") + 1
        val alias = text.indexOf("*y") + 1
        assertEquals(
            SourceRenameResult.Edits(listOf(OffsetEdit(anchor, anchor + 1, "z"), OffsetEdit(alias, alias + 1, "z"))),
            result,
        )
    }

    @Test
    fun `a name that an undefined alias before the anchor uses is allowed, that alias stays undefined`() {
        val text = "a: *other\nb: &base 1\nc: *base\n"

        assertTrue(rename(text, text.indexOf("&base") + 1, "other") is SourceRenameResult.Edits)
    }

    @Test
    fun `a name that an undefined alias of the document uses is refused, it would bind that alias`() {
        val text = "a: &base 1\nb: *other\n"

        assertEquals(
            SourceRenameResult.Refused(
                "*other is used in this document without an anchor; renaming to other would bind it.",
            ),
            rename(text, text.indexOf("&base") + 1, "other"),
        )
    }

    @Test
    fun `a name that an undefined alias of another document uses is allowed`() {
        val text = "a: &base 1\n---\nb: *other\n"

        assertTrue(rename(text, text.indexOf("&base") + 1, "other") is SourceRenameResult.Edits)
    }
}
