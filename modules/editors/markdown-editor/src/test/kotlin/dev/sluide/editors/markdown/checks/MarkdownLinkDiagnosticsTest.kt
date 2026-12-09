package dev.sluide.editors.markdown.checks

import dev.sluide.editors.intelligence.SourceSeverity
import dev.sluide.editors.markdown.editing.MarkdownLinkSyntax
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The broken-link warnings of [MarkdownLinkDiagnostics] for files (anchors are `MarkdownAnchorDiagnosticsTest`'s). */
class MarkdownLinkDiagnosticsTest {
    @TempDir
    lateinit var root: Path

    private val folder get() = root.resolve("docs").createDirectories()

    private fun source(project: Path? = root) = MarkdownLinkDiagnostics({ project })

    /** What the source reports for [text] in `docs/doc.md`, as `message @ underlined text`. */
    private fun report(
        text: String,
        project: Path? = root,
    ): List<String> =
        source(project).analyze(folder.resolve("doc.md"), text) { false }.map {
            assertEquals(SourceSeverity.WARNING, it.severity)
            "${it.message} @ ${text.substring(it.start, it.end)}"
        }

    @Test
    fun `a link to a missing file is a warning on its destination`() {
        assertEquals(listOf("Link target not found: missing.md @ missing.md"), report("See [it](missing.md) now."))
    }

    @Test
    fun `a link to an existing file or folder is fine`() {
        folder.resolve("there.md").createFile()
        folder.resolve("sub").createDirectories()
        assertEquals(emptyList(), report("[a](there.md) [b](sub) [c](sub/) [d](./there.md) [e](sub/../there.md)"))
    }

    @Test
    fun `an image to a missing file says Image not found`() {
        assertEquals(listOf("Image not found: img/a.png @ img/a.png"), report("![alt](img/a.png)"))
    }

    @Test
    fun `a path with a slash at the front is the project root, the folder when no project is open`() {
        root.resolve("top.md").createFile()
        folder.resolve("only-here.md").createFile()
        assertEquals(emptyList(), report("[a](/top.md)"))
        assertEquals(listOf("Link target not found: /only-here.md @ /only-here.md"), report("[a](/only-here.md)"))
        assertEquals(emptyList(), report("[a](/only-here.md)", project = null))
    }

    @Test
    fun `a file URI is checked as an absolute file`() {
        val present = root.resolve("abs.md").createFile()
        assertEquals(emptyList(), report("[a](file://$present) [b](file:$present)"))
        assertEquals(
            listOf("Link target not found: file:///nowhere/x.md @ file:///nowhere/x.md"),
            report("[a](file:///nowhere/x.md)"),
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "[a](http://example.com/x.md)", "[a](HTTPS://example.com)", "[a](mailto:me@example.com)",
            "[a](ftp://host/x)", "[a](tel:+123)", "[a](custom+app.x-y:thing)", "[a](//cdn.example.com/x.js)",
            "![a](http://example.com/a.png)", "[a]()", "[a](<>)", "<https://example.com/x>", "https://example.com/x.md",
            "<me@example.com>",
        ],
    )
    fun `remote links, other schemes and empty destinations are not checked`(text: String) {
        assertEquals(emptyList(), report(text))
    }

    @Test
    fun `a query is stripped before the file is looked up`() {
        folder.resolve("there.md").createFile()
        assertEquals(emptyList(), report("[a](there.md?raw=1)"))
        assertEquals(listOf("Link target not found: gone.md @ gone.md?raw=1"), report("[a](gone.md?raw=1)"))
    }

    @Test
    fun `the angle form takes the path literally, with its spaces, and underlines what is inside`() {
        folder.resolve("my file.md").createFile()
        assertEquals(emptyList(), report("[a](<my file.md>)"))
        assertEquals(listOf("Link target not found: my  file.md @ my  file.md"), report("[a](<my  file.md>)"))
    }

    @Test
    fun `escapes are decoded like the preview does`() {
        folder.resolve("my file.md").createFile()
        folder.resolve("100%20.md").createFile()
        assertEquals(emptyList(), report("[a](my%20file.md)"))
        assertEquals(emptyList(), report("[a](<my%20file.md>)"))
        assertEquals(
            listOf("Link target not found: 100%20.md @ 100%20.md"),
            report("[a](100%20.md)"),
            "the preview opens `100 .md`, which does not exist",
        )
    }

    @Test
    fun `a lone percent sign is a broken link, as the preview cannot open it`() {
        folder.resolve("100%.md").createFile()
        assertEquals(listOf("Link cannot be resolved: 100%.md @ 100%.md"), report("[a](100%.md)"))
        assertEquals(listOf("Image cannot be resolved: 100%.png @ 100%.png"), report("![a](100%.png)"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "a#b.md", "100%.md", "q?.md", "my file.md", "a%23b.md",
            "a[1].png", "x{y}.md", "a^b.md", "a|b.md", "a<b>.md", "a:b.md",
        ],
    )
    fun `the links the editor writes for a file are not warned about`(name: String) {
        assumeFalse(
            System.getProperty("os.name").startsWith("Windows") && name.any { it in "?|<>:" },
            "Windows has none of ? | < > : in names",
        )
        val file = folder.resolve(name).createFile()
        assertEquals(emptyList(), report(MarkdownLinkSyntax.fileLink(name, file, folder)))
        assertEquals(
            emptyList(),
            report(MarkdownLinkSyntax.image(name.substringBeforeLast('.'), file, folder, block = false)),
        )
    }

    @Test
    fun `a same-page fragment is decoded like the preview does, a broken escape is taken as written`() {
        assertEquals(emptyList(), report("# café\n\n[a](#caf%C3%A9)"))
        assertEquals(listOf("No heading #caf%E9 in this file @ #caf%E9"), report("# café\n\n[a](#caf%E9)"))
    }

    @Test
    fun `a title after the destination is not part of it`() {
        assertEquals(listOf("Link target not found: gone.md @ gone.md"), report("[a](gone.md \"the title\")"))
        assertEquals(listOf("Link target not found: gone.md @ gone.md"), report("[a](  gone.md\n  'title')"))
    }

    @Test
    fun `parentheses and escapes in the destination are found at their place in the source`() {
        assertEquals(listOf("Link target not found: a(b).md @ a(b).md"), report("[x](a(b).md)"))
        assertEquals(listOf("Link target not found: a(b.md @ a\\(b.md"), report("[x](a\\(b.md)"))
    }

    @Test
    fun `the label may hold markup, brackets and a nested image`() {
        assertEquals(
            listOf("Image not found: b.png @ b.png", "Link target not found: a.md @ a.md"),
            report("[**bold** `code` [x] ![inner](b.png)](a.md)"),
        )
        assertEquals(listOf("Link target not found: a.md @ a.md"), report("[](a.md)"))
    }

    @Test
    fun `links in fenced and indented code, code spans and HTML are no links`() {
        val text =
            """
            ```
            [a](fenced.md)
            ```

                [b](indented.md)

            `[c](span.md)` <a href="html.md">[d](inline-html.md)</a>

            <div>
            [e](block-html.md)
            </div>
            """.trimIndent()
        assertEquals(listOf("Link target not found: inline-html.md @ inline-html.md"), report(text))
    }

    @Test
    fun `a link in front matter is none`() {
        assertEquals(emptyList(), report("---\nlink: [a](x.md)\n---\n"))
    }

    @Test
    fun `a link reference definition is checked, a reference to it is not`() {
        val text = "See [one][ref] and [ref].\n\n[ref]: missing.md \"T\"\n[img]: <gone.png>\n"
        assertEquals(
            listOf("Link target not found: missing.md @ missing.md", "Link target not found: gone.png @ gone.png"),
            report(text),
        )
        assertEquals(emptyList(), report("[ref]: https://example.com/x\n[o]: #top"))
    }

    @Test
    fun `a definition with its destination on the next line and an escaped bracket in its label`() {
        assertEquals(listOf("Link target not found: gone.md @ gone.md"), report("[a\\]b]:\n   gone.md\n"))
    }

    @Test
    fun `every link of a paragraph is checked at its own place, also across lines and with multibyte text`() {
        val text = "äö [a](one.md)\nmore [b](\n  two.md\n) 😀 ![c](three.png)"
        assertEquals(
            listOf(
                "Link target not found: one.md @ one.md",
                "Link target not found: two.md @ two.md",
                "Image not found: three.png @ three.png",
            ),
            report(text),
        )
    }

    @Test
    fun `a destination on the next line is found with or without indent`() {
        assertEquals(listOf("Link target not found: one.md @ one.md"), report("[a](\none.md)"))
        assertEquals(listOf("Link target not found: two.md @ two.md"), report("[a](\n\ttwo.md)"))
        assertEquals(listOf("Link target not found: three.md @ three.md"), report("> [a](\n> three.md)"))
    }

    @Test
    fun `links in tables, lists and quotes are checked`() {
        val text = "| a |\n|---|\n| [x](t.md) |\n\n- [y](l.md)\n\n> [z](q.md)\n"
        assertEquals(3, report(text).size)
    }

    @Test
    fun `the code names the check`() {
        val found = source().analyze(folder.resolve("doc.md"), "[a](x.md)") { false }.single()
        assertEquals("broken-link", found.code)
    }

    @Test
    fun `a path the file system refuses does not fail the check`() {
        // The parser decodes &#xD800; to a lone surrogate, which no file system can name in any locale (Path.of throws).
        assertEquals(listOf("Link target not found: ok.md @ ok.md"), report("[a](x&#xD800;y.md) [b](ok.md)"))
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    fun `a hostile line of one mebibyte and ten thousand links are analysed in bounded time`() {
        val longLine = "[" + "a".repeat(1 shl 20) + "](gone.md)"
        assertEquals(1, report(longLine).size)
        val many = (0 until 10_000).joinToString("\n\n") { "[l$it](gone${it % 50}.md)" }
        assertEquals(10_000, report(many).size)
        val unclosed = "[".repeat(1 shl 18) + "](x" + "(".repeat(1 shl 18)
        assertTrue(report(unclosed).size <= 1)
        report(">".repeat(50_000) + " [a](gone.md)")
    }

    @Test
    fun `it stops once cancelled`() {
        val many = (0 until 1000).joinToString("\n\n") { "[l](gone.md)" }
        val found = source().analyze(folder.resolve("doc.md"), many) { true }
        assertEquals(emptyList(), found)
        var asked = 0
        source().analyze(folder.resolve("doc.md"), many) { ++asked > 0 }
        assertEquals(1, asked, "the walk ends at the first cancelled answer")
    }

    @Test
    fun `an autolink is not checked, whatever stands before it`() {
        assertEquals(emptyList(), report("](x) file:///nowhere/x.md"))
        assertEquals(emptyList(), report("<file:///nowhere/x.md> <https://example.com/gone.md>"))
    }

    @Test
    fun `known limit - a link after an escaped pipe in a table cell is not checked`() {
        // commonmark-java 0.30 puts the source spans of inlines in a table cell one character early after each \|, so
        // the destination is not found where it is written. Pinned, not worked around: with the spans right this would
        // report gone.md.
        assertEquals(emptyList(), report("| h |\n|---|\n| a\\|[x](gone.md) |"))
        assertEquals(1, report("| h |\n|---|\n| [x](gone.md) |").size, "without the pipe it is checked")
    }

    @Test
    fun `a reference image and a reference link are no inline destinations`() {
        assertEquals(emptyList(), report("![a][ref] [b][ref] [c]\n\n[ref]: https://example.com/x"))
    }

    @Test
    fun `a link to the file itself needs no file on disk, a file without a folder is no finding`() {
        assertEquals(emptyList(), report("# Self\n[a](doc.md#self) [b](doc.md)"))
        assertEquals(emptyList(), source().analyze(Path.of("/"), "[a](x.md)") { false })
    }

    @Test
    fun `an anchor decoded from an entity is underlined with its whole destination`() {
        folder.resolve("other.md").createFile()
        // The parser decodes &num; to #, so no # is written in the destination: the title's # is not taken for it.
        assertEquals(
            listOf("No heading #gone in other.md @ other.md&num;gone"),
            report("[a](other.md&num;gone \"t #x\")"),
        )
    }

    @Test
    fun `each file is asked once however often it is linked`() {
        val asked = mutableListOf<Path>()
        val record = { path: Path -> asked.add(path) && false }
        val counting =
            MarkdownLinkDiagnostics({ root }, exists = record)
        val text = (0 until 100).joinToString("\n\n") { "[l](same.md) ![i](same.md)" }
        counting.analyze(folder.resolve("doc.md"), text) { false }
        assertEquals(listOf(folder.resolve("same.md")), asked)
    }
}
