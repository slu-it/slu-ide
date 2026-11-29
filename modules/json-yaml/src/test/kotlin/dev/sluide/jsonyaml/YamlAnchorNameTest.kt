package dev.sluide.jsonyaml

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.stream.Stream
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `YamlAnchors.nameError` and its agreement with SnakeYAML. */
class YamlAnchorNameTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("errors")
    fun `a bad name gets its message`(
        name: String,
        message: String,
    ) {
        assertEquals(message, YamlAnchors.nameError(name))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("valid")
    fun `a valid name has no error and SnakeYAML takes it as anchor and alias`(name: String) {
        assertEquals(null, YamlAnchors.nameError(name))
        val text = "a: &$name 1\nb: *$name\n"
        val index = checkNotNull(YamlAnchors.index(text) { false })
        assertEquals(true, index.complete)
        assertEquals(listOf(name), index.anchors.map { it.name })
        assertEquals(listOf(name), index.aliases.map { it.name })
        assertEquals(0, index.aliases.single().anchor)
        assertEquals(emptyList(), YamlChecks.check(text).filter { it.severity == FindingSeverity.ERROR })
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(ints = [0, 1, 7, 0x7F, 0x80, 0x9F, 0xFFFE, 0xD800])
    fun `an unprintable character breaks SnakeYAML's anchor or alias`(code: Int) {
        val name = "x${code.toChar()}y"
        val text = "a: &$name 1\nb: *$name\n"
        assertEquals(CONTROL, YamlAnchors.nameError(name))
        val index = checkNotNull(YamlAnchors.index(text) { false })
        assertTrue(!index.complete || index.aliases.singleOrNull()?.name != name)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = [".", "/", "*", "&", ":"])
    fun `a character the extra message names breaks SnakeYAML's anchor or alias`(char: String) {
        val text = "a: &x${char}y 1\nb: *x${char}y\n"
        assertEquals(OTHER, YamlAnchors.nameError("x${char}y"))
        val index = checkNotNull(YamlAnchors.index(text) { false })
        assertTrue(!index.complete || index.aliases.single().name != "x${char}y")
    }

    companion object {
        private const val EMPTY = "The name is empty."
        private const val SPACE = "An anchor name cannot contain white space."
        private const val FLOW = "An anchor name cannot contain [ ] { } or a comma."

        private const val CONTROL = "An anchor name cannot contain control or unprintable characters."
        private const val OTHER = "An anchor name cannot contain / . * & or a colon."

        // LS and NEL end a line in YAML
        private val lineSeparator = 0x2028.toChar()
        private val nextLine = 0x85.toChar()

        @JvmStatic
        fun errors(): Stream<Arguments> =
            Stream.of(
                Arguments.of("", EMPTY),
                Arguments.of("a b", SPACE),
                Arguments.of(" a", SPACE),
                Arguments.of("a ", SPACE),
                Arguments.of("a\tb", SPACE),
                Arguments.of("a\nb", SPACE),
                Arguments.of("a\rb", SPACE),
                Arguments.of("a${lineSeparator}b", SPACE),
                Arguments.of("a${nextLine}b", SPACE),
                Arguments.of("a${0x2029.toChar()}b", SPACE),
                Arguments.of("a[b", FLOW),
                Arguments.of("a]b", FLOW),
                Arguments.of("a{b", FLOW),
                Arguments.of("a}b", FLOW),
                Arguments.of("a,b", FLOW),
                Arguments.of("a b,", SPACE),
                Arguments.of("a,[", FLOW),
                // SnakeYAML's scanner refuses these in a name (checked in `a: &<name> 1\nb: *<name>`)
                Arguments.of("a.b", OTHER),
                Arguments.of("a/b", OTHER),
                Arguments.of("a*b", OTHER),
                Arguments.of("*a", OTHER),
                Arguments.of("a&b", OTHER),
                Arguments.of("a:b", OTHER),
                Arguments.of(":a", OTHER),
                Arguments.of("a:", OTHER),
                Arguments.of("a${0.toChar()}b", CONTROL),
                Arguments.of("a${1.toChar()}b", CONTROL),
                Arguments.of("a${7.toChar()}b", CONTROL),
                Arguments.of("a${0x7F.toChar()}b", CONTROL),
                Arguments.of("a${0x80.toChar()}b", CONTROL),
                Arguments.of("a${0x9F.toChar()}b", CONTROL),
                Arguments.of("a${0xFFFE.toChar()}b", CONTROL),
                Arguments.of("a${0xD800.toChar()}b", CONTROL),
            )

        @JvmStatic
        fun valid(): Stream<String> =
            Stream.of(
                "a",
                "base",
                "a-b",
                "a_b",
                "A1",
                "1",
                "a!b",
                "a#b",
                "a'b",
                "a\"b",
                "a|b",
                "a>b",
                "a@b",
                "a%b",
                "a?b",
                "a=b",
                "a\\b",
                "é",
                "日本",
                "😀",
                "a😀b",
                "a${0xA0.toChar()}b",
                "a${0x1680.toChar()}b",
                "a${0x2003.toChar()}b",
                "a${0x202F.toChar()}b",
                "a${0x3000.toChar()}b",
                "<<",
            )
    }
}
