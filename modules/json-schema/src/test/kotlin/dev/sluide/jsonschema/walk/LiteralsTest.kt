package dev.sluide.jsonschema.walk

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import tools.jackson.databind.json.JsonMapper
import java.util.stream.Stream

/** How a string is written into a YAML text: plain where that reads back as the same string, else quoted. */
class LiteralsTest {
    companion object {
        private fun row(
            text: String,
            block: String,
            flow: String = block,
        ) = Arguments.of(text, block, flow)

        @JvmStatic
        fun strings(): Stream<Arguments> =
            Stream.of(
                row("module", "module"),
                row("x y", "x y"),
                row("say \"hi\"", "say \"hi\""),
                row("-x", "-x"),
                row("?x", "?x"),
                row(":x", ":x"),
                row("a:b", "a:b"),
                row("a#b", "a#b"),
                // words and numbers that YAML reads as another type
                row("yes", "\"yes\""),
                row("Off", "\"Off\""),
                row("NULL", "\"NULL\""),
                row("~", "\"~\""),
                row("1", "\"1\""),
                row("1e3", "\"1e3\""),
                row("0x1F", "\"0x1F\""),
                row("2020-01-02", "\"2020-01-02\""),
                // indicators and separators
                row("*x", "\"*x\""),
                row("!t", "\"!t\""),
                row("%p", "\"%p\""),
                row("@a", "\"@a\""),
                row("a: b", "\"a: b\""),
                row("a:", "\"a:\""),
                row("a #b", "\"a #b\""),
                row("-", "\"-\""),
                row("- x", "\"- x\""),
                row("? x", "\"? x\""),
                row(": x", "\": x\""),
                // blanks and control characters
                row("", "\"\""),
                row(" x", "\" x\""),
                row("x ", "\"x \""),
                row("a\nb", "\"a\\nb\""),
                row("a\u007fb", "\"a\u007fb\""),
                // a flow collection ends a plain scalar at these
                row("a,b", "a,b", "\"a,b\""),
                row("a]b", "a]b", "\"a]b\""),
                row("a}b", "a}b", "\"a}b\""),
                row("a[0]", "a[0]", "\"a[0]\""),
                row("a{b", "a{b", "\"a{b\""),
            )

        @JvmStatic
        fun keys(): Stream<Arguments> =
            Stream.of(
                row("on", "on"),
                row("a b", "a b"),
                row("1", "1"),
                row("x#y", "x#y"),
                row("a: b", "\"a: b\""),
                row("-", "\"-\""),
                row("#c", "\"#c\""),
                row("a,b", "a,b", "\"a,b\""),
                row("a[0]", "a[0]", "\"a[0]\""),
            )
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("strings")
    fun `a string is plain where that reads back the same and quoted where it does not`(
        text: String,
        block: String,
        flow: String,
    ) {
        assertEquals(block, Literals.yamlString(text))
        assertEquals(flow, Literals.yamlString(text, flow = true))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("keys")
    fun `a key is quoted only where plain would not parse`(
        text: String,
        block: String,
        flow: String,
    ) {
        assertEquals(block, Literals.yamlKey(text))
        assertEquals(flow, Literals.yamlKey(text, flow = true))
    }

    @Test
    fun `scalars render as JSON and a string as a YAML scalar in YAML`() {
        val mapper = JsonMapper()
        assertEquals("\"a,b\"", Literals.render(mapper.valueToTree("a,b"), yaml = false))
        assertEquals("a,b", Literals.render(mapper.valueToTree("a,b"), yaml = true))
        assertEquals("\"a,b\"", Literals.render(mapper.valueToTree("a,b"), yaml = true, flow = true))
        assertEquals("5", Literals.render(mapper.valueToTree(5), yaml = true, flow = true))
    }
}
