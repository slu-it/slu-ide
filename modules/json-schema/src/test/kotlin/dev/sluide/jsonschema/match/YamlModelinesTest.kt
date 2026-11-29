package dev.sluide.jsonschema.match

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import java.time.Duration

/** Where a `yaml-language-server` modeline counts and what its value is. */
class YamlModelinesTest {
    private val line = "# yaml-language-server: \$schema=S"

    private fun scan(
        text: String,
        last: Int = 5,
    ) = YamlModelines.scan(text, last)

    @Test
    fun `a modeline among the comments at the top is document zero's`() {
        assertEquals(mapOf(0 to "S"), scan("$line\na: 1\n"))
        assertEquals(mapOf(0 to "S"), scan("# note\n\n  \n$line\na: 1\n"))
        assertEquals(mapOf(0 to "S"), scan("  $line\na: 1\n"))
    }

    @Test
    fun `the first modeline of a document is the one that counts`() {
        assertEquals(mapOf(0 to "S"), scan("$line\n# yaml-language-server: \$schema=T\na: 1\n"))
    }

    @Test
    fun `a modeline after content is not one`() {
        assertEquals(emptyMap<Int, String>(), scan("a: 1\n$line\n"))
        assertEquals(emptyMap<Int, String>(), scan("- x\n$line\n"))
    }

    @Test
    fun `a separator line starts the next document, with or without a trailing comment`() {
        assertEquals(mapOf(1 to "S"), scan("a: 1\n---\n$line\nb: 2\n"))
        assertEquals(mapOf(1 to "S"), scan("a: 1\n--- # second\n$line\nb: 2\n"))
        assertEquals(mapOf(1 to "S"), scan("a: 1\n---\t# second\n$line\nb: 2\n"))
        assertEquals(mapOf(1 to "S"), scan("a: 1\n---   \n$line\nb: 2\n"))
        assertEquals(mapOf(1 to "S"), scan("a: 1\r\n---\r\n$line\r\nb: 2\r\n"))
    }

    @Test
    fun `content on the separator line is content`() {
        assertEquals(emptyMap<Int, String>(), scan("a: 1\n--- b: 2\n$line\n"))
        assertEquals(emptyMap<Int, String>(), scan("a: 1\n---\tb: 2\n$line\n"))
        assertEquals(emptyMap<Int, String>(), scan("--- b: 2\n$line\n"))
        assertEquals(emptyMap<Int, String>(), scan("--- |\n$line\n"))
    }

    @Test
    fun `a line that only starts like a separator is content`() {
        assertEquals(emptyMap<Int, String>(), scan("----\n$line\n"))
        assertEquals(emptyMap<Int, String>(), scan("---x\n$line\n"))
        assertEquals(emptyMap<Int, String>(), scan("--\n$line\n"))
        assertEquals(mapOf(0 to "S"), scan("# c\n$line\n---x\n"))
    }

    @Test
    fun `a leading separator does not start a document of its own`() {
        assertEquals(mapOf(0 to "S"), scan("---\n$line\na: 1\n"))
        assertEquals(mapOf(0 to "S"), scan("$line\n---\na: 1\n"))
    }

    @Test
    fun `every separator after the first content starts a document, also one right after another`() {
        assertEquals(mapOf(2 to "S"), scan("a: 1\n---\n---\n$line\nb: 2\n"))
        assertEquals(mapOf(3 to "S"), scan("a: 1\n---\n---\n---\n$line\nb: 2\n"))
        assertEquals(mapOf(1 to "S"), scan("---\n---\n$line\nb: 2\n"))
        assertEquals(mapOf(2 to "S"), scan("---\n---\n---\n$line\nb: 2\n"))
        assertEquals(mapOf(1 to "S"), scan("# c\n---\n---\n$line\n"))
        assertEquals(mapOf(1 to "S"), scan("%YAML 1.2\n---\n---\n$line\n"))
    }

    @Test
    fun `what follows a document end line is a new document, with or without a separator`() {
        assertEquals(mapOf(1 to "S"), scan("a: 1\n...\n$line\nb: 2\n"))
        assertEquals(mapOf(1 to "S"), scan("a: 1\n...\n---\n$line\nb: 2\n"))
        assertEquals(mapOf(2 to "S"), scan("a: 1\n...\nb: 2\n---\n$line\nc: 3\n"))
        assertEquals(mapOf(2 to "S"), scan("a: 1\n---\n...\n$line\nb: 2\n"))
        assertEquals(mapOf(0 to "S"), scan("$line\n...\n---\nb: 2\n"))
        // At the top of the text a document end opens nothing.
        assertEquals(mapOf(0 to "S"), scan("...\n$line\na: 1\n"))
    }

    @Test
    fun `a document end line and a directive are not content`() {
        assertEquals(mapOf(0 to "S"), scan("%YAML 1.2\n$line\n---\na: 1\n"))
        assertEquals(mapOf(0 to "S"), scan("# c\n...\n$line\na: 1\n"))
        assertEquals(mapOf(1 to "S"), scan("a: 1\n...\n$line\n"))
    }

    @Test
    fun `documents after the last one asked for are not scanned`() {
        val second = "# yaml-language-server: \$schema=T"
        val third = "# yaml-language-server: \$schema=U"
        val text = "$line\na: 1\n---\n$second\nb: 2\n---\n$third\nc: 3\n"
        assertEquals(mapOf(0 to "S"), scan(text, 0))
        assertEquals(mapOf(0 to "S", 1 to "T"), scan(text, 1))
        assertEquals(mapOf(0 to "S", 1 to "T", 2 to "U"), scan(text, 2))
        assertEquals(emptyMap<Int, String>(), scan(text, -1))
    }

    @Test
    fun `text without the marker has no modelines`() {
        assertEquals(emptyMap<Int, String>(), scan("# just a comment\na: 1\n"))
        assertEquals(emptyMap<Int, String>(), scan(""))
    }

    @Test
    fun `the value is cut at the spaces around it and a pair of matching quotes is removed`() {
        assertEquals(mapOf(0 to "S"), scan("#yaml-language-server:\$schema=S\n"))
        assertEquals(mapOf(0 to "S"), scan("# yaml-language-server  :  \$schema  =  S   \n"))
        assertEquals(mapOf(0 to "S T"), scan("# yaml-language-server: \$schema=S T\n"))
        assertEquals(mapOf(0 to "S"), scan("# yaml-language-server: \$schema=\"S\"\n"))
        assertEquals(mapOf(0 to "S"), scan("# yaml-language-server: \$schema='S'\n"))
        assertEquals(mapOf(0 to "\"S"), scan("# yaml-language-server: \$schema=\"S\n"))
        assertEquals(mapOf(0 to "\"S'"), scan("# yaml-language-server: \$schema=\"S'\n"))
        assertEquals(mapOf(0 to "\""), scan("# yaml-language-server: \$schema=\"\n"))
        assertEquals(mapOf(0 to "'"), scan("# yaml-language-server: \$schema='\n"))
        assertEquals(mapOf(0 to "a\"b\""), scan("# yaml-language-server: \$schema=a\"b\"\n"))
        // The same character at both ends is a quote only when it is one.
        assertEquals(mapOf(0 to "aXa"), scan("# yaml-language-server: \$schema=aXa\n"))
    }

    @Test
    fun `a modeline with no value or an empty quoted one is none`() {
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server: \$schema=\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server: \$schema=   \n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server: \$schema=\"\"\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server: \$schema=''\n"))
    }

    @Test
    fun `a comment that is not a modeline is skipped and the next one still counts`() {
        assertEquals(mapOf(0 to "S"), scan("# yaml-language-server: \$other=X\n# note\n$line\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server: schema=S\n"))
        assertEquals(emptyMap<Int, String>(), scan("# x yaml-language-server: \$schema=S\n"))
        assertEquals(emptyMap<Int, String>(), scan("yaml-language-server: \$schema=S\n"))
    }

    @Test
    fun `the modeline of a document is its own, else the one at the top`() {
        val scanned = mapOf(0 to "top", 2 to "third")
        assertEquals("top", YamlModelines.valueFor(scanned, 0))
        assertEquals("top", YamlModelines.valueFor(scanned, 1))
        assertEquals("third", YamlModelines.valueFor(scanned, 2))
        assertEquals("top", YamlModelines.valueFor(scanned, 3))
        assertEquals(null, YamlModelines.valueFor(emptyMap(), 0))
        assertEquals(null, YamlModelines.valueFor(mapOf(1 to "x"), 0))
        assertEquals(null, YamlModelines.valueFor(mapOf(1 to "x"), 2))
    }

    @Test
    fun `tabs separate the parts of a modeline and trailing white space is cut`() {
        assertEquals(mapOf(0 to "S"), scan("#\tyaml-language-server\t:\t\$schema\t=\tS\t\n"))
        assertEquals(mapOf(0 to "S"), scan("#yaml-language-server:\$schema=S \t \n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server :\$schema\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-serverx: \$schema=S\n"))
    }

    @Test
    fun `a long comment line is read in linear time`() {
        val spaced = "# yaml-language-server: \$schema=a" + " ".repeat(1_000_000) + "b\n"
        assertTimeoutPreemptively(Duration.ofSeconds(1)) { scan(spaced) }
        val noSchema = "# yaml-language-server: " + "x".repeat(5 * 1024 * 1024) + "\n"
        assertTimeoutPreemptively(Duration.ofSeconds(1)) { scan(noSchema) }
        val manySpaces = "# yaml-language-server" + " ".repeat(5 * 1024 * 1024) + "x\n"
        assertTimeoutPreemptively(Duration.ofSeconds(1)) { scan(manySpaces) }
    }

    @Test
    fun `each part of the modeline must be there, also when the wrong text has the right length`() {
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-sarver: \$schema=S\n# yaml-language-server\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server; \$schema=S\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server: \$schemb=S\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server: \$schema:S\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server: \$schema\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server:\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server\n"))
    }

    @Test
    fun `vertical tab and form feed count as white space between the parts`() {
        assertEquals(mapOf(0 to "S"), scan("#\u000Byaml-language-server\u000C:\u000B\$schema\u000C=\u000BS\n"))
    }

    @Test
    fun `a value with a Unicode line terminator is none`() {
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server: \$schema=a\u0085b\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server: \$schema=a\u2028b\n"))
        assertEquals(emptyMap<Int, String>(), scan("# yaml-language-server: \$schema=a\u2029b\n"))
        assertEquals(mapOf(0 to "a\u00A1b"), scan("# yaml-language-server: \$schema=a\u00A1b\n"))
    }

    @Test
    fun `one leading byte order mark is skipped`() {
        assertEquals(mapOf(0 to "S"), scan("\uFEFF$line\nfoo: 1\n"))
        assertEquals(mapOf(0 to "S"), scan("\uFEFF%YAML 1.2\n---\n$line\nfoo: 1\n"))
        assertEquals(emptyMap<Int, String>(), scan("\uFEFF\uFEFF$line\nfoo: 1\n"))
    }
}
