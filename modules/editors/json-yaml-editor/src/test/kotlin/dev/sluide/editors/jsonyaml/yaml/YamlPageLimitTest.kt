package dev.sluide.editors.jsonyaml.yaml

import org.jsoup.Jsoup
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The page cap ([YamlRenderer.MAX_PAGE_CHARS]): what a page holds however long the paths of its folds get. */
class YamlPageLimitTest {
    private fun list(
        item: String,
        times: Int,
    ) = List(times) { item }.joinToString(", ")

    /** A bomb of `[x]` folds, [levels] deep and ten wide: its last level has 10^(levels-1) of them. */
    private fun bomb(levels: Int) =
        "l1: &l1 [x]\n" + (2..levels).joinToString("") { "l$it: &l$it [${list("*l${it - 1}", 10)}]\n" }

    private val cap = YamlRenderer.MAX_PAGE_CHARS

    /** Whatever else a page carries (stylesheet, script) besides its tree. */
    private val frame = 100_000

    private val many = (1..50).joinToString("") { "k$it:\n  - $it\n" }

    private fun page(
        text: String,
        resolved: Boolean,
    ) = YamlRenderer.render(text, false, emptySet(), YamlRenderer.MAX_NODES, resolved)

    private fun limited(
        text: String,
        limit: Int,
        maxNodes: Int = YamlRenderer.MAX_NODES,
        collapsed: Set<String> = emptySet(),
    ) = YamlRenderer.render(text, false, collapsed, maxNodes, false, limit)

    private fun assertCut(html: String) {
        assertTrue(html.length <= cap + frame, "page of ${html.length} chars")
        assertTrue(html.contains("Showing the first part of the page"), "no note")
    }

    @Test
    fun `folds under a long key of the resolved view end at the cap, with the note`() {
        assertCut(page(bomb(4) + "? ${"k".repeat(40_000)}\n: *l4\n", true))
    }

    @Test
    fun `folds under a copied long key end at the cap, with the note`() {
        assertCut(page(bomb(3) + "t: &t {? ${"k".repeat(40_000)} : *l3}\nu: [${list("*t", 10)}]\n", true))
    }

    @Test
    fun `folds under a long key of the written view end at the cap, with the note`() {
        assertCut(page("? ${"k".repeat(20_000)}\n: [${list("[1]", 2500)}]\n", false))
    }

    @Test
    fun `copies of a long scalar end at the cap, with the note`() {
        assertCut(page("s: &s \"${"x".repeat(20_000)}\"\nl: [${list("*s", 2000)}]\n", true))
    }

    @Test
    fun `a page ends before the row that would pass the limit and its open folds are closed`() {
        val html = limited(many, 1000)
        val doc = Jsoup.parse(html)
        val tree = html.substringAfter("<div class=\"fold-tree\">").substringBefore("<p class=\"fold-note\">").length

        // The tree and its closing tag: the limit counts the rows, not that.
        assertTrue(tree <= 1000 + "</div>".length + 40, "tree of $tree chars")
        assertTrue(tree > 1000 - 160, "the next row would have fitted: $tree chars")
        assertEquals(doc.select("details").size, Regex("</details>").findAll(html).count())
        assertTrue(doc.selectFirst("p.fold-note")?.text()?.contains("Showing the first part of the page") == true)
        assertTrue(doc.select("details").size in 1..49)
    }

    @Test
    fun `a page that fits the limit is not cut`() {
        assertNull(Jsoup.parse(limited("a: 1\nb: [x]\n", 100_000)).selectFirst("p.fold-note"))
    }

    @Test
    fun `a page cut by the limit keeps the folds it was given for the next render`() {
        assertNotNull(Jsoup.parse(limited(many, 1000, collapsed = setOf("/0/k40"))).getElementById("fold-state"))
    }

    @Test
    fun `a page cut by the limit and by the node cap says the limit`() {
        val doc = Jsoup.parse(limited(many, 1000, maxNodes = 120))

        assertTrue(
            doc
                .select("p.fold-note")
                .single()
                .text()
                .contains("Showing the first part"),
        )
    }

    private val mixed =
        "k1:\n  - 1\nk2: x\n? [a, [b]]\n: [y]\n" +
            // A complex key whose own row is long, so that what follows it would still fit where it was cut.
            "? &${"a".repeat(400)} [a]\n: [y]\n? &${"b".repeat(400)} [a]\n: x\n" +
            "ml: |\n  ${"m".repeat(300)}\n  s\n" +
            "${"long".repeat(60)}: 1\nk4:\n  - 4\nk5: z\n"

    /** The rows of the tree: what the sink wrote, between its opening `div` and the closing one (before the note). */
    private fun rows(html: String): String {
        val tree = html.substringAfter("<div class=\"fold-tree\">")
        val end = listOf("</div><p", "</div>\n<script>").map { tree.indexOf(it) }.filter { it >= 0 }.min()
        return tree.substring(0, end)
    }

    private fun lines(html: String) =
        Regex("data-line=\"(\\d+)\"").findAll(rows(html)).map { it.groupValues[1] }.toList()

    @Test
    fun `at every limit the page is a balanced prefix of the whole one, cut exactly where the rows pass it`() {
        val whole = limited(mixed, 10_000_000)
        val wholeLines = lines(whole)
        val fitting = rows(whole).length

        for (limit in 0..fitting + 3) {
            val html = limited(mixed, limit)
            val prefix = lines(html)

            assertEquals(wholeLines.take(prefix.size), prefix, "limit $limit")
            for (tag in listOf("details", "div")) {
                assertEquals(
                    Regex("<$tag[ >]").findAll(rows(html)).count(),
                    Regex("</$tag>").findAll(rows(html)).count(),
                    "$tag at limit $limit",
                )
            }
            assertEquals(limit < fitting, html.contains("Showing the first part of the page"), "note at limit $limit")
        }
    }

    @Test
    fun `a cut page that is incomplete keeps its folds once, one that has none gives none`() {
        val invalid = limited(many + "z: [\n", 1000, collapsed = setOf("/0/k40"))

        assertEquals(1, Regex("id=\"fold-state\"").findAll(invalid).count())
        assertNull(Jsoup.parse(limited(many, 1000)).getElementById("fold-state"))
    }

    /** A sink that is full after [after] lines and folds and counts what the layout still gives it. */
    private class Counting(
        private val after: Int,
    ) : YamlSink {
        var calls = 0
        var late = 0

        override val full get() = calls >= after

        override fun line(
            parts: List<YamlPart>,
            line: Int?,
            offset: Int?,
            end: String,
        ) {
            if (full) late++
            calls++
        }

        override fun open(
            parts: List<YamlPart>,
            line: Int,
            offset: Int,
            path: String?,
            size: String,
            end: String,
        ) {
            if (full) late++
            calls++
        }

        override fun close() {}
    }

    @Test
    fun `the layout gives a full sink nothing more, and stops before it builds more paths`() {
        val documents = YamlParser.parse(many + "---\n" + many, YamlRenderer.MAX_NODES).documents

        for (after in listOf(0, 1, 7, 40, 99)) {
            val sink = Counting(after)

            YamlLayout(sink).write(documents)

            assertEquals(0, sink.late, "after $after")
            assertEquals(after, sink.calls, "after $after")
        }
    }

    @Test
    fun `a page cut under a huge key takes no time for the folds it leaves out`() {
        val key = "k".repeat(4_000_000)
        val threads = ManagementFactory.getThreadMXBean()

        // The CPU time of one page on this thread, and the page.
        fun timed(
            text: String,
            isResolved: Boolean,
        ): Pair<Long, String> {
            val start = threads.currentThreadCpuTime
            val html = page(text, isResolved)
            return threads.currentThreadCpuTime - start to html
        }

        for (isResolved in listOf(true, false)) {
            fun text(folds: Int) =
                if (isResolved) {
                    "l1: &l1 [x]\n? $key\n: [${list("*l1", folds)}]\n"
                } else {
                    "? $key\n: [${list("[1]", folds)}]\n"
                }
            val (fewNanos, few) = timed(text(490), isResolved)
            val (manyNanos, many) = timed(text(49_000), isResolved)

            assertTrue(few.contains("Showing the first part of the page"), "resolved $isResolved")
            assertTrue(many.contains("Showing the first part of the page"), "resolved $isResolved")
            // Both pages are cut after their first folds, so 100 times the folds left out cost next to nothing. The
            // old walk built the path of every fold left out: 13 s for 49,000. Compared with the few-fold page in the
            // same run instead of a limit in ms: 3 s left no room over the 1.7 s each page takes here (3.5 s on CI).
            assertTrue(
                manyNanos < 3 * fewNanos,
                "resolved $isResolved: ${manyNanos / 1_000_000} ms against ${fewNanos / 1_000_000} ms",
            )
        }
    }

    @Test
    fun `the closed folds a cut page keeps are capped too`() {
        val collapsed = (1..40).map { "/0/${"p".repeat(300)}$it" }.toSet()
        val state = Jsoup.parse(limited("a: 1\nb: [\n", 1000, collapsed = collapsed)).getElementById("fold-state")

        assertTrue(state!!.attr("data-collapsed").length in 1..1000, "${state.attr("data-collapsed").length} chars")
    }

    @Test
    fun `a cut page keeps the closed folds it lacks before those it shows`() {
        val keys = (1..50).map { "k${"x".repeat(100)}$it" }
        val text = keys.joinToString("") { "$it:\n  - 1\n" }
        val collapsed = keys.map { "/0/$it" }.toSet()
        val limit = 3000

        val page = limited(text, limit, collapsed = collapsed)
        val shown = Regex("data-path=\"([^\"]+)\"").findAll(rows(page)).map { it.groupValues[1] }.toSet()
        val state = Jsoup.parse(page).getElementById("fold-state")!!.attr("data-collapsed")
        val kept = Regex("\"([^\"]+)\"").findAll(state).map { it.groupValues[1] }.toSet()

        assertTrue(shown.size in 1..49, "${shown.size} shown")
        assertTrue(shown.none { it in kept }, "a shown fold is kept")
        assertEquals((collapsed - shown).sorted().first(), kept.minOf { it }, "the folds the page lacks come first")
    }

    @Test
    fun `the fold a cut page left out is among the closed folds it keeps first`() {
        val keys = (1..10).map { "k%02d${"x".repeat(400)}".format(it) }
        val text = keys.joinToString("") { "$it:\n  - 1\n" }
        val collapsed = keys.map { "/0/$it" }.toSet()
        // The least limit that holds the first fold and its item: the next fold is then the one that did not fit.
        val limit =
            (500..3000).first {
                Regex("data-path").findAll(rows(limited(text, it))).count() == 1 &&
                    rows(limited(text, it)).contains(">1<")
            }
        val page = limited(text, limit, collapsed = collapsed)
        val state = Jsoup.parse(page).getElementById("fold-state")!!.attr("data-collapsed")
        val kept = Regex("\"([^\"]+)\"").findAll(state).map { it.groupValues[1] }.toList()

        assertEquals(listOf("/0/${keys[1]}", "/0/${keys[2]}"), kept.take(2), "limit $limit")
        assertTrue("/0/${keys[0]}" !in kept)
    }
}
