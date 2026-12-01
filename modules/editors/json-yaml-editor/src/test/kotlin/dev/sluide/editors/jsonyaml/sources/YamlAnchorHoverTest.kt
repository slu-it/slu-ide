package dev.sluide.editors.jsonyaml.sources

import dev.sluide.editors.intelligence.HoverSource
import dev.sluide.editors.jsonyaml.schema.SCHEMA_TEXT_LIMIT
import dev.sluide.jsonyaml.YamlAnchors
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The anchor part of the YAML hover and its composition with the schema's part. */
class YamlAnchorHoverTest {
    private val file = Path.of("/p/compose.yaml")

    private fun anchorPart(
        text: String,
        offset: Int,
    ): String? = anchorHover(text, offset, checkNotNull(YamlAnchors.index(text) { false }))

    private fun onAlias(text: String) = text.indexOf("*") + 1

    @Test
    fun `an alias shows the anchored scalar in a yaml block and the line of the anchor`() {
        val text = "a: 1\nb: &base hello\nc: *base\n"

        assertEquals(
            "```yaml\nhello\n```\n\nAnchor `&base`, line 2",
            anchorPart(text, onAlias(text)),
        )
    }

    @Test
    fun `a mapping is shown as written with the continuation lines dedented by their common indent`() {
        val text = "defaults: &d\n    a: 1\n    b:\n      c: 2\nuse: *d\n"

        assertEquals(
            "```yaml\na: 1\nb:\n  c: 2\n```\n\nAnchor `&d`, line 1",
            anchorPart(text, onAlias(text)),
        )
    }

    @Test
    fun `a node after the anchor on the same line keeps its first line and dedents the rest`() {
        val text = "k: &d [1,\n     2]\nuse: *d\n"

        assertEquals(
            "```yaml\n[1,\n2]\n```\n\nAnchor `&d`, line 1",
            anchorPart(text, onAlias(text)),
        )
    }

    @Test
    fun `a CRLF text shows the same lines`() {
        val text = "k: &d\r\n  a: 1\r\n  b: 2\r\nuse: *d\r\n"

        assertEquals(
            "```yaml\na: 1\nb: 2\n```\n\nAnchor `&d`, line 1",
            anchorPart(text, onAlias(text)),
        )
    }

    @Test
    fun `more than twenty lines are cut with the number of the rest outside the block`() {
        val body = (1..25).joinToString("\n") { "  k$it: $it" }
        val text = "k: &d\n$body\nuse: *d\n"

        val shown = (1..20).joinToString("\n") { "k$it: $it" }
        assertEquals(
            "```yaml\n$shown\n```\n… 5 more lines\n\nAnchor `&d`, line 1",
            anchorPart(text, onAlias(text)),
        )
    }

    @Test
    fun `exactly twenty lines are not cut`() {
        val body = (1..20).joinToString("\n") { "  k$it: $it" }
        val text = "k: &d\n$body\nuse: *d\n"

        val shown = (1..20).joinToString("\n") { "k$it: $it" }
        assertEquals("```yaml\n$shown\n```\n\nAnchor `&d`, line 1", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `a value with a fence is shown in a longer fence`() {
        val text = "k: &d |\n  ```\n  x\n  ```\nuse: *d\n"

        assertEquals(
            "````yaml\n|\n```\nx\n```\n````\n\nAnchor `&d`, line 1",
            anchorPart(text, onAlias(text)),
        )
    }

    @Test
    fun `a value with a longer fence gets one more backtick than the longest run`() {
        val text = "k: &d \"``````\"\nuse: *d\n"

        assertEquals(
            "```````yaml\n\"``````\"\n```````\n\nAnchor `&d`, line 1",
            anchorPart(text, onAlias(text)),
        )
    }

    @Test
    fun `the line of the anchor counts lines of a CRLF text and of a BOM`() {
        val text = "\uFEFFa: 1\r\nb: 2\r\nc: &x 3\r\nd: *x\r\n"

        assertEquals("```yaml\n3\n```\n\nAnchor `&x`, line 3", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `an anchor name with a backtick is quoted with a longer code span`() {
        val text = "k: &a`b 1\nuse: *a`b\n"

        assertEquals("```yaml\n1\n```\n\nAnchor ``&a`b``, line 1", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `an undefined alias and an anchor have no anchor part`() {
        val text = "a: &x 1\nb: *gone\n"

        assertNull(anchorPart(text, text.indexOf("*gone") + 1))
        assertNull(anchorPart(text, text.indexOf("&x") + 1))
        assertNull(anchorPart(text, 0))
    }

    private fun schemaPart(markdown: String?) = HoverSource { _, _, _, _ -> markdown }

    @Test
    fun `the anchor part comes first and the schema part below a rule`() {
        val text = "a: &x 1\nb: *x\n"
        val hover = YamlHover(schemaPart("schema docs"))

        assertEquals(
            "```yaml\n1\n```\n\nAnchor `&x`, line 1\n\n---\n\nschema docs",
            hover.hover(file, text, text.indexOf("*x") + 1) { false },
        )
    }

    @Test
    fun `either part alone has no rule`() {
        val text = "a: &x 1\nb: *x\n"

        assertEquals(
            "```yaml\n1\n```\n\nAnchor `&x`, line 1",
            YamlHover(schemaPart(null)).hover(file, text, text.indexOf("*x") + 1) { false },
        )
        assertEquals("schema docs", YamlHover(schemaPart("schema docs")).hover(file, text, 0) { false })
        assertNull(YamlHover(schemaPart(null)).hover(file, text, 0) { false })
    }

    @Test
    fun `a text over the limit has no anchor part but keeps the schema's`() {
        val text = "a: &x 1\nb: *x\n" + "#".repeat(SCHEMA_TEXT_LIMIT)

        assertEquals(
            "schema docs",
            YamlHover(schemaPart("schema docs")).hover(file, text, text.indexOf("*x") + 1) { false },
        )
    }

    @Test
    fun `the schema part is asked with the same arguments`() {
        var asked: List<Any> = emptyList()
        val hover = YamlHover(HoverSource { f, t, o, _ -> null.also { asked = listOf(f, t, o) } })

        hover.hover(file, "a: 1\n", 3) { false }

        assertEquals(listOf<Any>(file, "a: 1\n", 3), asked)
    }

    @Test
    fun `blank lines in a block scalar do not count for the common indent`() {
        val text = "k: &d |\n  a\n\n  b\nuse: *d\n"

        assertEquals("```yaml\n|\na\n\nb\n```\n\nAnchor `&d`, line 1", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `a tab counts as one indent character`() {
        val text = "k: &d [1,\n\t2,\n  3]\nuse: *d\n"

        assertEquals("```yaml\n[1,\n2,\n 3]\n```\n\nAnchor `&d`, line 1", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `the fence is longer than the longest run of backticks, wherever it is`() {
        val text = "k: &d [\"a``b````c`\",\n  \"``\"]\nuse: *d\n"

        val hover = checkNotNull(anchorPart(text, onAlias(text)))

        assertTrue(hover.startsWith("`````yaml\n"), hover)
        assertTrue(hover.contains("\n`````\n"), hover)
    }

    @Test
    fun `an anchor name ending in a backtick is padded inside its code span`() {
        val text = "k: &a` 1\nuse: *a`\n"

        assertEquals("```yaml\n1\n```\n\nAnchor ``&a` ``, line 1", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `an anchor name with two separate runs of backticks gets a span longer than both`() {
        val text = "k: &a`b``c 1\nuse: *a`b``c\n"

        assertEquals("```yaml\n1\n```\n\nAnchor ```&a`b``c```, line 1", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `a lone carriage return ends a line for the anchor's line number, a carriage return and line feed once`() {
        val text = "a: 1\rb: 2\r\nc: &x 3\rd: *x\r"

        assertEquals("```yaml\n3\n```\n\nAnchor `&x`, line 3", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `a text of exactly the limit still has the anchor part`() {
        val head = "a: &x 1\nb: *x\n#"
        val text = head + "#".repeat(SCHEMA_TEXT_LIMIT - head.length)

        assertEquals(
            "```yaml\n1\n```\n\nAnchor `&x`, line 1",
            YamlHover(schemaPart(null)).hover(file, text, text.indexOf("*x") + 1) { false },
        )
    }

    @Test
    fun `the common indent is the smallest of the continuation lines, deeper or shallower first`() {
        val text = "k: &d [1,\n    2,\n  3]\nuse: *d\n"

        assertEquals("```yaml\n[1,\n  2,\n3]\n```\n\nAnchor `&d`, line 1", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `the second anchor is shown for an alias of the second anchor`() {
        val text = "a: &x 1\nb: &y 2\nc: *x\nd: *y\n"

        assertEquals("```yaml\n2\n```\n\nAnchor `&y`, line 2", anchorPart(text, text.indexOf("*y") + 1))
    }

    @Test
    fun `a tab line that is shallower than a space line sets the common indent`() {
        val text = "k: &d [1,\n  2,\n\t3]\nuse: *d\n"

        assertEquals("```yaml\n[1,\n 2,\n3]\n```\n\nAnchor `&d`, line 1", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `a line over 200 characters is cut with an ellipsis, also in a megabyte of value`() {
        val text = "k: &d ${"v".repeat(1_000_000)}\nuse: *d\n"

        val hover = checkNotNull(anchorPart(text, onAlias(text)))

        assertEquals("```yaml\n${"v".repeat(200)}…\n```\n\nAnchor `&d`, line 1", hover)
    }

    @Test
    fun `a line of exactly 200 characters is whole`() {
        val text = "k: &d ${"v".repeat(200)}\nuse: *d\n"

        assertEquals("```yaml\n${"v".repeat(200)}\n```\n\nAnchor `&d`, line 1", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `a block over 4000 characters is cut there, then says more`() {
        val body = (1..20).joinToString("\n") { "  k$it: ${"v".repeat(300)}" }
        val text = "k: &d\n$body\nuse: *d\n"

        val hover = checkNotNull(anchorPart(text, onAlias(text)))

        val block = hover.substringAfter("```yaml\n").substringBefore("\n```")
        assertEquals(4000, block.length)
        assertTrue(hover.contains("\n```\n… more\n\nAnchor `&d`, line 1"), hover.takeLast(60))
    }

    @Test
    fun `a block of exactly 4000 characters is whole`() {
        val body = (1..18).joinToString("") { "\n  ${"v".repeat(199)}" }
        val text = "k: &d ${"v".repeat(199)}$body\n  ${"v".repeat(200)}\nuse: *d\n"

        val hover = checkNotNull(anchorPart(text, onAlias(text)))

        assertEquals(4000, hover.substringAfter("```yaml\n").substringBefore("\n```").length)
        assertTrue(!hover.contains("more"), hover.takeLast(60))
    }

    @Test
    fun `a cut inside a surrogate pair drops the half`() {
        val text = "k: &d ${"v".repeat(199)}\uD83D\uDE00\nuse: *d\n"

        assertEquals("```yaml\n${"v".repeat(199)}…\n```\n\nAnchor `&d`, line 1", anchorPart(text, onAlias(text)))
    }

    @Test
    fun `a hover away from an alias never indexes, one on an alias does`() {
        val text = "a: &x 1\nb: *x\nc: 22\n"
        var indexed = 0
        val hover =
            YamlHover(schemaPart(null), YamlAnchorIndexCache { t, c -> YamlAnchors.index(t, c).also { indexed++ } })
        val star = text.indexOf("*x")

        for (offset in listOf(0, 3, text.indexOf("&x") + 1, star - 1, text.length, 99, -1)) {
            hover.hover(file, text, offset) { false }
        }
        assertEquals(0, indexed)

        for (offset in listOf(star, star + 1, star + 2)) {
            assertEquals(
                "```yaml\n1\n```\n\nAnchor `&x`, line 1",
                hover.hover(file, text, offset) { false },
                "offset $offset",
            )
        }
        assertEquals(1, indexed, "one index for the same text")
    }

    @Test
    fun `a hover on the end of an alias name at the end of the text shows the anchor part`() {
        val text = "a: &x 1\nb: *x"

        assertEquals(
            "```yaml\n1\n```\n\nAnchor `&x`, line 1",
            YamlHover(schemaPart(null)).hover(file, text, text.length) { false },
        )
    }

    @Test
    fun `a hover on a star at the very start of the text is looked up`() {
        var indexed = 0
        val hover =
            YamlHover(schemaPart(null), YamlAnchorIndexCache { t, c -> YamlAnchors.index(t, c).also { indexed++ } })

        assertNull(hover.hover(file, "*x\n", 0) { false })

        assertEquals(1, indexed)
    }
}
