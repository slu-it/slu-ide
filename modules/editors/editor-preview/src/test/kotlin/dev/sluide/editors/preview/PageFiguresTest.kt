package dev.sluide.editors.preview

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Following a figure across updates of its page, and reading the page's answers about its figures (`figures.js`). */
class PageFiguresTest {
    /** A figure per character of [ids]. */
    private fun figures(ids: String?): List<PageFigure> =
        ids.orEmpty().map { PageFigure(it.toString(), FigureState.DRAWN) }

    @ParameterizedTest(name = "{0}: {1} at {2} -> {3} at {4}")
    @CsvSource(
        "unchanged, abc, 1, abc, 1",
        "edited in place, abc, 1, aXc, 1",
        "the only one edited, a, 0, X, 0",
        "edited between equal ones, aba, 1, aXa, 1",
        "one inserted before, abc, 1, Xabc, 2",
        "one before removed, abc, 2, bc, 1",
        "one after removed, abc, 0, ab, 0",
        "swapped with the next, abc, 0, bac, 1",
        "swapped with the one before, abc, 1, bac, 0",
        "edited together with the one after, abcd, 1, aXYd, 1",
        "edited while one is inserted after, abc, 1, aXYc, 1",
        "the nearest of its duplicates after it, zzaz, 2, azza, 3",
        "the nearest of its duplicates before it, zzzaz, 3, azazz, 2",
        "the lower of two as near, zzaz, 2, qaqa, 1",
        "edited after an equal one, aa, 1, aX, 1",
        "edited before an equal one, aa, 0, Xa, 0",
        "edited between equal ones of its own source, aaa, 1, aXa, 1",
        "edited back between equal ones, aaa, 1, aba, 1",
        "unchanged while the next one becomes equal, ab, 0, aa, 0",
        "one inserted before equal ones, aa, 1, Xaa, 2",
        "one before equal ones removed, bcaaa, 3, aaa, 1",
        "removed with an equal one before it, aba, 2, ab, 0",
        "removed with the nearer equal one after it, xaxbx, 2, xabx, 3",
        "removed with equal ones as near on both sides, axxbx, 2, axbx, 1",
    )
    fun `a figure is followed to`(
        case: String,
        old: String,
        index: Int,
        new: String,
        expected: Int,
    ) {
        assertEquals(expected, followFigure(figures(old), index, figures(new)), case)
    }

    @ParameterizedTest(name = "{0}: {1} at {2} -> {3}")
    @CsvSource(
        "removed, abc, 1, ac",
        "the last removed, abc, 2, ab",
        "the first removed, abc, 0, bc",
        "one between equal ones removed, aba, 1, aa",
        "all but one of its equal neighbours removed, aba, 1, a",
        "one of two edited ones removed, abcd, 2, aXd",
        "every figure removed, abc, 1, ",
        "an index past the end, abc, 3, abc",
        "a negative index, abc, -1, abc",
        "no figures before, , 0, abc",
    )
    fun `a figure is gone when`(
        case: String,
        old: String?,
        index: Int,
        new: String?,
    ) {
        assertNull(followFigure(figures(old), index, figures(new)), case)
    }

    @Test
    fun `a figure edited while another is inserted before it is taken for the one now in its place`() {
        // Nothing tells an edit of b after the new X from X replacing a and a replacing b.
        assertEquals(1, followFigure(figures("ab"), 1, figures("XaY")))
        // With the figure before it unchanged, the place after that is the inserted one's.
        assertEquals(1, followFigure(figures("ab"), 1, figures("aXY")))
    }

    @Test
    fun `the state of a figure plays no part in following it`() {
        val old = listOf(PageFigure("a", FigureState.DRAWN), PageFigure("b", FigureState.DRAWN))
        val new = listOf(PageFigure("a", FigureState.PENDING), PageFigure("c", FigureState.FAILED))

        assertEquals(0, followFigure(old, 0, new))
        assertEquals(1, followFigure(old, 1, new))
    }

    @Test
    fun `the page's list gives each figure's id and state in order`() {
        assertEquals(
            listOf(
                PageFigure("5-ab", FigureState.DRAWN),
                PageFigure("7-cd", FigureState.PENDING),
                PageFigure("5-ab", FigureState.FAILED),
                PageFigure("9-ef", FigureState.HIDDEN),
            ),
            parseFigures(
                """[{"id":"5-ab","state":"drawn"},{"id":"7-cd","state":"pending"},{"id":"5-ab","state":"failed"},""" +
                    """{"id":"9-ef","state":"hidden"}]""",
            ),
        )
        assertEquals(emptyList(), parseFigures("[]"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "null", "not json", "5", "{}", "[1]", "[null]", "[[]]", """["drawn"]""", """[{}]""",
            """[{"id":"a"}]""", """[{"state":"drawn"}]""", """[{"id":5,"state":"drawn"}]""",
            """[{"id":"a","state":5}]""", """[{"id":"a","state":"gone"}]""", """[{"id":"a","state":"DRAWN"}]""",
            """{"id":"a","state":"drawn"}""", """{"a":{"id":"a","state":"drawn"}}""",
            // Without the bad one, the indices of the others would be wrong.
            """[{"id":"a","state":"drawn"},{"id":"b","state":"gone"}]""",
        ],
    )
    fun `an answer that is no list of figures gives none`(answer: String) {
        assertEquals(emptyList(), parseFigures(answer))
    }

    @ParameterizedTest
    @CsvSource("bitmap, BITMAP, false", "svg, SVG_IMAGE, true", "drawing, DRAWING, false")
    fun `a figure's content is its html, its kind and the page's scheme`(
        name: String,
        kind: String,
        dark: Boolean,
    ) {
        val content = assertNotNull(parseFigure("""{"html":"<img src=\"a&amp;b\">","kind":"$name","dark":$dark}"""))

        assertEquals("<img src=\"a&amp;b\">", content.html)
        assertEquals(kind, content.kind.name)
        assertEquals(dark, content.dark)
    }

    @Test
    fun `the content of the largest image a preview embeds is read`() {
        val html = "A".repeat(PreviewHtml.MAX_IMAGE_BYTES.toInt() / 3 * 4)

        assertEquals(html.length, parseFigure("""{"html":"$html","kind":"bitmap","dark":false}""")?.html?.length)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "null", "not json", "5", "[]", "{}",
            """{"kind":"svg","dark":true}""", """{"html":"<svg/>","dark":true}""", """{"html":"<svg/>","kind":"svg"}""",
            """{"html":5,"kind":"svg","dark":true}""", """{"html":"<svg/>","kind":"video","dark":true}""",
            """{"html":"<svg/>","kind":5,"dark":true}""", """{"html":"<svg/>","kind":"svg","dark":"true"}""",
            """[{"html":"<svg/>","kind":"svg","dark":true}]""",
        ],
    )
    fun `an answer that is no figure's content gives none`(answer: String) {
        assertNull(parseFigure(answer))
    }

    @Test
    fun `an answer that is no string gives nothing`() {
        for (answer in listOf(null, 5, true)) {
            assertEquals(emptyList(), parseFigures(answer))
            assertNull(parseFigure(answer))
        }
    }
}
