package dev.sluide.editors.asciidoc.engine

import dev.sluide.editors.intelligence.SourceSeverity
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.io.path.writeText
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AsciidocEngineTest {
    @TempDir
    lateinit var root: Path

    private val engine by lazy { startedEngine() }

    private fun convert(text: String) = engine.convert(text, root.resolve("main.adoc"), root)

    @Test
    fun `converts to embedded HTML with the title, section anchors and xrefs to adoc files`() {
        val result = convert("= The Title\n\n== A Section\n\nSee xref:other.adoc#x[the other].\n")

        val page = page(result)
        assertEquals("The Title", page.selectFirst("h1")?.text(), result.body)
        assertEquals(1, page.select("h2#_a_section > a.anchor[href=#_a_section]").size, result.body)
        assertEquals(1, page.select("a[href=other.adoc#x]").size, result.body)
        assertTrue("<html" !in result.body && "id=\"header\"" !in result.body, result.body)
        assertEquals("The Title", result.title)
    }

    @Test
    fun `the title is plain text, and a document without a header has none`() {
        assertEquals("A & <B> bold", convert("= A & <B> *bold*\n\ntext\n").title)
        assertNull(convert("== Only a Section\n\ntext\n").title)
    }

    @Test
    fun `the stylesheet attribute is reported as the document sets it, with its folder`() {
        val plain = convert("= T\n\ntext\n")
        assertNull(plain.stylesheet)
        assertNull(plain.stylesdir)
        // Measured with the real engine in SECURE mode: the attributes survive, Asciidoctor's default folder is ".".
        val header = convert("= T\n:stylesheet: my.css\n\ntext\n")
        assertEquals("my.css", header.stylesheet)
        assertEquals(".", header.stylesdir)
        val withDir = convert("= T\n:stylesheet: my.css\n:stylesdir: sub\n\ntext\n")
        assertEquals("sub", withDir.stylesdir)
        assertEquals("../../etc/passwd", convert(":stylesheet: ../../etc/passwd\n\ntext\n").stylesheet)
        assertNull(convert("= T\n:stylesheet!:\n\ntext\n").stylesheet)
        val noDir = convert("= T\n:stylesheet: my.css\n:stylesdir!:\n\ntext\n")
        assertEquals("my.css", noDir.stylesheet)
        assertNull(noDir.stylesdir)
    }

    @Test
    fun `the imagesdir attribute is reported as the document sets it`() {
        assertNull(convert("= T\n\ntext\n").imagesdir)
        // Measured with the real engine in SECURE mode: the attribute survives as written.
        assertEquals("img", convert("= T\n:imagesdir: img\n\ntext\n").imagesdir)
        assertEquals("../up", convert(":imagesdir: ../up\n\ntext\n").imagesdir)
        assertNull(convert("= T\n:imagesdir: img\n:imagesdir!:\n\ntext\n").imagesdir)
    }

    @Test
    fun `converts in the SECURE safe mode`() {
        val result = convert("Mode {safe-mode-name}.\n")

        assertTrue("Mode secure." in result.body, result.body)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "----\nunclosed listing\n\n====\nunclosed example\n|===\n| cell",
            "\u0000\u0000 = \u0000\nplain text",
        ],
    )
    fun `odd texts convert without failing`(text: String) {
        val result = convert(text)

        assertTrue(result.body.contains(text.lines()[1]), result.body)
        assertTrue(result.problems.none { it.message.startsWith("Asciidoctor could not") }, "${result.problems}")
    }

    @Test
    fun `an empty text gives an empty page`() {
        val result = convert("")

        assertEquals(
            AsciidocResult("", emptyList(), emptySet(), emptyList(), emptyMap(), null, null, null, null),
            result,
        )
    }

    @Test
    fun `random text converts`() {
        val random = Random(42)
        val text = String(ByteArray(20_000) { random.nextInt(256).toByte() }, Charsets.ISO_8859_1)

        val result = convert(text)

        assertTrue(result.body.isNotEmpty())
        assertTrue(result.problems.none { it.message.startsWith("Asciidoctor could not") }, "${result.problems}")
    }

    @Test
    fun `a list nested too deep for the stack gives a result that says so and the engine converts on`() {
        val deep = (1..1000).joinToString("\n") { "*".repeat(it) + " item" }
        var result: AsciidocResult? = null
        // A small stack makes the overflow certain whatever the JIT compiled (a 2 MB stack overflowed at 300 levels).
        val thread = Thread(null, { result = convert(deep) }, "small-stack", 256L * 1024)
        thread.start()
        thread.join()

        val failed = checkNotNull(result)
        assertEquals("""<div class="paragraph"><p>This document could not be rendered.</p></div>""", failed.body)
        assertEquals(
            listOf(
                AsciidocProblem(
                    null,
                    SourceSeverity.ERROR,
                    "Asciidoctor could not convert the document: StackOverflowError",
                ),
            ),
            failed.problems,
        )
        assertTrue("next" in convert("next").body)
    }

    @ParameterizedTest
    @CsvSource("boom,boom", "' ',IllegalStateException")
    fun `a conversion that fails names the error, or its type without a message`(
        message: String,
        reason: String,
    ) {
        val failing =
            AsciidocEngine(
                { stubAsciidoctor(onLoad = { throw IllegalStateException(message) }) },
                Runnable::run,
                { false },
            )
        assertTrue(failing.awaitReady(within(10)))

        val result = failing.convert("text", root.resolve("main.adoc"), root)

        assertEquals(
            listOf(AsciidocProblem(null, SourceSeverity.ERROR, "Asciidoctor could not convert the document: $reason")),
            result.problems,
        )
    }

    @Test
    fun `the app's engine starts its own Asciidoctor and refuses to convert once closed`() {
        // A JRuby of its own, shut down again: the other tests share one.
        val appEngine = AsciidocEngine()
        assertTrue(appEngine.awaitReady(within(60)))

        appEngine.close()

        // Off the FX thread the closed engine is what refuses.
        val error =
            assertFailsWith<IllegalStateException> { appEngine.convert("text", root.resolve("main.adoc"), root) }
        assertEquals("The AsciiDoc engine is closed", error.message)
    }

    @Test
    fun `three threads converting at once get the results of one thread, each its own problems`() {
        root.resolve("part.adoc").writeText("[[dup]]\nIncluded.\n\n[plantuml]\n----\nA -> B\n----\n")
        val texts =
            listOf(
                "= One\n\nUses {missing-one}.\n\n[[anchor-one]]\nText.\n",
                "= Two\n\n== Section\n\n==== Skipped\n\nSee <<nowhere>>.\n",
                "= Three\n\n[[dup]]\nMain.\n\ninclude::part.adoc[]\n",
            )
        val expected = texts.map(::convert)
        assertTrue(expected.all { it.problems.isNotEmpty() }, "$expected")
        val start = CountDownLatch(1)
        val results = texts.map { Collections.synchronizedList(mutableListOf<AsciidocResult>()) }
        val threads =
            texts.indices.map { index ->
                Thread({
                    start.await()
                    repeat(50) { results[index] += convert(texts[index]) }
                }, "converter-$index")
            }
        threads.forEach(Thread::start)
        start.countDown()
        threads.forEach { it.join(60_000) }

        for (index in texts.indices) {
            assertEquals(50, results[index].size)
            assertTrue(results[index].all { it == expected[index] }, "thread $index: ${results[index].distinct()}")
        }
    }
}
