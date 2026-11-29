package dev.sluide.jsonschema.match

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

/** What a `$schema` value may name, with the hostile spellings. */
class SchemaUrisTest {
    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource(
        "https://json.schemastore.org/package.json, https://www.schemastore.org/package.json",
        "https://JSON.SchemaStore.org/package.json, https://www.schemastore.org/package.json",
        "http://json-schema.org/draft-07/schema#, https://json-schema.org/draft-07/schema",
        "https://json-schema.org/draft-07/schema#/definitions/x, https://json-schema.org/draft-07/schema",
        "https://example.com:8443/a/b.json?x=1, https://example.com:8443/a/b.json?x=1",
        "https://example.com, https://example.com",
        "  https://example.com/a.json  , https://example.com/a.json",
        "HTTPS://example.com/a.json, https://example.com/a.json",
    )
    fun `normalize folds scheme, host case and fragment`(
        uri: String,
        expected: String,
    ) {
        assertEquals(expected, SchemaUris.normalize(uri))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "ftp://example.com/a.json",
            "file:///etc/passwd",
            "urn:sluide:k8s:apps/v1:Deployment",
            "https://user:pass@example.com/a.json",
            "https://user@example.com/a.json",
            "https://",
            "https:///a.json",
            "a.json",
            "/a.json",
            "",
            "https://exa mple.com/a.json",
        ],
    )
    fun `normalize refuses what is not an http address with a host and without credentials`(uri: String) {
        assertEquals(null, SchemaUris.normalize(uri))
    }

    @Test
    fun `a plain https URL is remote and normalized`() {
        assertEquals(
            SchemaValue.Remote("https://www.schemastore.org/x.json", plainHttp = false),
            SchemaUris.classify("https://JSON.schemastore.org/x.json#"),
        )
        assertEquals(
            SchemaValue.Remote("https://host.example:8080/a%20b.json", plainHttp = false),
            SchemaUris.classify("  https://host.example:8080/a%20b.json  "),
        )
        assertEquals(
            SchemaValue.Remote("https://127.0.0.1/a.json", plainHttp = false),
            SchemaUris.classify("https://127.0.0.1/a.json"),
        )
    }

    @Test
    fun `a URL with a pointer fragment is unusable, an empty fragment is not`() {
        assertEquals(SchemaValue.Ignored, SchemaUris.classify("https://example.com/s.json#/definitions/x"))
        assertEquals(SchemaValue.Ignored, SchemaUris.classify("https://example.com/s.json#anchor"))
        assertEquals(
            SchemaValue.Remote("https://example.com/s.json", plainHttp = false),
            SchemaUris.classify("https://example.com/s.json#"),
        )
    }

    @Test
    fun `a plain http URL is remote but marked, to be used for bundled aliases only`() {
        assertEquals(
            SchemaValue.Remote("https://json-schema.org/draft-07/schema", plainHttp = true),
            SchemaUris.classify("http://json-schema.org/draft-07/schema#"),
        )
    }

    @Test
    fun `a path without a scheme is relative, spaces and dots included`() {
        assertEquals(SchemaValue.Relative("schema.json"), SchemaUris.classify("schema.json"))
        assertEquals(
            SchemaValue.Relative("../schemas/my schema.json"),
            SchemaUris.classify("  ../schemas/my schema.json "),
        )
        assertEquals(SchemaValue.Relative("./a.json"), SchemaUris.classify("./a.json"))
        assertEquals(SchemaValue.Relative("a%2e%2e/b.json"), SchemaUris.classify("a%2e%2e/b.json"))
    }

    /** Every spelling that must never become something fetched or read. */
    @ParameterizedTest(name = "{0} is ignored")
    @ValueSource(
        strings = [
            "//example.com/a.json",
            "//example.com",
            "///etc/passwd",
            "/etc/passwd",
            "\\\\server\\share\\a.json",
            "..\\a.json",
            "C:\\a.json",
            "C:/a.json",
            "c:a.json",
            "file:///etc/passwd",
            "file:a.json",
            "FILE:///etc/passwd",
            "data:application/json,{}",
            "javascript:alert(1)",
            "ftp://example.com/a.json",
            "jar:file:///a.jar!/a.json",
            "HTTPS://example.com/a.json",
            "Https://example.com/a.json",
            "HTTP://example.com/a.json",
            "https:/example.com/a.json",
            "https:example.com/a.json",
            "https:///example.com/a.json",
            "https://example.com\\@evil.test/a.json",
            "https://user:pw@example.com/a.json",
            "https://user@example.com/a.json",
            "https://example.com%2f@evil.test/a.json",
            "https://exa%6dple.com/a.json",
            "https://exa mple.com/a.json",
            "https://[::1]/a.json",
            "https://ex\u00e4mple.com/a.json",
            "https://example.com/\u00e4.json",
            "https://example.com/a\nb.json",
            "https://example.com/a\u0000.json",
            "https://-bad.example/a.json",
            "https://.example/a.json",
            "https://example.com:0/a.json",
            "https://example.com:abc/a.json",
            "https://",
            "http://",
            "",
            "   ",
            "a\u0000b.json",
            "a\tb.json",
        ],
    )
    fun `a hostile spelling is ignored`(value: String) {
        assertEquals(SchemaValue.Ignored, SchemaUris.classify(value))
    }

    @Test
    fun `both hosts of schemastore are one address`() {
        assertEquals(
            "https://www.schemastore.org/package.json",
            SchemaUris.normalize("https://json.schemastore.org/package.json"),
        )
        assertEquals(
            "https://www.schemastore.org/package.json",
            SchemaUris.normalize("http://JSON.SchemaStore.org/package.json#x"),
        )
        assertEquals(
            "https://www.schemastore.org/package.json",
            SchemaUris.normalize("https://www.schemastore.org/package.json"),
        )
        assertEquals(
            "https://json.schemastore.org.evil.test/a",
            SchemaUris.normalize("https://json.schemastore.org.evil.test/a"),
        )
        assertEquals("https://x.json.schemastore.org/a", SchemaUris.normalize("https://x.json.schemastore.org/a"))
        assertEquals("https://www.schemastore.org:8443/a", SchemaUris.normalize("https://json.schemastore.org:8443/a"))
        assertEquals(
            SchemaValue.Remote("https://www.schemastore.org/package", plainHttp = false),
            SchemaUris.classify("https://json.schemastore.org/package"),
        )
    }

    @Test
    fun `the edges of the character rules`() {
        // Space is the first character that is allowed in a path, the delete character the first that is not.
        assertEquals(SchemaValue.Relative("a b.json"), SchemaUris.classify("a b.json"))
        assertEquals(SchemaValue.Ignored, SchemaUris.classify("a\u001fb.json"))
        assertEquals(SchemaValue.Ignored, SchemaUris.classify("a\u007fb.json"))
        assertEquals(SchemaValue.Relative("aä.json"), SchemaUris.classify("aä.json"))
        // A tilde is the last character a remote address may hold, anything above is refused.
        assertEquals(
            SchemaValue.Remote("https://example.com/~user/a.json", plainHttp = false),
            SchemaUris.classify("https://example.com/~user/a.json"),
        )
        assertEquals(SchemaValue.Ignored, SchemaUris.classify("https://example.com/\u007f.json"))
        assertEquals(SchemaValue.Ignored, SchemaUris.classify("https://example.com/\u0080.json"))
        // Ports: 0 is refused, the rest is kept.
        assertEquals(SchemaValue.Ignored, SchemaUris.classify("https://example.com:0/a.json"))
        assertEquals(
            SchemaValue.Remote("https://example.com:1/a.json", plainHttp = false),
            SchemaUris.classify("https://example.com:1/a.json"),
        )
        assertEquals("https://example.com:0/a.json", SchemaUris.normalize("https://example.com:0/a.json"))
        assertEquals("https://example.com/a.json", SchemaUris.normalize("https://example.com/a.json"))
    }

    @Test
    fun `a host is letters, digits, dots and hyphens that do not start or end with a dot or hyphen`() {
        listOf("example.com", "a", "a-b.example.com", "1.2.3.4", "xn--bcher-kva.example").forEach {
            assertEquals(
                SchemaValue.Remote("https://$it/a.json", plainHttp = false),
                SchemaUris.classify("https://$it/a.json"),
            )
        }
        listOf("-a.example", "a-.example", "a.example-", ".a.example").forEach {
            assertEquals(SchemaValue.Ignored, SchemaUris.classify("https://$it/a.json"), it)
        }
    }

    @Test
    fun `a value of exactly 2048 characters is still read`() {
        assertEquals(SchemaValue.Relative("a".repeat(2048)), SchemaUris.classify("a".repeat(2048)))
        assertEquals(SchemaValue.Ignored, SchemaUris.classify("a".repeat(2049)))
    }

    @Test
    fun `a value over 2048 characters is ignored`() {
        assertEquals(SchemaValue.Ignored, SchemaUris.classify("https://example.com/" + "a".repeat(2048)))
        assertEquals(SchemaValue.Ignored, SchemaUris.classify("a".repeat(2049)))
        assertEquals(
            SchemaValue.Remote("https://example.com/" + "a".repeat(2000), plainHttp = false),
            SchemaUris.classify("https://example.com/" + "a".repeat(2000)),
        )
    }
}
