package dev.sluide.ide.editors

import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.TextDiff
import dev.sluide.editors.html.HtmlFileViewer
import dev.sluide.editors.image.ImageFileViewer
import dev.sluide.editors.image.SvgFileViewer
import dev.sluide.editors.jsonyaml.json.JsonFileViewer
import dev.sluide.editors.notebook.NotebookFileViewer
import dev.sluide.editors.xml.XmlFileViewer
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Which files the preview and image viewers open, and how [FileViewers] picks them by file and by name. */
class ViewerSelectionTest {
    @TempDir
    lateinit var dir: Path

    private val fallback = DefaultTextFileViewer()

    /** Names that the viewers under test must leave to others. */
    private val others =
        listOf("notes.txt", "README", "py", "README.md", "index.html", "icon.svg", "yarn.lock", "main.bicep")

    private fun file(name: String) = dir.resolve(name).apply { writeText("x = 1\n") }

    @Test
    fun `the JSON viewer opens its text files by extension and Pipfile lock by name`() {
        val json = JsonFileViewer()
        val own =
            listOf(
                "package.json",
                "tsconfig.jsonc",
                "Pipfile.lock",
                "pipfile.LOCK",
                "a.geojson",
                "terraform.tfstate",
                ".babelrc",
                ".jshintrc",
            )
        val all = own + others

        assertEquals(
            own,
            all.filter { json.canOpen(file(it)) },
        )
        assertFalse(json.canOpen(dir.resolve("missing.json")))
        assertFalse(json.canOpen(dir.resolve("binary.json").apply { writeBytes(byteArrayOf(0x61, 0x00, 0x62)) }))
        assertFalse(json.canOpen(dir.resolve("Pipfile.lock-binary").apply { writeBytes(byteArrayOf(0x61, 0)) }))
    }

    @Test
    fun `the XML viewer opens its text files by extension, and svg html and notebooks stay with theirs`() {
        val xml = XmlFileViewer()
        val own =
            listOf("pom.xml", "schema.xsd", "style.xsl", "transform.xslt", "view.fxml", "app.iml", "BUILD.XML") +
                listOf("Info.plist", "a.csproj", "a.fsproj", "a.vbproj", "b.props", "b.targets", "w.xaml", "s.resx") +
                listOf("a.nuspec", "s.wsdl")

        assertEquals(own, (own + others).filter { xml.canOpen(file(it)) })
        assertFalse(xml.canOpen(dir.resolve("missing.xml")))
        assertFalse(xml.canOpen(dir.resolve("binary.xml").apply { writeBytes(byteArrayOf(0x61, 0x00, 0x62)) }))

        val svg = SvgFileViewer()
        val html = HtmlFileViewer()
        val notebook = NotebookFileViewer(AllHighlighters.registry, TestFences.rendering())
        val viewers = FileViewers(listOf(fallback, xml, svg, html, notebook), fallback)
        assertSame(xml, viewers.viewerFor(file("pom.xml")))
        assertSame(svg, viewers.viewerFor(file("icon.svg")))
        assertSame(html, viewers.viewerFor(file("index.html")))
        assertSame(notebook, viewers.viewerFor(file("analysis.ipynb")))
    }

    @Test
    fun `config files open as XML only when their text starts with a tag`() {
        val xml = XmlFileViewer()

        fun config(
            name: String,
            text: String,
        ) = dir.resolve(name).apply { writeText(text) }

        assertTrue(xml.canOpen(config("web.config", "<?xml version=\"1.0\"?>\n<configuration/>\n")))
        assertTrue(xml.canOpen(config("App.config", "<configuration>\n</configuration>\n")))
        assertTrue(xml.canOpen(config("bom.config", "\uFEFF  \n<configuration/>\n")))
        assertFalse(xml.canOpen(config("app.config", "key=value\n")))
        assertFalse(xml.canOpen(config("empty.config", "")))
        assertFalse(xml.canOpen(dir.resolve("binary.config").apply { writeBytes(byteArrayOf(0x3c, 0x00, 0x62)) }))
        assertFalse("config" in xml.fileExtensions, "name-only matching, as for diffs, cannot look at the text")
    }

    @Test
    fun `Pipfile lock goes to the JSON viewer, which shows diffs, by file and by name`() {
        val json = JsonFileViewer()
        val viewers = FileViewers(listOf(json), fallback)

        assertSame(json, viewers.viewerFor(file("Pipfile.lock")))
        // What FileViewers picks the viewer by when it has only the name.
        assertEquals(setOf("Pipfile.lock"), json.fileNames)
        assertEquals(setOf("json", "jsonc", "geojson", "tfstate", "babelrc", "jshintrc"), json.fileExtensions)
        assertTrue(viewers.showsDiffs(json))
    }

    @Test
    fun `among all viewers, lock files open in the viewer of their format`() {
        for (viewers in allViewersInEitherOrder()) {
            assertTrue(viewers.viewerFor(file("Pipfile.lock")) is JsonFileViewer, "Pipfile.lock is JSON")
            assertEquals("TomlFileViewer", viewerNameFor(viewers, file("uv.lock")))
            assertTrue(viewers.viewerFor(file("yarn.lock")) is DefaultTextFileViewer)
        }
    }

    @Test
    fun `among all viewers, only text, Markdown, AsciiDoc, JSON and YAML show content, whatever the order`() {
        val expected =
            mapOf(
                "notes.md" to "MarkdownFileViewer",
                "notes.adoc" to "AsciidocFileViewer",
                "notes.asciidoc" to "AsciidocFileViewer",
                "notes.json" to "JsonFileViewer",
                "notes.yml" to "YamlFileViewer",
                "notes.yaml" to "YamlFileViewer",
                "notes.txt" to "DefaultTextFileViewer",
                // These read the shown path themselves, or have no source to edit.
                "page.html" to null,
                "chart.mmd" to null,
                "data.csv" to null,
                "icon.svg" to null,
                "cert.pem" to null,
                "pom.xml" to null,
                "main.bicep" to null,
                "photo.png" to null,
            )

        for (viewers in allViewersInEitherOrder()) {
            for ((name, viewer) in expected) {
                assertEquals(viewer, viewers.contentViewerFor(name)?.let { it::class.simpleName }, name)
            }
        }
    }

    @Test
    fun `names like Dockerfile dot something open by their extension if a viewer takes it`() {
        // Dockerfile.dev itself is the docker module's (DockerfileBuildViewerTest, SpringWiringTest).
        val expected =
            mapOf(
                "Dockerfile.md" to "MarkdownFileViewer",
                "Caddyfile.json" to "JsonFileViewer",
                "Caddyfile.dev" to "CaddyfileFileViewer",
                "Dockerfile.dockerignore" to "IgnoreFileViewer",
                "Dockerfile.dev.dockerignore" to "IgnoreFileViewer",
            )

        for (viewers in allViewersInEitherOrder()) {
            for ((name, viewer) in expected) {
                assertEquals(viewer, viewerNameFor(viewers, dir.resolve(name).apply { writeText("x\n") }), name)
            }
        }
    }

    @Test
    fun `the image viewer opens images but SVG by extension, and has no diff of given texts`() {
        val image = ImageFileViewer()
        val viewers = FileViewers(listOf(image), fallback)

        assertEquals(setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "ico"), image.fileExtensions)
        assertNull(viewers.openDiff(dir.resolve("logo.png"), "", TextDiff("", emptyList())))
    }
}
