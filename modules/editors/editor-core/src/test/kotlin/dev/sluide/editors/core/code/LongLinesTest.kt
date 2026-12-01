package dev.sluide.editors.core.code

import dev.sluide.editors.core.CoreHighlighters
import org.fxmisc.richtext.model.PlainTextChange
import org.fxmisc.richtext.model.ReadOnlyStyledDocument
import org.fxmisc.richtext.model.Replacement
import org.fxmisc.richtext.model.SegmentOps
import org.fxmisc.richtext.model.SimpleEditableStyledDocument
import org.fxmisc.richtext.model.StyleSpans
import org.fxmisc.richtext.model.StyleSpansBuilder
import org.fxmisc.richtext.model.StyledDocument
import org.junit.jupiter.api.assertDoesNotThrow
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
        val json = CoreHighlighters.json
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
        val spans = codeStyleSpans(text, CoreHighlighters.json)
        assertTrue(
            text.length > 70_000 && spans.spanCount > 20_000,
            "${text.length} characters, ${spans.spanCount} spans",
        )

        val (from, styles) = document(text, spans(listOf(none to text.length))).withinSpanBudget(0, spans)

        assertEquals(0, from)
        assertEquals(styles(spans), styles(styles))
    }

    /**
     * The changes [replacements] (start, end, text; each in the text the one before left, from the end as `applyEdits`
     * makes them) make in one multi-change of a document of [text], as `multiPlainChanges` gives them, and the document.
     */
    private fun multiChange(
        text: String,
        vararg replacements: Triple<Int, Int, String>,
    ): Pair<StyledDocument<*, *, *>, List<PlainTextChange>> {
        val doc = document(text, spans(listOf(none to text.length)))
        var changes = emptyList<PlainTextChange>()
        doc.multiPlainChanges().subscribe { changes = it }
        doc.replaceMulti(
            replacements.map { (start, end, inserted) ->
                Replacement(
                    start,
                    end,
                    ReadOnlyStyledDocument.fromString(inserted, none, none, SegmentOps.styledTextOps()),
                )
            },
        )
        return doc to changes
    }

    @Test
    fun `a multi-change's earlier changes are measured where the later ones moved them`() {
        val (doc, changes) = multiChange("aaaa\nb\nc", Triple(8, 8, "y".repeat(30)), Triple(0, 0, "x\n".repeat(20)))

        assertEquals(LongLine(22, 31), doc.longLineTouchedBy(changes, max = 20))

        // A later change at the same offset goes before the earlier one.
        val (same, atStart) = multiChange("aaaa\nb\nc", Triple(0, 0, "y".repeat(30)), Triple(0, 0, "x\n".repeat(20)))
        assertEquals(LongLine(20, 34), same.longLineTouchedBy(atStart, max = 20))

        // Measured at the moved offset only: the later change ends before the earlier one's line break.
        val (moved, apart) =
            multiChange("aaaa\nb\nc", Triple(0, 0, "\n" + "y".repeat(30)), Triple(0, 0, "x\n".repeat(20)))
        assertEquals(LongLine(21, 34), moved.longLineTouchedBy(apart, max = 20))

        // A later change after the start of the text moves it as well.
        val (inside, afterStart) =
            multiChange(
                "aaaa\nb\nc",
                Triple(8, 8, "y".repeat(30)),
                Triple(5, 5, "x\n".repeat(20)),
            )
        assertEquals(LongLine(22, 31), inside.longLineTouchedBy(afterStart, max = 20))
    }

    @Test
    fun `the first of the long lines a multi-change touched is the one found`() {
        val (doc, changes) = multiChange("aaaa\nb\nc", Triple(8, 8, "y".repeat(30)), Triple(0, 0, "z".repeat(25)))

        assertEquals(LongLine(0, 29), doc.longLineTouchedBy(changes, max = 20))

        // The other way round, as undoing it makes them.
        val (again, ascending) = multiChange("aaaa\nb\nc", Triple(0, 0, "z".repeat(25)), Triple(33, 33, "y".repeat(30)))
        assertEquals(LongLine(0, 29), again.longLineTouchedBy(ascending, max = 20))
        val (later, below) = multiChange("a\nb\nc\nd\ne", Triple(2, 2, "z".repeat(25)), Triple(34, 34, "y".repeat(30)))
        assertEquals(LongLine(1, 26), later.longLineTouchedBy(below, max = 20))
    }

    @Test
    fun `a removed line break makes a long line of the two it joins`() {
        val (doc, changes) = multiChange("a".repeat(12) + "\n" + "b".repeat(12), Triple(12, 13, ""))

        assertEquals(LongLine(0, 24), doc.longLineTouchedBy(changes, max = 20))
    }

    @Test
    fun `undoing a multi-change with two changes at one offset finds the line it made long and none after it`() {
        // applyEdits of (0, 0, "import\n") and (0, 3, 50 y) on "abc\nrest", from the end; undo applies the inverses in
        // reverse order.
        val (done, edits) = multiChange("abc\nrest", Triple(0, 3, "y".repeat(50)), Triple(0, 0, "import\n"))
        assertEquals(LongLine(1, 50), done.longLineTouchedBy(edits, max = 20))

        val (undone, undo) =
            multiChange("import\n" + "y".repeat(50) + "\nrest", Triple(0, 7, ""), Triple(0, 50, "abc"))
        assertNull(assertDoesNotThrow { undone.longLineTouchedBy(undo, max = 20) })
    }

    @Test
    fun `40,000 changes of one multi-change are measured in linear time`() {
        // As Replace All makes them: every "a" of 40,000 lines becomes "bb", from the end.
        val count = 40_000
        val (doc, changes) =
            multiChange(
                "a\n".repeat(count),
                *Array(count) { Triple(2 * (count - 1 - it), 2 * (count - 1 - it) + 1, "bb") },
            )
        assertEquals(count, changes.size)
        repeat(3) { doc.longLineTouchedBy(changes, max = 20) }

        val time = cpuTime { assertNull(doc.longLineTouchedBy(changes, max = 20)) }

        assertTrue(time < TOUCHED_LIMIT, "${time / 1_000_000} ms")
    }

    @Test
    fun `only the touched lines are measured, and none of exactly the limit counts`() {
        val (doc, changes) = multiChange("x".repeat(30) + "\nb\nc", Triple(32, 32, "y".repeat(19)))
        assertNull(doc.longLineTouchedBy(changes, max = 20))

        val (before, atStart) = multiChange("b\nc\n" + "x".repeat(30), Triple(0, 0, "y".repeat(5)))
        assertNull(before.longLineTouchedBy(atStart, max = 20), "a long line after the change")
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

/** Measuring the lines 40,000 changes touched took about 8 ms of CPU time in the sandbox (before the region: 4.7 s). */
private const val TOUCHED_LIMIT = 80_000_000L
