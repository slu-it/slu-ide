package dev.sluide.editors.preview

import org.jsoup.Jsoup
import kotlin.test.Test
import kotlin.test.assertTrue

class ParserCachesTest {
    @Test
    fun `scrubbing leaves no rendered text, long or short, in jsoup's pools`() {
        Jsoup.parse("<h1>SCRUB-MARKER</h1><p>body SCRUB-MARKER</p><p>pin 4711</p>")
        val before = parserCacheContents()
        assertTrue(before.any { "SCRUB-MARKER" in it }, "the builders or buffers hold the text before the scrub")
        assertTrue(before.any { "pin 4711" in it }, "the pools hold the short secret before the scrub")

        scrubParserCaches()

        val after = parserCacheContents()
        assertTrue(after.none { "SCRUB-MARKER" in it || "4711" in it })
    }
}
