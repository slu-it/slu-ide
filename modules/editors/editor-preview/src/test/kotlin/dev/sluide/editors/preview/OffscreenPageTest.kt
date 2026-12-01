package dev.sluide.editors.preview

import org.jsoup.Jsoup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The page [runOffscreen] loads: what it holds and in which order. */
class OffscreenPageTest {
    private val library = PageAsset("/dev/sluide/editors/preview/offscreen-library.js", PageAsset.Kind.SCRIPT)

    @Test
    fun `the page has the previews' stylesheet, in whose font text is measured`() {
        // Checked once in the WebView: a sequence diagram is drawn 3 px narrower without it.
        val page = Jsoup.parse(offscreenPage(emptyList(), "function sluideOffscreenRun() {}"))

        assertEquals(listOf(PreviewPage.STYLESHEET.text().trim()), page.select("style").map { it.data().trim() })
    }

    @Test
    fun `the libraries come first, then the driver, then the call that runs it`() {
        val page = Jsoup.parse(offscreenPage(listOf(library), "/* driver */"))

        val scripts = page.select("script").map { it.data().trim() }
        assertEquals(3, scripts.size)
        assertEquals(listOf(library.text().trim(), "/* driver */"), scripts.take(2))
        assertTrue("sluideOffscreenMain" in scripts[2] && "sluideOffscreenRun()" in scripts[2], scripts[2])
    }

    @Test
    fun `without a library the page has only the driver and its call`() {
        val page = Jsoup.parse(offscreenPage(emptyList(), "/* driver */"))

        assertEquals(2, page.select("script").size)
    }
}
