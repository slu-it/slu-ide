package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.AsciidocProblem
import dev.sluide.editors.asciidoc.engine.ConversionContext
import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions
import dev.sluide.editors.asciidoc.engine.startedEngine
import dev.sluide.editors.core.syntaxHighlighters
import dev.sluide.editors.intelligence.SourceSeverity
import dev.sluide.editors.preview.FakeFenceRenderer
import dev.sluide.editors.preview.FenceRenderer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FenceSession
import dev.sluide.editors.preview.FetchedImage
import dev.sluide.editors.preview.FigureAssets
import dev.sluide.editors.preview.text
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The HTML export with the real engine, a fake fetcher and the fake fence renderer for the diagram languages. */
class AsciidocHtmlExportTest {
    @TempDir
    lateinit var dir: Path

    private val engine by lazy { startedEngine() }

    private val highlighters = syntaxHighlighters()

    private val fetched = mutableListOf<URI>()

    private val fake = FakeFenceRenderer()

    /**
     * The fake renderer for the diagram languages; its sessions report a problem only when they drew a block (the
     * fake's own `drawAll` always does, which would hide in every other test).
     */
    private val diagrams =
        FenceRenderers(
            listOf(
                object : FenceRenderer by fake {
                    override val languages = setOf("plantuml", "mermaid")

                    override fun session(
                        rerender: () -> Unit,
                        runLater: (Runnable) -> Unit,
                    ): FenceSession {
                        val session = fake.session(rerender, runLater)
                        return object : FenceSession by session {
                            override fun drawAll(page: Element) =
                                if (session.blocks.isEmpty()) emptyList() else session.drawAll(page)
                        }
                    }
                },
            ),
        )

    private val outside by lazy { dir.resolve("outside").createDirectories() }

    private val root by lazy { dir.resolve("root").createDirectories() }

    private fun export(
        images: Map<String, FetchedImage> = emptyMap(),
        rootOf: (Path) -> Path = { root },
    ) = AsciidocHtmlExport(
        engine,
        { highlighters.forLanguage(it) },
        diagrams,
        rootOf,
        {
            fetched += it
            images[it.toString()]
        },
    )

    private fun page(
        text: String,
        export: AsciidocHtmlExport = export(),
        file: Path = root.resolve("notes.adoc"),
    ) = export.render(file, text)

    private fun styles(html: String) = Jsoup.parse(html).select("head style").map { it.data() }

    @Test
    fun `the page is named after the file and writing puts it into the target with the problems`() {
        val export = export()
        assertEquals("HTML", export.label)
        assertEquals(Path("/a/notes.html"), export.target(Path("/a/notes.adoc")))
        assertEquals(Path("/a/README.html"), export.target(Path("/a/README.asciidoc")))
        val target = root.resolve("out.html")

        val problems = export.write(root.resolve("notes.adoc"), "= Written\n\nimage::missing.png[]\n", target)

        assertEquals(listOf("Image not embedded: missing.png"), problems)
        assertTrue("Written" in target.readText())
    }

    @Test
    fun `the page has no script and loads nothing remote`() {
        val html = page("= T\n\ntext https://example.test/x\n\n[source,kotlin]\n----\nval a = 1\n----\n").html

        assertEquals(1, Jsoup.parse(html).select("#content p").size, "a page of the document")
        assertEquals(0, Jsoup.parse(html).select("script").size)
        assertFalse("<script" in html.lowercase())
        assertFalse(Regex("""(?i)@import|url\(\s*['"]?\s*(https?:|//)""").containsMatchIn(html))
    }

    @Test
    fun `the page looks as Asciidoctor renders it, and always light`() {
        val html = page("= T\n\nNOTE: a note\n").html

        val document = Jsoup.parse(html)
        assertTrue(styles(html).any { ".admonitionblock" in it }, "Asciidoctor's stylesheet")
        assertTrue(document.select("body").hasClass("always-light"))
        assertFalse(document.select("body").hasClass("dark"))
        assertEquals(1, document.select("#content .admonitionblock").size, document.body().html())
    }

    @Test
    fun `checklist items keep Asciidoctor's glyphs in the page`() {
        val document = Jsoup.parse(page("* [x] a\n* [ ] b\n").html)

        assertEquals(0, document.select("input").size)
        assertEquals(listOf("✓ a", "❏ b"), document.select("#content li p").map { it.text() })
    }

    @Test
    fun `the title is the document's, else the file name`() {
        assertEquals("The Doc", Jsoup.parse(page("= The Doc\n\ntext\n").html).title())
        assertEquals("notes.adoc", Jsoup.parse(page("just text\n").html).title())
    }

    @Test
    fun `local and remote images are embedded, the others keep their source and are listed`() {
        root.resolve("local.png").writeBytes(byteArrayOf(1, 2, 3))
        val remote = FetchedImage("image/png", byteArrayOf(4, 5))
        val export = export(mapOf("https://example.test/b.png" to remote))

        val page =
            page(
                "image::local.png[]\n\nimage::https://example.test/b.png[]\n\n" +
                    "image::file://server/share/x.png[]\n\nimage::missing.png[]\n",
                export,
            )

        val srcs = Jsoup.parse(page.html).select("img").map { it.attr("src") }
        assertEquals(
            listOf(
                "data:image/png;base64,AQID",
                "data:image/png;base64,BAU=",
                "file://server/share/x.png",
                "missing.png",
            ),
            srcs,
        )
        assertEquals(
            listOf("Image not embedded: file://server/share/x.png", "Image not embedded: missing.png"),
            page.problems,
        )
        // Fetching once per address, also a failed one, is embedRemoteImages' own (EmbedRemoteImagesTest).
        assertEquals(listOf("https://example.test/b.png"), fetched.map { it.toString() })
    }

    @Test
    fun `a diagram is drawn by its session and its problem is listed`() {
        val page = page("= T\n\n[plantuml]\n----\na -> b\n----\n")

        assertEquals(listOf("drawn a -> b"), Jsoup.parse(page.html).select("p.drawn").map { it.text() })
        assertEquals(listOf("fake problem"), page.problems)
        assertTrue(fake.sessions.single().closed, "the export's own session is closed")
    }

    @Test
    fun `a drawn diagram has its light drawing only, whichever renderer drew it`() {
        val shaped = AsciidocHtmlExport(engine, { null }, diagramShapes(), { root })

        val page = page("[mermaid]\n----\ngraph TD; A-->B\n----\n\n[plantuml]\n----\na -> b\n----\n", shaped)

        val document = Jsoup.parse(page.html)
        assertEquals(1, document.select(".diagram-light svg").size, "one Mermaid drawing")
        assertEquals(1, document.select("img.plantuml-light").size, "one PlantUML drawing")
        assertEquals(0, document.select(".diagram-dark, .plantuml-dark").size, document.body().html())
    }

    @Test
    fun `an export with an image and a diagram has nothing to maximize them with`() {
        root.resolve("local.png").writeBytes(byteArrayOf(1, 2, 3))
        val shaped = AsciidocHtmlExport(engine, { null }, diagramShapes(), { root })

        val html = page("image::local.png[]\n\n[mermaid]\n----\ngraph TD; A-->B\n----\n", shaped).html

        assertEquals(1, Jsoup.parse(html).select("img").size)
        assertEquals(1, Jsoup.parse(html).select(".diagram-light svg").size)
        // The icon's class and a name of the script's.
        for (mark in listOf("figure-maximize", "figuresChanged = function")) {
            assertTrue(mark in FigureAssets.SCRIPT.text(), mark)
            assertFalse(mark in html, mark)
        }
    }

    @Test
    fun `a source listing is highlighted`() {
        val html = page("[source,kotlin]\n----\nval a = 1\n----\n").html

        assertTrue(Jsoup.parse(html).select("pre.highlight code span").isNotEmpty(), html)
    }

    @Test
    fun `an include inside the root is resolved, one outside it is refused, by the root the function gives`() {
        root.resolve("shared.adoc").writeText("Shared text.\n")
        val file = root.resolve("sub").createDirectories().resolve("notes.adoc")
        val text = "include::../shared.adoc[]\n"

        val inside = page(text, export(), file)
        val refused = page(text, export { it.parent }, file)

        assertTrue("Shared text." in inside.html)
        assertEquals(emptyList(), inside.problems)
        assertFalse("Shared text." in refused.html)
        assertEquals(listOf("Line 1: Include outside the project: ../shared.adoc"), refused.problems)
    }

    @Test
    fun `the stylesheet of the document comes after the built-in ones, then the one beside the file`() {
        root.resolve("my.css").writeText("h1 { color: red }")
        root.resolve("notes.css").writeText("h2 { color: blue }")

        val html = page("= T\n:stylesheet: my.css\n\ntext\n").html

        val styles = styles(html)
        assertEquals(listOf("h1 { color: red }", "h2 { color: blue }"), styles.takeLast(2).map { it.trim() })
        assertTrue(".admonitionblock" in styles[styles.size - 3], "Asciidoctor's stylesheet comes first")
    }

    @Test
    fun `a stylesheet from stylesdir, from an include and one that is also beside the file`() {
        root
            .resolve("styles")
            .createDirectories()
            .resolve("x.css")
            .writeText("a { color: red }")
        root.resolve("attrs.adoc").writeText(":stylesheet: notes.css\n")
        root.resolve("notes.css").writeText("b { color: blue }")

        val inDir = styles(page("= T\n:stylesdir: styles\n:stylesheet: x.css\n\ntext\n").html)
        val twice = page("= T\ninclude::attrs.adoc[]\n\ntext\n")

        assertEquals(listOf("a { color: red }", "b { color: blue }"), inDir.takeLast(2).map { it.trim() })
        assertEquals(
            listOf("b { color: blue }"),
            styles(twice.html).map { it.trim() }.filter {
                it ==
                    "b { color: blue }"
            },
        )
        assertEquals(emptyList(), twice.problems)
    }

    @Test
    fun `a stylesheet that would end its style element is escaped`() {
        root.resolve("notes.css").writeText("a::before { content: '</STYLE><b>' }")

        val html = page("text\n").html

        assertTrue("<\\/STYLE><b>" in html)
        assertEquals(0, Jsoup.parse(html).select("body b").size)
    }

    @Test
    fun `a stylesheet that is missing, a folder or too big is listed`() {
        root.resolve("folder.css").createDirectories()
        root.resolve("big.css").writeBytes(ByteArray((5 shl 20) + 1) { 'a'.code.toByte() })
        root.resolve("limit.css").writeBytes(ByteArray(5 shl 20) { 'a'.code.toByte() })

        for (name in listOf("nope.css", "folder.css", "big.css")) {
            assertEquals(
                listOf("Stylesheet not inlined: $name"),
                page("= T\n:stylesheet: $name\n\ntext\n").problems,
                name,
            )
        }
        assertEquals(emptyList(), page("= T\n:stylesheet: limit.css\n\ntext\n").problems, "5 MiB are allowed")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "../outside/secret.css",
            "../../etc/passwd",
            "https://example.test/x.css",
            "//example.test/x.css",
            "a\u0000b.css",
        ],
    )
    fun `a stylesheet outside the root, a URL or an impossible path is not read`(named: String) {
        outside.resolve("secret.css").writeText("SECRET")

        val page = page("= T\n:stylesheet: $named\n\ntext\n")

        assertFalse("SECRET" in page.html)
        assertEquals(listOf("Stylesheet not inlined: $named"), page.problems)
        assertEquals(emptyList(), fetched)
    }

    @Test
    fun `an absolute path and a link out of the root are not read`() {
        assumeFalse(System.getProperty("os.name").startsWith("Windows"), "symbolic links need rights on Windows")
        val secret = outside.resolve("secret.css").also { it.writeText("SECRET") }
        Files.createSymbolicLink(root.resolve("link.css"), secret)

        for (named in listOf(secret.toString(), "link.css")) {
            val page = page("= T\n:stylesheet: $named\n\ntext\n")
            assertFalse("SECRET" in page.html, named)
            assertEquals(listOf("Stylesheet not inlined: $named"), page.problems, named)
        }
    }

    @Test
    fun `an absolute path inside the root is read`() {
        root.resolve("abs.css").writeText("p { color: red }")

        val html = page("= T\n:stylesheet: ${root.resolve("abs.css")}\n\ntext\n").html

        assertEquals("p { color: red }", styles(html).last().trim())
    }

    @Test
    fun `an empty stylesheet attribute means the default, and without stylesdir the document's folder is used`() {
        root.resolve("my.css").writeText("p { color: red }")

        assertEquals(emptyList(), page("= T\n:stylesheet:\n\ntext\n").problems)
        val unset = page("= T\n:stylesheet: my.css\n:stylesdir!:\n\ntext\n")

        assertEquals(emptyList(), unset.problems)
        assertEquals("p { color: red }", styles(unset.html).last().trim())
    }

    @Test
    fun `a missing root refuses the stylesheet, the one beside the file needs no root`() {
        val file = root.resolve("notes.adoc")
        root.resolve("my.css").writeText("p { color: red }")
        root.resolve("notes.css").writeText("b { color: blue }")
        val gone = export { dir.resolve("no such root") }

        val page = page("= T\n:stylesheet: my.css\n\ntext\n", gone, file)

        assertEquals(listOf("Stylesheet not inlined: my.css"), page.problems)
        assertEquals("b { color: blue }", styles(page.html).last().trim())
    }

    @Test
    fun `the stylesheet beside the file is read when it is outside the root, and listed when too big`() {
        val file = outside.resolve("notes.adoc")
        outside.resolve("notes.css").writeText("b { color: blue }")

        assertEquals("b { color: blue }", styles(page("text\n", export(), file).html).last().trim())

        outside.resolve("notes.css").writeBytes(ByteArray((5 shl 20) + 1) { 'a'.code.toByte() })
        assertEquals(listOf("Stylesheet not inlined: notes.css"), page("text\n", export(), file).problems)
    }

    @Test
    fun `Asciidoctor's warnings are listed with their 1-based line, or alone`() {
        val warned = page("= T\n\nText with {nope}.\n")
        assertEquals(listOf("Line 3: skipping reference to missing attribute: nope"), warned.problems)

        val fake = FakeAsciidocConversions()
        fake.becomeReady()
        fake.answer = { _, _, _ ->
            FakeAsciidocConversions.result(
                "<p>x</p>",
                problems =
                    listOf(
                        AsciidocProblem(null, SourceSeverity.WARNING, "no line"),
                        AsciidocProblem(0, SourceSeverity.ERROR, "first line"),
                    ),
            )
        }
        val problems =
            AsciidocHtmlExport(
                fake,
                { null },
                diagrams,
                { root },
            ).render(root.resolve("a.adoc"), "x").problems
        assertEquals(listOf("no line", "Line 1: first line"), problems)
    }

    @Test
    fun `an engine that cannot start fails the export`() {
        val fake = FakeAsciidocConversions()
        fake.failStart(IllegalStateException("boom"))

        val failure =
            assertFailsWith<IOException> {
                AsciidocHtmlExport(fake, { null }, diagrams, { root }).render(root.resolve("a.adoc"), "x")
            }

        assertEquals("Asciidoctor could not start", failure.message)
    }

    @Test
    fun `an interrupted export says so, a failed start keeps its own message`() {
        val fake = FakeAsciidocConversions()
        fake.failStart(IllegalStateException("boom"))
        Thread.currentThread().interrupt()
        val failure =
            try {
                assertFailsWith<IOException> {
                    AsciidocHtmlExport(fake, { null }, diagrams, { root }).render(root.resolve("a.adoc"), "x")
                }
            } finally {
                // The export leaves the flag as it found it; the test clears it for the next one.
                Thread.interrupted()
            }

        assertEquals("Export interrupted", failure.message)
    }

    @Test
    fun `a title with markup stays text and brings no script`() {
        val html = page("= A </title><script>x()</script>\n\ntext\n").html

        val document = Jsoup.parse(html)
        assertEquals("A </title><script>x()</script>", document.title())
        assertEquals(0, document.select("script").size)
    }

    @Test
    fun `a stylesheet folder out of the root is refused like the stylesheet`() {
        outside.resolve("secret.css").writeText("SECRET")

        val page = page("= T\n:stylesdir: ../outside\n:stylesheet: secret.css\n\ntext\n")

        assertFalse("SECRET" in page.html)
        assertEquals(listOf("Stylesheet not inlined: secret.css"), page.problems)
    }

    @Test
    fun `the remote parts of the extra stylesheets are removed`() {
        root
            .resolve(
                "my.css",
            ).writeText("@import url(https://example.test/a.css);\np { background: url(https://example.test/y.png) }")
        root.resolve("notes.css").writeText("@import 'https://example.test/b.css'; b { color: blue }")

        val html = page("= T\n:stylesheet: my.css\n\ntext\n").html

        assertFalse("example.test" in html)
        assertTrue("b { color: blue }" in html)
    }

    @Test
    fun `a named pipe as stylesheet is refused, not waited for`() {
        val fifo = root.resolve("pipe.css")
        assumeTrue(runCatching { ProcessBuilder("mkfifo", fifo.toString()).start().waitFor() == 0 }.getOrDefault(false))

        val page =
            assertTimeoutPreemptively<ExportedPage>(
                Duration.ofSeconds(5),
            ) { page("= T\n:stylesheet: pipe.css\n\ntext\n") }

        assertEquals(listOf("Stylesheet not inlined: pipe.css"), page.problems)
    }

    @Test
    fun `a path out of the root is refused before any real path lookup`() {
        outside.resolve("secret.css").writeText("SECRET")
        root.resolve("inside.css").writeText("p { color: red }")
        val file = root.resolve("notes.adoc")
        val looked = mutableListOf<Path>()
        val lookup = { path: Path ->
            looked.add(path)
            ConversionContext.realPathOrNull(path)
        }

        for (named in listOf("../outside/secret.css", outside.resolve("secret.css").toString(), "//host/share/x.css")) {
            val styles =
                exportStyles(
                    file,
                    FakeAsciidocConversions.result("", stylesheet = named, stylesdir = "."),
                    root,
                    lookup,
                )
            assertEquals(listOf("Stylesheet not inlined: $named"), styles.problems, named)
        }
        assertEquals(emptyList(), looked, "nothing outside the root was looked up")

        val inside =
            exportStyles(
                file,
                FakeAsciidocConversions.result("", stylesheet = "inside.css", stylesdir = "."),
                root,
                lookup,
            )
        assertEquals(1, inside.styles.size)
        assertEquals(listOf(root.resolve("inside.css").toRealPath()), looked.map { it.toRealPath() })
    }

    @Test
    fun `a root given as a link to the folder accepts a stylesheet named under either spelling`() {
        assumeFalse(System.getProperty("os.name").startsWith("Windows"), "symbolic links need rights on Windows")
        val link = Files.createSymbolicLink(dir.resolve("rootlink"), root)
        root.resolve("my.css").writeText("p { color: red }")
        val file = link.resolve("notes.adoc")
        val viaLink = export { link }

        val relative = page("= T\n:stylesheet: my.css\n\ntext\n", viaLink, file)
        val real = page("= T\n:stylesheet: ${root.toRealPath().resolve("my.css")}\n\ntext\n", viaLink, file)

        assertEquals("p { color: red }", styles(relative.html).last().trim())
        assertEquals("p { color: red }", styles(real.html).last().trim())
        assertEquals(emptyList(), relative.problems + real.problems)
    }
}
