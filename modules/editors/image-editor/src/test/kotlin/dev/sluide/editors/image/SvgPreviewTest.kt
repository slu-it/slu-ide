package dev.sluide.editors.image

import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.LiveUpdate
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SvgPreviewTest {
    @TempDir
    lateinit var dir: Path

    private val svg =
        """<svg xmlns="http://www.w3.org/2000/svg" width="20" height="10"><rect width="20" height="10"/></svg>"""

    private fun build(
        text: String,
        dark: Boolean = false,
    ): BuiltPage = SvgPreview.build(text, Path.of("a.svg"), dark, Path.of("."), null)

    private fun page(
        text: String,
        dark: Boolean = false,
    ) = ImagePage.render(text.toByteArray(), "image/svg+xml", dark)

    @Test
    fun `a live build on another thread gives the page load would show`() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            val built = pool.submit(Callable { build(svg, true) }).get()

            assertEquals(page(svg, true), built.html)
            assertEquals(LiveUpdate.RELOAD, SvgPreview.liveUpdate)
            assertNull(built.problem)
            assertTrue(built.body.contains("<img"))
            assertEquals(build("<svg/>").frame, built.frame)
        } finally {
            pool.shutdown()
        }
    }

    @Test
    fun `well-formed text has no problem`() {
        assertNull(build(svg).problem)
        assertNull(build("<?xml version=\"1.0\"?>\n<!-- c --><svg><g/></svg>\n").problem)
    }

    @Test
    fun `a half-typed SVG has the parser's message with its place as problem`() {
        val text = "<svg>\n<rect width=\"1\"\n</svg>"
        val built = build(text)

        // The JDK localises its messages: only their structure is asserted.
        assertStructure("Line 3, column 1: ", built.problem)
        assertEquals(page(text), built.html)
        assertStructure("Line 1, column 1: ", build("").problem)
        assertStructure("Line 1, column 11: ", build("<svg><g></svg>").problem)
    }

    private fun assertStructure(
        place: String,
        problem: String?,
    ) {
        assertTrue(problem.orEmpty().startsWith(place), problem)
        val message = problem.orEmpty().removePrefix(place)
        assertTrue(message.isNotBlank() && "ParseError" !in message && "Message:" !in message, problem)
        assertTrue("http://" !in message && '?' !in message.substringBefore(' '), problem)
    }

    @Test
    fun `namespace and attribute errors are sentences, not the parser's message keys`() {
        assertEquals(
            "Line 1, column 63: The prefix \"xlink\" of the attribute \"xlink:href\" is not bound to a namespace.",
            build("""<svg xmlns="http://www.w3.org/2000/svg"><use xlink:href="#a"/></svg>""").problem,
        )
        assertEquals(
            "Line 1, column 7: The prefix \"x\" of the element \"x:a\" is not bound to a namespace.",
            build("<x:a/>").problem,
        )
        assertEquals(
            "Line 1, column 17: The attribute \"x\" appears twice in the element \"a\".",
            build("<a x='1' x='2'/>").problem,
        )
    }

    @Test
    fun `an unknown message key shows its name, never the key's URL`() {
        for (arguments in listOf("a", "a&b", "a&b&c")) {
            assertEquals(
                "SomethingElse",
                SvgSyntax.readable("http://www.w3.org/TR/1999/REC-xml-names-19990114#SomethingElse?$arguments"),
            )
        }
        assertEquals("Plain text.", SvgSyntax.readable("Plain text."))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "AttributePrefixUnbound?use&xlink:href",
            "ElementPrefixUnbound?x",
            "AttributeNotUnique",
            "AttributeNotUnique?a",
        ],
    )
    fun `a known key with too few arguments shows its name`(key: String) {
        assertEquals(
            key.substringBefore('?'),
            SvgSyntax.readable("http://www.w3.org/TR/1999/REC-xml-names-19990114#$key"),
        )
    }

    @Test
    fun `an entity of a DOCTYPE is not resolved and no file is read`() {
        val secret = dir.resolve("secret.txt").apply { writeText("TOPSECRET") }
        val text =
            "<!DOCTYPE svg [<!ENTITY x SYSTEM \"${secret.toUri()}\">]>" +
                "<svg xmlns=\"http://www.w3.org/2000/svg\">&x;</svg>"

        val problem = build(text).problem

        assertNotNull(problem, "an undeclared entity is an error with DTDs off")
        assertTrue("TOPSECRET" !in problem)
        assertEquals("TOPSECRET", secret.readText())
    }

    @ParameterizedTest
    @ValueSource(ints = [10, 30])
    fun `a billion laughs does not expand`(levels: Int) {
        val defs =
            buildString {
                append("<!ENTITY l0 \"lol\">")
                for (i in 1 until levels) append("<!ENTITY l$i \"").append("&l${i - 1};".repeat(10)).append("\">")
            }
        val text = "<!DOCTYPE svg [$defs]><svg>&l${levels - 1};</svg>"

        val started = System.nanoTime()
        val problem = build(text).problem

        assertNotNull(problem)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
    }

    @Test
    fun `nesting deeper than the limit is a problem, not a stack overflow`() {
        val text = "<a>".repeat(5_000) + "</a>".repeat(5_000)

        assertNotNull(build(text).problem)
    }

    @ParameterizedTest
    @ValueSource(ints = [250, 251, 255])
    fun `nesting up to 250 elements is fine`(depth: Int) {
        val text = "<a>".repeat(depth) + "</a>".repeat(depth)

        assertEquals(depth > 250, build(text).problem != null)
    }

    @Test
    fun `many built-in entity references are fine`() {
        assertNull(build("<svg><text>" + "&amp;".repeat(200_000) + "</text></svg>").problem)
    }
}
