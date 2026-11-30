package dev.sluide.jsonyaml

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.stream.Stream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `YamlAnchors.aliasPlace`: where a started alias may be completed and which anchors are in reach. */
class YamlAliasPlaceTest {
    /** The place for [marked], whose `|` is the caret, as `prefix|replace range|anchor names@name start`. */
    private fun place(marked: String): String? {
        val caret = marked.indexOf('|')
        val text = marked.removeRange(caret, caret + 1)
        val index = checkNotNull(YamlAnchors.index(text) { false })
        val place = YamlAnchors.aliasPlace(text, caret, index) ?: return null
        val names = place.anchors.joinToString(",") { "${it.name}@${it.nameStart}" }
        return "${place.prefix}|${place.replaceStart}-${place.replaceEnd}|$names"
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("places")
    fun `a place with its prefix, range and anchors`(
        marked: String,
        expected: String?,
    ) {
        assertEquals(expected, place(marked))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["*|", "a: *|", "a: *ab|", "a: *a|b", "a: **|", "a: &x 1\nb: *x|"])
    fun `a caret right after a star and its name typed so far starts an alias`(marked: String) {
        val caret = marked.indexOf('|')

        assertTrue(YamlAnchors.startsAlias(marked.removeRange(caret, caret + 1), caret))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["|*", "a: |*x", "|", "ab|", "a: *a b|", "a: *a.|", "a: *a,|", "a: 2|*"])
    fun `a caret elsewhere does not start an alias`(marked: String) {
        val caret = marked.indexOf('|')

        assertFalse(YamlAnchors.startsAlias(marked.removeRange(caret, caret + 1), caret))
    }

    @Test
    fun `a caret outside the text does not start an alias`() {
        assertFalse(YamlAnchors.startsAlias("a: *x", 99))
    }

    @Test
    fun `the anchors of an incomplete index are the parsed ones plus the tokens above the caret`() {
        val marked = "a: &p 1\nx: [1\ny: &z 2 }\nw: *|"
        val text = marked.replace("|", "")
        val index = checkNotNull(YamlAnchors.index(text) { false })
        assertFalse(index.complete)
        assertEquals(listOf("p"), index.anchors.map { it.name })
        assertEquals("|28-28|p@4,z@18", place(marked))
    }

    private fun anchorsOf(text: String): List<YamlAnchor> {
        val index = checkNotNull(YamlAnchors.index(text) { false })
        return checkNotNull(YamlAnchors.aliasPlace(text, text.length, index)).anchors
    }

    @Test
    fun `an anchor of the index keeps its node span in the place`() {
        val text = "a: &x\n  k: 1\n  j: 2\nb: *"
        val anchor = anchorsOf(text).single()
        assertEquals("&x\n  k: 1\n  j: 2", text.substring(anchor.nodeStart, anchor.nodeEnd))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("lineBreaks")
    fun `an anchor read only by tokens has a node ending with its line`(lineBreak: String) {
        val text = "x: [1${lineBreak}y: &z 2 }${lineBreak}w: *"
        val anchor = anchorsOf(text).single()
        assertEquals("&z 2 }", text.substring(anchor.nodeStart, anchor.nodeEnd))
        assertEquals("z", text.substring(anchor.nameStart, anchor.nameEnd))
    }

    @Test
    fun `an anchor read only by tokens on the last line ends with the text`() {
        val text = "x: [1\ny: &z 2 }, *"
        val anchor = anchorsOf(text).single()
        assertEquals("&z 2 }, *", text.substring(anchor.nodeStart, anchor.nodeEnd))
    }

    @ParameterizedTest(name = "document {1} of {0}")
    @MethodSource("tokenDocuments")
    fun `an anchor read only by tokens counts its document as the parser does`(
        prefix: String,
        document: Int,
    ) {
        val text = prefix + "x: [1\ny: &z 2 }\nw: *"
        assertEquals(document, anchorsOf(text).single().document)
    }

    @Test
    fun `an earlier alias does not end the scan before the caret`() {
        assertEquals("|26-26|x@4,y@18", place("a: &x 1\nb: *x\nc: &y 2\nd: *|"))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["a: \"\\UFFFFFFFF\"\nb: *|", "a: \"\\x\nb: *|"])
    fun `a bad escape above the caret is no place`(marked: String) {
        assertNull(place(marked))
    }

    @Test
    fun `a NUL ends the name at the caret's side`() {
        assertNull(place("- &a 1\n- *${0.toChar()}x|"))
    }

    @Test
    fun `a name that runs back to a star in the name is no place`() {
        assertNull(place("- &a 1\n- *a*b|"))
    }

    @Test
    fun `a caret outside the text is no place`() {
        val index = checkNotNull(YamlAnchors.index("a: *") { false })
        assertNull(YamlAnchors.aliasPlace("a: *", 99, index))
        assertNull(YamlAnchors.aliasPlace("a: *", -1, index))
    }

    companion object {
        @JvmStatic
        fun lineBreaks(): Stream<String> =
            Stream.of(
                "\n",
                "\r\n",
                "\r",
                0x85.toChar().toString(),
                0x2028.toChar().toString(),
                0x2029.toChar().toString(),
            )

        @JvmStatic
        fun tokenDocuments(): Stream<Arguments> =
            Stream.of(
                Arguments.of("", 0),
                Arguments.of("---\n", 0),
                Arguments.of("%YAML 1.2\n---\n", 0),
                Arguments.of("a: 1\n---\n", 1),
                Arguments.of("---\na: 1\n---\n", 1),
                Arguments.of("a: 1\n...\n", 1),
                Arguments.of("a: 1\n...\n---\n", 1),
                Arguments.of("a: 1\n---\nb: 1\n---\n", 2),
            )

        @JvmStatic
        fun places(): Stream<Arguments> =
            Stream.of(
                // text offsets: "a: &x 1\nb: *" has the star at 11
                Arguments.of("a: &x 1\nb: *|", "|12-12|x@4"),
                Arguments.of("- &bar 1\n- &baz 2\n- *ba|", "ba|21-23|bar@3,baz@12"),
                Arguments.of("[&a 1, *|", "|8-8|a@2"),
                Arguments.of("base: &d {x: 1}\nm:\n  <<: *|", "|26-26|d@7"),
                Arguments.of("a: &x 1\nb: [*|", "|13-13|x@4"),
                Arguments.of("- &abc 1\n- *a|bc", "a|12-15|abc@3"),
                Arguments.of("- &abc 1\n- *ab|c, x", "ab|12-15|abc@3"),
                Arguments.of("- &abc 1\n- {k: *|}", "|16-16|abc@3"),
                Arguments.of("*|", "|1-1|"),
                Arguments.of("abc|", null),
                // an alias key at a line start in a block mapping
                Arguments.of("a: &x 1\n*|", "|9-9|x@4"),
                Arguments.of("a:\n  b: &x 1\n  *|", "|16-16|x@9"),
                Arguments.of("a: &x 1\n*| : v\n", "|9-9|x@4"),
                // the name ends where the scanner ends an alias name
                Arguments.of("{&ab k: 1, *a|: x}", "a|12-13|ab@2"),
                Arguments.of("- &ab 1\n- {*a|: x}", "a|12-13|ab@3"),
                Arguments.of("- &a 1\n- *a.b|", null),
                Arguments.of("a: [1, ab|", null),
                Arguments.of("|", null),
                Arguments.of("a: &x 1\nb: ab|", null),
                Arguments.of("- &a 1\n- {*|", "|11-11|a@3"),
                Arguments.of("- &a 1\n- [1,*|", "|13-13|a@3"),
                Arguments.of("a: &x 1\n---\n*|", "|13-13|"),
                // not where an alias starts
                Arguments.of("a: &x 1 # *|", null),
                Arguments.of("# *|", null),
                Arguments.of("a: &x 1\nb: \"*|a\"", null),
                Arguments.of("a: &x 1\nb: '*|a'", null),
                Arguments.of("a: &x 1\nb: \"x\n  *|a\"", null),
                Arguments.of("a: &x 1\nb: foo *|", null),
                Arguments.of("a: &x 1\nb: |\n  *|", null),
                Arguments.of("a: &x 1\nb: a:*|", null),
                Arguments.of("a: &x 1\nb: |", null),
                Arguments.of("a: &x 1\nb: *x |", null),
                // only anchors above the caret and in the same document
                Arguments.of("a: *|\nb: &y 2", "|4-4|"),
                Arguments.of("a: &x 1\n---\nb: *|", "|16-16|"),
                Arguments.of("a: &x 1\n---\nb: &y 2\nc: *|", "|24-24|y@16"),
                Arguments.of("a: &x 1\n...\nb: &y 2\nc: *|", "|24-24|y@16"),
                // the nearest definition per name, in text order
                Arguments.of("a: &x 1\nb: &y 2\nc: &x 3\nd: *|", "|28-28|y@12,x@20"),
                Arguments.of("${0xFEFF.toChar()}a: &x 1\nb: *|", "|13-13|x@5"),
                Arguments.of("😀: &x 1\r\nb: *|", "|14-14|x@5"),
            )
    }
}
