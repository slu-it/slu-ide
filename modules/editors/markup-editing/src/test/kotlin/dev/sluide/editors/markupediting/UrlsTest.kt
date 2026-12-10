package dev.sluide.editors.markupediting

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals

internal class UrlsTest {
    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "https://example.com", "http://a.b/c?d=e", "mailto:a@b.c", "HTTPS://EXAMPLE.COM",
            "  https://example.com\n",
        ],
    )
    fun `urls are recognized`(text: String) {
        assertEquals(true, isUrl(text))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "", " ", "example.com", "ftp://a.b", "see https://example.com", "https://a.b c", "https://", "www.",
            "www.example.com",
            "mailto:", "https://a.b\nhttps://c.d", "file:///etc/passwd",
        ],
    )
    fun `other text is no url`(text: String) {
        assertEquals(false, isUrl(text))
    }
}
