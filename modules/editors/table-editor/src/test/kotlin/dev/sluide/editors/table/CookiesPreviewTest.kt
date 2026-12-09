package dev.sluide.editors.table

import dev.sluide.editors.preview.LiveUpdate
import org.jsoup.Jsoup
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CookiesPreviewTest {
    private val jar =
        "# domain\tpath\tname\tvalue\tdate\n" +
            "localhost\t/\tJSESSIONID\tabc123\t-1\n" +
            "example.com\t/api\ttheme\t\"dark\"\tFri, 01 Jan 2027 00:00:00 GMT\n" +
            "example.com\t/\tbroken\t\"open\t-1\n"

    @Test
    fun `the header loses its comment mark, quotes stay part of the values`() {
        val page = Jsoup.parse(CookiesPreview.render(jar, dark = false))

        assertEquals(listOf("domain", "path", "name", "value", "date"), page.select("thead th").map { it.text() })
        assertEquals(5, page.select("input.csv-filter").size)
        assertNull(page.selectFirst("input.csv-header-toggle"))
        assertEquals(
            listOf("abc123", "\"dark\"", "\"open"),
            page.select("tbody tr:not(.csv-first)").map { it.select("td")[3].text() },
        )
        assertEquals(listOf("0", "1", "2", "3"), page.select("tbody tr").map { it.attr("data-line") })
        assertEquals("0", page.selectFirst("tr.csv-labels")?.attr("data-line"))
    }

    @Test
    fun `a jar without the header mark shows its first line as header, an empty one says so`() {
        val page = Jsoup.parse(CookiesPreview.render("domain\tpath\nlocalhost\t/\n", dark = true))
        assertEquals(listOf("domain", "path"), page.select("thead th").map { it.text() })
        assertTrue(page.body().hasClass("dark"))

        assertEquals(
            "Empty file",
            Jsoup.parse(CookiesPreview.render("", dark = false)).selectFirst(".csv-note")?.text(),
        )
    }

    @Test
    fun `a jar of numbers keeps its first line as header`() {
        val page = Jsoup.parse(CookiesPreview.render("1\t2\n3\t4\n", dark = false))

        assertEquals(listOf("1", "2"), page.select("thead th").map { it.text() })
    }

    @Test
    fun `a live build gives the page load would show, with the table state it is given`() {
        val state = TableState(sortColumn = 2, descending = true, filters = listOf("", "", "x"))
        val built = CookiesPreview.build(jar, Path.of("a.cookies"), true, Path.of("."), state)

        assertEquals(CookiesPreview.render(jar, true, state), built.html)
        assertEquals(CookiesPreview.liveUpdate, LiveUpdate.RELOAD)
        assertNull(built.problem)
        assertTrue(built.body.contains("csv-table"))
        assertEquals(CookiesPreview.build("", Path.of("a.cookies"), false, Path.of("."), null).frame, built.frame)
    }
}
