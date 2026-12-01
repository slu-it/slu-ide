package dev.sluide.editors.jsonyaml.yaml

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The page of the resolved view ([YamlRenderer.render] with `resolved`), laid out by [YamlLayout]. */
class YamlResolvedPageTest {
    private fun page(
        text: String,
        collapsed: Set<String> = emptySet(),
        maxNodes: Int = YamlRenderer.MAX_NODES,
    ): Document = Jsoup.parse(YamlRenderer.render(text, false, collapsed, maxNodes, true))

    /** The text of a row as shown, its tail and note left out. */
    private fun text(row: Element): String =
        row
            .clone()
            .also { it.select(".tail, .from").remove() }
            .wholeText()
            .trim()

    /** The rows (a summary, or a div that is no container) of [doc] in order, each with whether it is a copy. */
    private fun rows(doc: Document) =
        doc.select(".fold-tree summary, .fold-tree div:not(.children)").map {
            text(it) to
                (it.hasClass("copied") || it.parent()?.hasClass("copied") == true)
        }

    private fun notes(doc: Document) = doc.select("span.annotation.from").map { it.text() }

    private val merged = "base: &base\n  x: 1\n  y: 2\nd:\n  <<: *base\n  z: 3\n"

    @Test
    fun `merged rows are copies, the rows around them are not`() {
        val expected =
            listOf(
                "base: &base" to false,
                "x: 1" to false,
                "y: 2" to false,
                "d:" to false,
                "x: 1" to true,
                "y: 2" to true,
                "z: 3" to false,
            )

        assertEquals(expected, rows(page(merged)))
    }

    @Test
    fun `each merged entry has the note of its alias`() {
        assertEquals(listOf("from *base", "from *base"), notes(page(merged)))
    }

    @Test
    fun `an alias value shows its copy under the key, with the note on the key's row only`() {
        val doc = page("a: &a\n  k: [1]\nb: *a\n")

        assertEquals(
            listOf(
                "a: &a" to false,
                "k:" to false,
                "- 1" to false,
                "b:" to false,
                "k:" to true,
                "- 1" to true,
            ),
            rows(doc),
        )
        assertEquals(listOf("from *a"), notes(doc))
        assertEquals(1, doc.select("summary")[2].select(".from").size)
    }

    @Test
    fun `a scalar alias shows its value and the note on its row`() {
        val doc = page("a: &a 5\nb: *a\n")

        assertEquals(listOf("a: &a 5", "b: 5"), doc.select(".fold-tree div:not(.children)").map { text(it) })
        assertEquals(listOf("from *a"), notes(doc))
    }

    @Test
    fun `a sequence item that is an alias of a mapping is a copy with its note`() {
        val doc = page("a: &a {k: 1}\ns:\n  - *a\n  - 2\n")

        assertEquals(listOf("- k: 1" to true, "- 2" to false), rows(doc).takeLast(2))
        assertEquals(listOf("from *a"), notes(doc))
    }

    @Test
    fun `aliases inside a copy get their note too`() {
        val doc = page("a: &a [1]\nb: &b [*a]\nc: *b\n")

        assertEquals(listOf("from *a", "from *b", "from *a"), notes(doc))
    }

    @Test
    fun `a recursive alias stays an alias and says so`() {
        val doc = page("a: &a [1, *a]\n")

        assertEquals(listOf("a: &a" to false, "- 1" to false, "- *a (recursive)" to false), rows(doc))
        assertTrue(notes(doc).isEmpty())
    }

    @Test
    fun `fold paths of copies have a segment with a tilde, no written path has one`() {
        val doc = page("a: &a\n  k:\n    j: 1\nb: *a\nc:\n  <<: *a\n")
        val paths = doc.select("details[data-path]").map { it.attr("data-path") }

        assertEquals(listOf("/0/a", "/0/a/k", "/0/b", "/0/b/~2k", "/0/c", "/0/c/~2k"), paths)
        assertEquals(paths.size, paths.toSet().size)
    }

    @Test
    fun `a copied path never equals a written one, also where a written key starts with a tilde`() {
        val doc = page("b: &b {0k: [1]}\nm: {\"~k\": [2], <<: *b}\n")
        val paths = doc.select("details[data-path]").map { it.attr("data-path") }

        assertEquals(listOf("/0/b", "/0/b/0k", "/0/m", "/0/m/~0k", "/0/m/~20k"), paths)
        assertEquals(paths.size, paths.toSet().size)
    }

    @Test
    fun `a copy starts closed when its path is in the folds of the resolved view`() {
        val doc = page("a: &a\n  k:\n    j: 1\nb: *a\n", setOf("/0/b/~2k"))

        assertEquals(listOf("/0/b/~2k"), doc.select("details[data-path]:not([open])").map { it.attr("data-path") })
    }

    @Test
    fun `copied rows sit at the line and offset of their alias`() {
        val text = "a: &a\n  k: 1\nb: *a\nc:\n  <<: *a\n"
        val copies = page(text).select(".copied")

        assertEquals(listOf("2", "4"), copies.map { it.attr("data-line") })
        assertEquals(listOf(text.indexOf("*a"), text.lastIndexOf("*a")), copies.map { it.attr("data-offset").toInt() })
    }

    @Test
    fun `the rows of a copied multi-line scalar all sit on the line of its alias`() {
        val copies = page("a: &a |\n  one\n  two\nc: *a\n").select(".copied")

        assertEquals(2, copies.size)
        assertEquals(listOf("3", "3"), copies.map { it.attr("data-line") })
    }

    @Test
    fun `a page that is not resolved has no copies and keeps its aliases`() {
        val doc = Jsoup.parse(YamlRenderer.render(merged, false))

        assertTrue(doc.select(".copied, .from").isEmpty())
        assertEquals(
            listOf("base: &base", "x: 1", "y: 2", "d:", "<<: *base", "z: 3").map { it to false },
            rows(doc),
        )
    }

    @Test
    fun `an expansion cut at the node cap says so`() {
        val doc = page("a: &a [1, 2, 3]\nb: *a\nc: *a\n", maxNodes = 8)

        assertEquals("Showing the first 8 nodes.", doc.selectFirst("p.fold-note")?.text())
    }

    @Test
    fun `an invalid text shows its error above what was read, resolved`() {
        val doc = page("a: &a 1\nb: *a\nc: [\n")

        assertNotNull(doc.selectFirst("p.fold-error"))
        assertTrue(rows(doc).contains("b: 1" to false))
    }

    @Test
    fun `item copies have paths of their own, so have their items`() {
        val doc = page("a: &a [[1]]\ns:\n  - *a\n  - *a\n")
        val paths = doc.select("details[data-path]").map { it.attr("data-path") }

        assertEquals(
            listOf("/0/a", "/0/a/0", "/0/s", "/0/s/~20", "/0/s/~20/~20", "/0/s/~21", "/0/s/~21/~20"),
            paths,
        )
    }

    @Test
    fun `a merged entry with a complex key has the note on its first row`() {
        val doc = page("b: &b {? [1] : q}\nd:\n  <<: *b\n")

        assertEquals(listOf("from *b"), notes(doc))
        assertTrue(
            doc
                .select(".copied")
                .first()
                ?.select(".from")
                ?.isNotEmpty() == true,
        )
    }

    @Test
    fun `an alias value of a complex key has the note on the value's row`() {
        val doc = page("a: &a x\nb:\n  ? [1]\n  : *a\n")

        assertEquals(listOf("from *a"), notes(doc))
        assertTrue(doc.select(".fold-tree div:not(.children):has(.from)").map { text(it) } == listOf(": x"))
    }

    @Test
    fun `a merged first entry of an item is a copy on the item's row, the note there`() {
        val doc = page("a: &a {k: 1}\ns:\n  - <<: *a\n    z: 2\n")

        assertEquals(listOf("- k: 1" to true, "z: 2" to false), rows(doc).takeLast(2))
        assertEquals(listOf("from *a"), notes(doc))
    }

    @Test
    fun `an alias value of the first entry of an item puts the note on the item's row`() {
        val doc = page("a: &a 5\ns:\n  - k: *a\n")

        assertEquals("- k: 5" to false, rows(doc).last())
        assertEquals(listOf("from *a"), notes(doc))
    }

    @Test
    fun `an empty or blank text is an empty file also when resolved`() {
        assertEquals("Empty file", page("").selectFirst("p.fold-note")?.text())
        assertEquals("Empty file", page(" \n").selectFirst("p.fold-note")?.text())
        assertNull(page("").getElementById("fold-state"))
    }

    @Test
    fun `the collections inside a complex key are no folds`() {
        val doc = page("? [a, [b], {c: [d]}]\n: [e]\n")

        assertEquals(listOf("/0/?0"), doc.select("details[data-path]").map { it.attr("data-path") })
    }

    @Test
    fun `a complex key whose value the cut left out shows without it`() {
        val doc = page("? [1]\n: x\n", maxNodes = 3)

        assertEquals(listOf("?", "- 1"), rows(doc).map { it.first })
        assertEquals("Showing the first 3 nodes.", doc.selectFirst("p.fold-note")?.text())
    }

    @Test
    fun `an item whose first value the cut left out shows without it`() {
        val doc = page("- a: 1\n", maxNodes = 3)

        assertEquals(listOf("- a:"), rows(doc).map { it.first })
    }
}
