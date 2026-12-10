package dev.sluide.editors.core.code

import dev.sluide.editors.core.StyledRange
import org.fxmisc.richtext.model.StyleSpans
import org.fxmisc.richtext.model.StyleSpansBuilder
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

class StyleRangesTest {
    /** Spans from pairs of style and length. */
    private fun spans(vararg spans: Pair<String, Int>): StyleSpans<String> =
        StyleSpansBuilder<String>().apply { spans.forEach { (style, length) -> add(style, length) } }.create()

    @Test
    fun `equal styles have no changed range`() {
        assertNull(changedSpanRange(spans("a" to 3, "b" to 2), spans("a" to 3, "b" to 2)))
    }

    @Test
    fun `spans split differently with the same styles have no changed range`() {
        assertNull(changedSpanRange(spans("a" to 3, "b" to 2), spans("a" to 1, "a" to 2, "b" to 1, "b" to 1)))
        assertNull(changedSpanRange(spans("a" to 0, "a" to 3), spans("a" to 3, "a" to 0)))
    }

    @Test
    fun `finds the range from the first to the last changed character`() {
        assertEquals(2..4, changedSpanRange(spans("" to 2, "kw" to 3, "" to 5), spans("" to 10)))
        assertEquals(2..7, changedSpanRange(spans("" to 2, "kw" to 3, "" to 5), spans("" to 5, "str" to 3, "" to 2)))
    }

    @Test
    fun `finds changes at the very start and end`() {
        assertEquals(0..0, changedSpanRange(spans("kw" to 1, "" to 4), spans("" to 5)))
        assertEquals(4..4, changedSpanRange(spans("" to 5), spans("" to 4, "kw" to 1)))
        assertEquals(0..4, changedSpanRange(spans("kw" to 5), spans("str" to 5)))
    }

    /** The styles of [spans] character by character. */
    private fun styles(spans: StyleSpans<Collection<String>>): List<Collection<String>> =
        spans.flatMap { span -> List(span.length) { span.style } }

    private fun tokens(vararg spans: Pair<List<String>, Int>): StyleSpans<Collection<String>> =
        StyleSpansBuilder<Collection<String>>()
            .apply {
                spans.forEach { (style, length) ->
                    add(style, length)
                }
            }.create()

    @Test
    fun `no ranges leave the spans as they are`() {
        val spans = tokens(listOf("kw") to 3)
        assertSame(spans, overlayRanges(spans, emptyList()) { listOf("x") })
    }

    @Test
    fun `without ranges or strip classes the spans themselves come back`() {
        val spans = tokens(listOf("kw") to 3)
        assertSame(spans, withStyledRanges(spans, emptyList()))
        assertSame(spans, withStyledRanges(spans, listOf(StyledRange(-4, 0, "a"), StyledRange(3, 9, "b"))))
    }

    @Test
    fun `the style of each range is added to the token styles under it`() {
        val spans = tokens(listOf("kw") to 3, emptyList<String>() to 5, listOf("str") to 2)
        val styled = overlayRanges(spans, listOf(1..3, 8..9)) { index -> listOf("range$index") }
        assertEquals(10, styled.length())
        assertEquals(
            listOf(
                listOf("kw"),
                listOf("kw", "range0"),
                listOf("kw", "range0"),
                listOf("range0"),
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                listOf("str", "range1"),
                listOf("str", "range1"),
            ),
            styles(styled).map { it.toList() },
        )
    }

    @Test
    fun `a range at the start and one touching the end are styled`() {
        val spans = tokens(emptyList<String>() to 4)
        val styled = overlayRanges(spans, listOf(0..0, 1..3)) { index -> listOf(if (index == 0) "a" else "b") }
        assertEquals(listOf(listOf("a"), listOf("b"), listOf("b"), listOf("b")), styles(styled).map { it.toList() })
    }

    @Test
    fun `styled ranges go over highlighting and find matches, overlapping ones add both, clamped to the spans`() {
        // "def f" highlighted, with a find match on "f f".
        val spans = tokens(listOf("keyword") to 2, listOf("keyword", "search-match") to 1, listOf("search-match") to 2)
        val ranges =
            listOf(StyledRange(1, 4, "sentence"), StyledRange(3, 99, "word"), StyledRange(-3, 1, "start"))

        val styled = withStyledRanges(spans, ranges)

        assertEquals(
            listOf(
                listOf("keyword", "start"),
                listOf("keyword", "sentence"),
                listOf("keyword", "search-match", "sentence"),
                listOf("search-match", "sentence", "word"),
                listOf("search-match", "word"),
            ),
            styles(styled).map { it.toList() },
        )
    }

    @Test
    fun `styled ranges replace the stripped classes, none clear them, offsets place them in spans of part of a text`() {
        val spans = tokens(listOf("keyword", "old") to 2, listOf("old") to 2)

        assertEquals(
            listOf(listOf("keyword"), listOf("keyword"), emptyList(), emptyList()),
            styles(withStyledRanges(spans, emptyList(), strip = setOf("old"))).map { it.toList() },
        )
        // The spans start at offset 10 of the text: the range 11..13 is their 1..3.
        assertEquals(
            listOf(listOf("keyword"), listOf("keyword", "new"), listOf("new"), emptyList()),
            styles(withStyledRanges(spans, listOf(StyledRange(11, 13, "new")), 10, setOf("old"))).map { it.toList() },
        )
        // Unsorted, one clamped at the start, and a stripped class added again by a range.
        val ranges = listOf(StyledRange(11, 13, "new"), StyledRange(2, 11, "low"), StyledRange(13, 14, "old"))
        assertEquals(
            listOf(listOf("keyword", "low"), listOf("keyword", "new"), listOf("new"), listOf("old")),
            classesOf(withStyledRanges(spans, ranges, 10, setOf("old"))),
        )
    }

    private fun classesOf(spans: StyleSpans<Collection<String>>) = styles(spans).map { it.toList() }

    @Test
    fun `unsorted ranges add their classes in list order where they overlap`() {
        val spans = tokens(emptyList<String>() to 6)
        val styled = withStyledRanges(spans, listOf(StyledRange(2, 6, "late"), StyledRange(0, 4, "early")))
        assertEquals(
            listOf(
                listOf("early"),
                listOf("early"),
                listOf("late", "early"),
                listOf("late", "early"),
                listOf("late"),
                listOf("late"),
            ),
            classesOf(styled),
        )
    }

    @Test
    fun `a token without a range over it keeps its own style collection`() {
        val kw = listOf("kw")
        val styled = withStyledRanges(tokens(kw to 4), listOf(StyledRange(2, 4, "m")))
        assertSame(kw, styled.getStyleSpan(0).style)
    }

    @Test
    fun `three ranges overlapping in one segment add their classes in list order`() {
        val spans = tokens(listOf("kw") to 6)
        val ranges = listOf(StyledRange(1, 5, "c"), StyledRange(0, 4, "a"), StyledRange(2, 3, "b"))
        assertEquals(
            listOf(
                listOf("kw", "a"),
                listOf("kw", "c", "a"),
                listOf("kw", "c", "a", "b"),
                listOf("kw", "c", "a"),
                listOf("kw", "c"),
                listOf("kw"),
            ),
            classesOf(withStyledRanges(spans, ranges)),
        )
    }

    @Test
    fun `a range touching the end of another does not overlap it`() {
        val spans = tokens(emptyList<String>() to 4)
        val styled = withStyledRanges(spans, listOf(StyledRange(0, 2, "a"), StyledRange(2, 4, "b")))
        assertEquals(listOf(listOf("a"), listOf("a"), listOf("b"), listOf("b")), classesOf(styled))
    }

    @Test
    fun `ranges fully outside the spans and empty ranges add nothing`() {
        val spans = tokens(listOf("kw") to 2, emptyList<String>() to 2)
        val ranges =
            listOf(StyledRange(-5, -1, "a"), StyledRange(4, 9, "b"), StyledRange(7, 12, "c"), StyledRange(2, 2, "d"))
        val styled = withStyledRanges(spans, ranges)
        assertEquals(listOf(listOf("kw"), listOf("kw"), emptyList(), emptyList()), classesOf(styled))
    }

    /** The result of the old implementation: one overlay of the whole spans per range. */
    private fun naiveStyledRanges(
        spans: StyleSpans<Collection<String>>,
        ranges: List<StyledRange>,
        offset: Int,
        strip: Set<String>,
    ): StyleSpans<Collection<String>> {
        var result = if (strip.isEmpty()) spans else spans.mapStyles { style -> style.filterNot { it in strip } }
        for (range in ranges) {
            val from = maxOf(range.start - offset, 0)
            val to = minOf(range.end - offset, spans.length())
            if (from < to) result = overlayRanges(result, listOf(from until to)) { listOf(range.styleClass) }
        }
        return result
    }

    @Test
    fun `random inputs give the result of one overlay per range`() {
        val classes = listOf("a", "b", "c", "d")
        repeat(300) { seed ->
            val random = Random(seed)
            val parts =
                List(random.nextInt(1, 8)) {
                    classes.shuffled(random).take(random.nextInt(0, 3)) to random.nextInt(1, 6)
                }
            val spans = tokens(*parts.toTypedArray())
            val length = spans.length()
            val ranges =
                List(random.nextInt(0, 10)) {
                    val start = random.nextInt(-5, length + 5)
                    StyledRange(start, start + random.nextInt(-1, 8), classes.random(random))
                }
            val offset = random.nextInt(-3, 6)
            val strip = classes.filter { random.nextBoolean() }.toSet()
            assertEquals(
                classesOf(naiveStyledRanges(spans, ranges, offset, strip)),
                classesOf(withStyledRanges(spans, ranges, offset, strip)),
                "seed $seed: $parts $ranges offset $offset strip $strip",
            )
        }
    }

    /** About 240,000 spans of a 1.7 MB text: runs of 7 characters, every other one highlighted. */
    private fun bigSpans(): StyleSpans<Collection<String>> =
        StyleSpansBuilder<Collection<String>>()
            .apply { repeat(240_000) { add(if (it % 2 == 0) listOf("kw") else emptyList(), 7) } }
            .create()

    /** One run; a quadratic version takes minutes, so the guard ends it after [limit]. */
    private fun assertFastStyling(
        ranges: List<StyledRange>,
        limit: Duration = 3.seconds,
    ) {
        val spans = bigSpans()
        assertTimeoutPreemptively(limit.toJavaDuration()) { withStyledRanges(spans, ranges) }
    }

    @Test
    fun `30000 sorted ranges over 240000 spans are styled within seconds`() {
        assertFastStyling(List(30_000) { StyledRange(it * 56, it * 56 + 10, "m") })
    }

    @Test
    fun `30000 overlapping unsorted ranges over 240000 spans are styled within seconds`() {
        val ranges =
            List(30_000) {
                val start = (it * 7919L % 30_000 * 56).toInt()
                StyledRange(start, start + 100, "m")
            }
        assertFastStyling(ranges)
    }
}
