package dev.sluide.jsonschema

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** The host a ref is named by in messages: the host only, never the path, the query or credentials. */
class SchemaRefHostTest {
    private fun ref(url: String?) = SchemaRef("id", "name", url, SchemaOrigin.NOT_AVAILABLE)

    @ParameterizedTest
    @CsvSource(
        "https://h.example/dir/s.json?token=SECRET#frag, h.example",
        "https://user:pass@h.example:8443/s.json, h.example",
        "'::bad', the server",
        "relative/path, the server",
    )
    fun `the host of an address, or the server when it has none`(
        url: String,
        host: String,
    ) {
        assertEquals(host, ref(url).host)
    }

    @Test
    fun `a ref without an address is on the server`() {
        assertEquals("the server", ref(null).host)
    }
}
