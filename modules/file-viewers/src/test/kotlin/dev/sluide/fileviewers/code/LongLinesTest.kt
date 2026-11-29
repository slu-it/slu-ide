package dev.sluide.fileviewers.code

import dev.sluide.fileviewers.Highlighters
import org.fxmisc.richtext.model.ReadOnlyStyledDocument
import org.fxmisc.richtext.model.SegmentOps
import org.fxmisc.richtext.model.SimpleEditableStyledDocument
import org.fxmisc.richtext.model.StyleSpans
import org.fxmisc.richtext.model.StyleSpansBuilder
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LongLinesTest {
    private val none = emptyList<String>()

    /** [count] spans of two characters, `kw` and `str` by turns, which the builder cannot merge. */
    private fun tokens(count: Int): List<Pair<Collection<String>, Int>> =
        List(count) { (if (it % 2 == 0) listOf("kw") else listOf("str")) to 2 }

    private fun spans(parts: List<Pair<Collection<String>, Int>>): StyleSpans<Collection<String>> =
        StyleSpansBuilder<Collection<String>>()
            .apply {
                parts.forEach { (style, length) ->
                    add(style, length)
                }
            }.create()

    /** The styles of [spans] character by character. */
    private fun styles(spans: StyleSpans<Collection<String>>): List<Collection<String>> =
        spans.flatMap { span -> List(span.length) { span.style } }

    /** The styles of [parts] character by character. */
    private fun styles(parts: List<Pair<Collection<String>, Int>>): List<Collection<String>> =
        parts.flatMap { (style, length) -> List(length) { style } }

    @ParameterizedTest
    @CsvSource("1999", "2000")
    fun `a line with up to 2000 spans stays as it is`(count: Int) {
        val spans = spans(tokens(count))

        assertSame(spans, capSpansPerLine(spans, intArrayOf(count * 2)))
    }

    @ParameterizedTest
    @CsvSource("2001", "2500")
    fun `a line with more than 2000 spans keeps the first 2000 and gives the rest no style`(count: Int) {
        val capped = capSpansPerLine(spans(tokens(count)), intArrayOf(count * 2))

        assertEquals(
            styles(tokens(MAX_SPANS_PER_LINE)) + List((count - MAX_SPANS_PER_LINE) * 2) { none },
            styles(capped),
        )
        assertEquals(MAX_SPANS_PER_LINE + 1, capped.spanCount)
    }

    @Test
    fun `the rest of a capped line keeps the masks of secrets and drops every other class`() {
        val masked = listOf("masked")
        val parts =
            tokens(
                2000,
            ) + (listOf("string", "masked") to 4) + (listOf("match") to 1) + (listOf("match", "masked") to 2) +
                tokens(3)

        val capped = capSpansPerLine(spans(parts), intArrayOf(4013))

        assertEquals(
            styles(tokens(2000)) +
                List(4) {
                    masked
                } + listOf(none) + List(2) { masked } + List(6) { none },
            styles(capped),
        )
    }

    @Test
    fun `only the line over the budget loses styles, and its line break keeps its own`() {
        val line = listOf("nl") to 1
        val parts = tokens(10) + line + tokens(2500) + line + tokens(10)

        val capped = capSpansPerLine(spans(parts), intArrayOf(20, 5000, 20))

        val expected =
            styles(tokens(10) + line + tokens(2000)) + List(1000) { none } + styles(listOf(line) + tokens(10))
        assertEquals(expected, styles(capped))
    }

    @Test
    fun `empty lines have no spans of their own`() {
        val line = listOf("nl") to 1
        val parts = listOf(line) + tokens(2500) + line + line + tokens(2001)

        val capped = capSpansPerLine(spans(parts), intArrayOf(0, 5000, 0, 4002))

        val expected =
            styles(listOf(line) + tokens(2000)) + List(1000) { none } + styles(listOf(line, line) + tokens(2000)) +
                List(2) { none }
        assertEquals(expected, styles(capped))
    }

    @Test
    fun `a span over a line break counts on both lines`() {
        // 1999 spans of the first line, then a span over its last two characters, the line break and the first two of
        // the second line, then 1999 spans of the second line: 2000 on each.
        val across = listOf("comment") to 5
        val parts = tokens(1999) + across + tokens(1999)
        val spans = spans(parts)
        assertSame(spans, capSpansPerLine(spans, intArrayOf(4000, 4000)))

        val longer = capSpansPerLine(spans(listOf(listOf("x") to 1) + parts), intArrayOf(4001, 4000))

        val expected =
            styles(listOf(listOf("x") to 1) + tokens(1999)) + List(2) { none } +
                styles(listOf(listOf("comment") to 3) + tokens(1999))
        assertEquals(expected, styles(longer))
    }

    @Test
    fun `the 627k spans of a 2 MiB line of JSON are capped in time linear in the spans`() {
        val json = Highlighters.json
        val small = minifiedJson(1 shl 19)
        val large = minifiedJson(1 shl 21)
        val smallSpans = codeStyleSpans(small, json)
        val largeSpans = codeStyleSpans(large, json)
        repeat(3) { capSpansPerLine(smallSpans, intArrayOf(small.length)) }

        var capped: StyleSpans<Collection<String>>? = null
        val smallTime = cpuTime { capSpansPerLine(smallSpans, intArrayOf(small.length)) }
        val largeTime = cpuTime { capped = capSpansPerLine(largeSpans, intArrayOf(large.length)) }

        assertTrue(largeSpans.spanCount > 600_000, "${largeSpans.spanCount} spans")
        assertEquals(MAX_SPANS_PER_LINE + 1, capped?.spanCount)
        assertTrue(largeTime < 8 * smallTime, "4x the spans took ${largeTime / 1e6} ms against ${smallTime / 1e6} ms")
    }

    /** The CPU time [action] takes on this thread, in nanoseconds. */
    private fun cpuTime(action: () -> Unit): Long {
        val threads = ManagementFactory.getThreadMXBean()
        val start = threads.currentThreadCpuTime
        action()
        return threads.currentThreadCpuTime - start
    }

    /** A document of [text] whose styles are [spans]. */
    private fun document(
        text: String,
        spans: StyleSpans<Collection<String>>,
    ) = SimpleEditableStyledDocument(
        ReadOnlyStyledDocument.fromString(text, none, none, SegmentOps.styledTextOps<Collection<String>>()),
    ).apply { setStyleSpans(0, spans) }

    @Test
    fun `a restyle that leaves its lines within the budget is set as it is`() {
        val doc = document("ab\ncd", spans(listOf(listOf("kw") to 5)))
        val spans = spans(listOf(listOf("str") to 1))
        assertEquals(3 to spans, doc.withinSpanBudget(3, spans))

        // 1000 spans before the restyle, 999 in it and one after it: 2000 on the line.
        val line = doc(tokens(1000) + tokens(1000))
        val restyle = spans(tokens(999))
        val (from, styles) = line.withinSpanBudget(2000, restyle)
        assertEquals(2000, from)
        assertSame(restyle, styles)

        // At the start of the line, nothing before it counts.
        val atStart = spans(tokens(1999))
        assertSame(atStart, line.withinSpanBudget(0, atStart).second)
    }

    /** A document of one line styled by [parts]. */
    private fun doc(parts: List<Pair<Collection<String>, Int>>) =
        document("x".repeat(parts.sumOf { it.second }), spans(parts))

    @Test
    fun `a restyle of part of a line counts the spans the line keeps before and after it`() {
        // The middle line has 1990 spans and a plain rest; 21 more spans in that rest take it over the budget, so the
        // 2000th span of the line is the 9th new one.
        val middle = tokens(1990) + (none to 1020)
        val text = "ab\n" + "x".repeat(5000) + "\ncd"
        val doc = document(text, spans(listOf(listOf("kw") to 3) + middle + (listOf("kw") to 3)))
        val at = 3 + 3980 + 500

        val (from, styles) = doc.withinSpanBudget(at, spans(tokens(10) + (none to 10) + tokens(10)))

        assertEquals(3, from, "from the start of the line")
        doc.setStyleSpans(from, styles)
        // A line break has no style of its own in RichTextFX: it reads as the last style of its line.
        val expected =
            listOf(listOf("kw")) + styles(tokens(1990)) + List(500) { none } + styles(tokens(9)) +
                List(503) { none } + List(2) { listOf("kw") }
        assertEquals(expected, styles(doc.getStyleSpans(0, doc.length())).subList(2, text.length))
    }

    @Test
    fun `a restyle that takes its line to 2001 spans with those before and after it caps the line`() {
        // 1000 spans before the restyle, 999 in it and two after it.
        val line = doc(tokens(2001))

        val (from, styles) = line.withinSpanBudget(2000, spans(tokens(999)))

        assertEquals(0, from)
        line.setStyleSpans(from, styles)
        assertEquals(styles(tokens(2000)) + List(2) { none }, styles(line.getStyleSpans(0, line.length())))
    }

    @Test
    fun `a restyle of the whole text caps each line`() {
        val text = "x".repeat(5000) + "\n" + "y".repeat(10)
        val doc = document(text, spans(listOf(none to text.length)))

        val (from, styles) = doc.withinSpanBudget(0, spans(tokens(2500) + (none to 1) + tokens(5)))

        assertEquals(0, from)
        assertEquals(styles(tokens(2000)) + List(1001) { none } + styles(tokens(5)), styles(styles))
    }

    @Test
    fun `100 KB of JSON in short lines keep every span`() {
        val text =
            (0 until 800).joinToString(",\n", "[\n", "\n]") {
                """  {"id": $it, "name": "item$it", "tags": ["alpha", "beta"], "ok": true, "v": 7.5, "n": null}"""
            }
        val spans = codeStyleSpans(text, Highlighters.json)
        assertTrue(
            text.length > 70_000 && spans.spanCount > 20_000,
            "${text.length} characters, ${spans.spanCount} spans",
        )

        val (from, styles) = document(text, spans(listOf(none to text.length))).withinSpanBudget(0, spans)

        assertEquals(0, from)
        assertEquals(styles(spans), styles(styles))
    }

    @Test
    fun `finds no long line in short lines, nor one of exactly the limit`() {
        assertNull(firstLongLine("ab\ncde\n\nf", max = 3))
        assertNull(firstLongLine("x".repeat(MAX_WRAP_LINE) + "\nab"))
    }

    @ParameterizedTest
    @CsvSource(
        "'ab\ncdef\nghijk', 1, 4",
        "'abcd\nef', 0, 4",
        "'ab\n\nabcdefg', 2, 7",
        "'\nabcd', 1, 4",
    )
    fun `finds the first line over the limit`(
        text: String,
        line: Int,
        length: Int,
    ) {
        assertEquals(LongLine(line, length), firstLongLine(text, max = 3))
    }

    @Test
    fun `the limit is 20,000 characters by default`() {
        assertEquals(LongLine(1, MAX_WRAP_LINE + 1), firstLongLine("ab\n" + "x".repeat(MAX_WRAP_LINE + 1)))
    }
}

/** One line of minified JSON of about [size] characters, as the spike's `gen.py` makes it. */
internal fun minifiedJson(size: Int): String {
    val json = StringBuilder("[")
    var i = 0
    while (json.length < size) {
        if (i > 0) json.append(',')
        json.append("""{"id":$i,"name":"item$i","tags":["alpha","beta"],"ok":${i % 2 == 1},"v":${i * 7}.5,"n":null}""")
        i++
    }
    return json.append(']').toString()
}
