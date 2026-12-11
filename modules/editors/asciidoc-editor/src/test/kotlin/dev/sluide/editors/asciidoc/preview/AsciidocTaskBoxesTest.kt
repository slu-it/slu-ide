package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.startedEngine
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.TaskBox
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The task boxes of the AsciiDoc page ([AsciidocTaskBoxes]): the markers of checklist items, and the box in the source. */
class AsciidocTaskBoxesTest {
    @TempDir
    lateinit var dir: Path

    private val engine by lazy { startedEngine() }

    /** [html] with the task boxes shown for the source [text]. */
    private fun shown(
        html: String,
        text: String,
    ): Element {
        val document = Jsoup.parseBodyFragment(html)
        document.outputSettings().prettyPrint(false)
        val body = document.body()
        AsciidocTaskBoxes.show(body, text)
        return body
    }

    private fun boxes(
        html: String,
        text: String,
    ) = shown(html, text).select("input").map { it.hasAttr("checked") to it.hasAttr("disabled") }

    private val checked = "✓ "
    private val unchecked = "❏ "

    /** The source of two items on lines 0 and 1, and a list of [first] and [second] markers with their lines. */
    private val two = "* [x] a\n* [ ] b\n"

    private fun list(
        first: String,
        second: String,
    ) =
        "<ul class=\"checklist\"><li data-line=\"0\"><p>${first}a</p></li><li data-line=\"1\"><p>${second}b</p></li></ul>"

    @Test
    fun `the glyphs of a checklist item become disabled boxes and the text stays`() {
        val body = shown(list(checked, unchecked), two)

        assertEquals(
            "<ul class=\"checklist\"><li data-line=\"0\"><p><input type=\"checkbox\" checked disabled> a</p></li>" +
                "<li data-line=\"1\"><p><input type=\"checkbox\" disabled> b</p></li></ul>",
            body.html().replace("\n", ""),
        )
    }

    @Test
    fun `the font icons become boxes`() {
        val html = list("<i class=\"fa fa-check-square-o\"></i> ", "<i class=\"fa fa-square-o\"></i> ")

        assertEquals(listOf(true to true, false to true), boxes(html, two))
        assertEquals(listOf("a", "b"), shown(html, two).select("p").map { it.text() })
        assertEquals(0, shown(html, two).select("i").size)
    }

    @Test
    fun `an interactive box becomes disabled and keeps its state`() {
        val html =
            list(
                "<input type=\"checkbox\" data-item-complete=\"1\" checked> ",
                "<input type=\"checkbox\" data-item-complete=\"0\"> ",
            )

        assertEquals(listOf(true to true, false to true), boxes(html, two))
    }

    @Test
    fun `nested checklists get their boxes`() {
        val html =
            "<ul class=\"checklist\"><li data-line=\"0\"><p>${checked}a</p><ul class=\"checklist\">" +
                "<li data-line=\"1\"><p>${unchecked}b</p></li></ul></li></ul>"

        assertEquals(listOf(true to true, false to true), boxes(html, "* [x] a\n** [ ] b\n"))
    }

    @Test
    fun `a list without the checklist class and an item without a marker stay`() {
        val plain = "<ul><li data-line=\"0\"><p>${checked}looks like a box</p></li></ul>"
        assertEquals(plain, shown(plain, "* [x] a").html().replace("\n", ""))
        val none =
            "<ul class=\"checklist\"><li data-line=\"0\"><p>plain</p></li>" +
                "<li data-line=\"1\"><p>x ${checked}late</p></li></ul>"
        assertEquals(none, shown(none, two).html().replace("\n", ""))
    }

    @Test
    fun `an item shows a box only where its line has one, and with the marker of that state`() {
        val own = "* [ ] a\n* ✓ b\n"
        val typed = list(unchecked, checked)
        assertEquals(1, shown(typed, own).select("input").size, "the glyph typed in b stays text")
        assertEquals("✓ b", shown(typed, own).select("li")[1].text())

        assertEquals(0, boxes(list(checked, unchecked), "• [x] a\n****** [ ] b\n").size, "no box a click could flip")
        assertEquals(0, boxes(list(checked, unchecked), "include::x.adoc[]\ninclude::y.adoc[]\n").size, "included")
        assertEquals(0, boxes(list(unchecked, checked), two).size, "a marker that is not the state of the box")
        val noLine =
            "<ul class=\"checklist\"><li><p>${checked}a</p></li><li data-line=\"x\"><p>${checked}a</p></li></ul>"
        assertEquals(0, boxes(noLine, two).size, "no line of its own")
    }

    @Test
    fun `an icon that is not the state of its box stays`() {
        val wrongIcons = list("<i class=\"fa fa-square-o\"></i> ", "<i class=\"fa fa-check-square-o\"></i> ")

        assertEquals(0, boxes(wrongIcons, two).size)
        assertEquals(2, shown(wrongIcons, two).select("i").size)
    }

    @Test
    fun `an interactive input on an item without a box is disabled too`() {
        val html = list("<input type=\"checkbox\" checked> ", "<input type=\"checkbox\"> ")

        assertEquals(listOf(true to true, false to true), boxes(html, "include::x.adoc[]\ninclude::y.adoc[]\n"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "<div>✓ a</div>",
            "<em>✓</em> a",
            "<input type=\"radio\"> a",
            "<input type=\"text\"> a",
            "<i class=\"fa fa-star\"></i> a",
            "<i class=\"fa-square-o\"></i> a",
            "<span class=\"fa fa-square-o\"></span> a",
            "<i class=\"fa-check-square-o\"></i> a",
            "a ✓",
            "",
        ],
    )
    fun `an item whose first content is no marker stays`(content: String) {
        val inner = if (content.startsWith("<div")) content else "<p>$content</p>"
        val html = "<ul class=\"checklist\"><li data-line=\"0\">$inner</li></ul>"
        assertEquals(html, shown(html, "* [x] a").html())
    }

    @Test
    fun `an ordered list with the checklist class is not touched`() {
        val html = "<ol class=\"checklist\"><li data-line=\"0\"><p>${checked}a</p></li></ol>"
        assertEquals(html, shown(html, "* [x] a").html().replace("\n", ""))
    }

    private fun page(text: String): Element {
        val result = engine.convert(text, dir.resolve("doc.adoc"), dir)
        val sessions = FenceRenderers(emptyList()).sessions({}, Runnable::run)
        val html = AsciidocPage({ null }).built(result, dir, sessions, text).html
        return Jsoup.parse(html).body()
    }

    @Test
    fun `a converted checklist shows boxes on items that carry their own line`() {
        val body = page("= T\n\n* [ ] a\n** [x] b\n* [*] c\n\n* plain\n")

        val items = body.select("ul.checklist li")
        assertEquals(listOf("2", "3", "4", "6"), items.map { it.attr("data-line") })
        assertEquals(
            listOf(false, true, true),
            body.select("ul.checklist li > p > input").map { it.hasAttr("checked") },
        )
        assertEquals(true, body.select("input").all { it.hasAttr("disabled") && it.attr("type") == "checkbox" })
        assertEquals(0, body.select("ul.checklist i").size)
        assertEquals(false, "✓" in body.text() || "❏" in body.text())
    }

    @ParameterizedTest
    @ValueSource(strings = [":icons: font\n\n* [x] a\n* [ ] b\n", "[%interactive]\n* [x] a\n* [ ] b\n"])
    fun `the font icons and interactive boxes of a converted checklist become disabled boxes`(text: String) {
        val body = page(text)

        assertEquals(listOf(true, false), body.select("ul.checklist li > p > input").map { it.hasAttr("checked") })
        assertEquals(true, body.select("input").all { it.hasAttr("disabled") && it.attr("type") == "checkbox" })
        assertEquals(0, body.select("ul.checklist i").size)
    }

    @Test
    fun `a typed glyph and an included item keep their glyphs in a converted page`() {
        dir.resolve("inc.adoc").writeText("* [ ] from the include\n")

        val body = page("* [ ] a\n* ✓ b\n\n* [x] c\ninclude::inc.adoc[]\n")

        val texts = body.select("li").map { it.text() }
        assertEquals(listOf("✓ b", "❏ from the include"), texts.filter { "b" in it || "include" in it })
        assertEquals(listOf(false, true), body.select("input").map { it.hasAttr("checked") })
    }

    @Test
    fun `Asciidoctor writes the glyphs for checklist items`() {
        val result = engine.convert("* [x] a\n* [ ] b\n", dir.resolve("doc.adoc"), dir)

        assertEquals(true, "✓" in result.body && "❏" in result.body)
        assertEquals(0, Jsoup.parseBodyFragment(result.body).select("input").size)
    }

    @ParameterizedTest
    @CsvSource(
        "'* [ ] a',0,2,5,false",
        "'- [x] a',0,2,5,true",
        "'* [*] a',0,2,5,true",
        "'** [ ] b',0,3,6,false",
        "'  * [ ] a',0,4,7,false",
        "'***** [x] a',0,6,9,true",
    )
    fun `the box of a checklist line`(
        line: String,
        at: Int,
        start: Int,
        end: Int,
        checked: Boolean,
    ) {
        assertEquals(TaskBox(start, end, checked), AsciidocTaskBoxes.at(line, at))
    }

    @ParameterizedTest
    @CsvSource(
        "'* [X] a'",
        "'* a'",
        "'. [ ] a'",
        "'1. [ ] a'",
        "'include::x.adoc[]'",
        "'plain text'",
        "'* [ ]a'",
        "'* [ ]'",
        "''",
    )
    fun `a line without a checklist item has no box`(line: String) {
        assertNull(AsciidocTaskBoxes.at(line, 0))
    }

    @Test
    fun `the line picks the box and one outside the text has none`() {
        val text = "intro\n* [ ] a\n\n- [x] b\n"
        assertEquals(TaskBox(8, 11, false), AsciidocTaskBoxes.at(text, 1))
        assertEquals(TaskBox(17, 20, true), AsciidocTaskBoxes.at(text, 3))
        assertNull(AsciidocTaskBoxes.at(text, 0))
        assertNull(AsciidocTaskBoxes.at(text, 2))
        assertNull(AsciidocTaskBoxes.at(text, 4))
        assertNull(AsciidocTaskBoxes.at(text, 99))
        assertNull(AsciidocTaskBoxes.at(text, -1))
        assertNull(AsciidocTaskBoxes.at("* [ ]\ta", 0), "Asciidoctor wants a space after the box")
    }
}
