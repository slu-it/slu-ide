package dev.sluide.previews.preview

import org.jsoup.Jsoup
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.api.io.TempDir
import java.io.RandomAccessFile
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The sanitiser of the HTML that previews show from a user's files (rendered Markdown, notebook outputs). */
class PreviewHtmlTest {
    @TempDir
    lateinit var dir: Path

    /** [html] sanitised in a page, as a preview shows it. */
    private fun render(html: String) = Jsoup.parse("<body>" + PreviewHtml.sanitized(html, dir).html() + "</body>")

    @Test
    fun `local images are embedded, other images and links stay as written`() {
        dir
            .resolve("img")
            .createDirectories()
            .resolve("logo.png")
            .writeBytes(byteArrayOf(1, 2, 3))

        val page =
            render(
                "<img src=\"img/logo.png\" alt=\"a\"> <img src=\"missing.png\" alt=\"b\"> " +
                    "<img src=\"https://example.com/c.png\" alt=\"c\"> <a href=\"docs/other.md\">doc</a>",
            )

        val sources = page.select("img").map { it.attr("src") }
        assertEquals("data:image/png;base64,AQID", sources[0])
        assertEquals(listOf("missing.png", "https://example.com/c.png"), sources.drop(1))
        assertEquals("docs/other.md", page.selectFirst("a")?.attr("href"))
        // No base: anchors (#part) must stay on the page.
        assertNull(page.selectFirst("base"))
    }

    @Test
    fun `local images over 10 MB are not embedded`() {
        RandomAccessFile(dir.resolve("big.png").toFile(), "rw").use { it.setLength(10L * 1024 * 1024 + 1) }
        dir.resolve("small.png").writeBytes(byteArrayOf(1))

        val sources = render("<img src=\"big.png\"> <img src=\"small.png\">").select("img").map { it.attr("src") }

        assertEquals(listOf("big.png", "data:image/png;base64,AQ=="), sources)
    }

    @Test
    fun `an image of exactly 10 MB is embedded, sources that are no local image file stay as written`() {
        RandomAccessFile(dir.resolve("limit.png").toFile(), "rw").use { it.setLength(10L * 1024 * 1024) }
        dir.resolve("notes.txt").writeBytes(byteArrayOf(1))

        val sources =
            render("<img src=\"limit.png\"> <img src=\"notes.txt\"> <img src=\"#top\">")
                .select("img")
                .map { it.attr("src") }

        assertTrue(sources[0].startsWith("data:image/png;base64,AAAA"), sources[0].take(40))
        assertEquals(listOf("notes.txt", "#top"), sources.drop(1))
    }

    @Test
    fun `an image that is a named pipe is not read`() {
        val pipe = dir.resolve("pipe.png")
        // mkfifo is the real tool; reading the pipe would block until a writer comes, which never does here.
        val made = runCatching { ProcessBuilder("mkfifo", pipe.toString()).start().waitFor() == 0 }.getOrDefault(false)
        assumeTrue(made, "mkfifo is not available")

        val sources = assertTimeoutPreemptively(Duration.ofSeconds(10)) { render("<img src=\"pipe.png\">") }

        assertEquals(listOf("pipe.png"), sources.select("img").map { it.attr("src") })
    }

    @Test
    fun `an attribute named like a missing offsets name gives no offsets`() {
        val body = PreviewHtml.sanitized("<span null=\"7\" data-o=\"3\">x</span>", dir)

        assertTrue(body.select("[data-o], [null]").isEmpty(), body.html())
        assertEquals("x", body.text())
    }

    @Test
    fun `active content of every kind is removed`() {
        val page =
            render(
                """
                |<iframe src="https://example.com"></iframe><object data="x.swf"></object><embed src="x.swf">
                |<svg onload="alert(1)"><circle r="5"/></svg>
                |<form action="https://example.com"><input name="q"></form>
                |<meta http-equiv="refresh" content="0; url=https://example.com">
                |<p style="position:fixed">styled</p>
                |<a href="vbscript:msgbox(1)">vb</a> <a href="data:text/html,<script>alert(1)</script>">data</a>
                |
                """.trimMargin(),
            )

        val body = page.body()
        for (tag in listOf("iframe", "object", "embed", "svg", "form", "input", "meta")) {
            assertTrue(body.select(tag).isEmpty(), tag)
        }
        assertFalse(assertNotNull(body.selectFirst("p")).hasAttr("style"))
        assertTrue(body.select("a").none { it.hasAttr("href") })
    }

    @Test
    fun `inputs other than checkboxes are removed`() {
        val page =
            render(
                "<input type=\"text\" value=\"x\"> <input type=\"file\"> <input> " +
                    "<input type=\"CheckBox\" checked>\n\n<ul><li><input type=\"checkbox\" disabled checked> done</li></ul>\n",
            )

        val inputs = page.select("input")
        assertEquals(2, inputs.size)
        assertTrue(inputs.all { it.attr("type").equals("checkbox", ignoreCase = true) })
    }
}
