package dev.sluide.editors.markdown.editing.links

import dev.sluide.editors.intelligence.SourceCompletion
import dev.sluide.editors.markdown.editing.RecordingEditor
import dev.sluide.editors.markdown.editing.parseMarked
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executor
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LinkCompletionTest {
    @TempDir
    lateinit var root: Path

    private fun file(
        relative: String,
        content: String = "x",
    ): Path {
        val path = root.resolve(relative)
        Files.createDirectories(path.parent)
        return Files.writeString(path, content)
    }

    private fun context(
        path: String,
        bracketed: Boolean = false,
    ) = LinkContext(path, null, bracketed, 0)

    private fun labels(items: List<SourceCompletion>) = items.map { it.label }

    @Test
    fun `a folder lists folders first with a slash, then files, each sorted, hidden ones left out`() {
        file("docs/b.md")
        file("docs/A.md")
        file("docs/zeta/x.md")
        file("docs/alpha/x.md")
        file("docs/.secret")
        file("docs/.git/config")
        val items = pathCompletions(context(""), root.resolve("docs"), root)
        assertEquals(listOf("alpha/", "zeta/", "A.md", "b.md"), labels(items))
        assertEquals(listOf("alpha/", "zeta/", "A.md", "b.md"), items.map { it.insertText })
        assertEquals(listOf("Folder", "Folder", null, null), items.map { it.detail })
    }

    @Test
    fun `the typed folder is relative to the Markdown folder, a leading slash is the project root`() {
        file("docs/img/a.png")
        file("top/t.md")
        assertEquals(listOf("a.png"), labels(pathCompletions(context("img/a"), root.resolve("docs"), root)))
        assertEquals(listOf("t.md"), labels(pathCompletions(context("/top/"), root.resolve("docs"), root)))
        assertEquals(listOf("t.md"), labels(pathCompletions(context("../top/"), root.resolve("docs"), root)))
        assertEquals(listOf("docs/", "top/"), labels(pathCompletions(context("/"), root.resolve("docs"), root)))
    }

    @Test
    fun `items start with the fixed part of the typed name, the part before its last word`() {
        file("my-notes.md")
        file("my-other.md")
        file("Readme.md")
        file("zzz.md")
        assertEquals(listOf("my-notes.md", "my-other.md"), labels(pathCompletions(context("my-"), root, root)))
        assertEquals(listOf("my-notes.md", "my-other.md"), labels(pathCompletions(context("my-no"), root, root)))
        // a typed name that is only word characters has no fixed part: the popup filters by it
        assertEquals(4, pathCompletions(context("rea"), root, root).size)
    }

    @Test
    fun `a missing folder or a file as folder gives no items`() {
        file("a.md")
        assertEquals(emptyList(), pathCompletions(context("nope/"), root, root))
        assertEquals(emptyList(), pathCompletions(context("a.md/"), root, root))
    }

    @Test
    fun `at most 500 entries are listed`() {
        repeat(520) { Files.createFile(root.resolve("f%03d.md".format(it))) }
        val items = pathCompletions(context(""), root, root)
        assertEquals(500, items.size)
        assertEquals("f000.md", items.first().label)
    }

    @Test
    fun `names with whitespace or parentheses are offered only inside angle brackets, escaped like a destination`() {
        file("plain.md")
        file("my notes.md")
        file("a(1).md")
        file("lt<gt>.md")
        file("back\\slash.md")
        assertEquals(
            listOf("back\\slash.md", "lt<gt>.md", "plain.md"),
            labels(pathCompletions(context(""), root, root)),
            "encoded names are safe in a plain destination",
        )
        assertEquals("back%5Cslash.md", pathCompletions(context(""), root, root).first().insertText)
        val bracketed =
            pathCompletions(
                context("", bracketed = true),
                root,
                root,
            ).associate { it.label to it.insertText }
        assertEquals("my notes.md", bracketed["my notes.md"])
        assertEquals("a(1).md", bracketed["a(1).md"])
        assertEquals("lt%3Cgt%3E.md", bracketed["lt<gt>.md"])
    }

    @Test
    fun `a name with a colon in its first segment is offered with a dot-slash in front, so that it is no scheme`() {
        assumeTrue(!System.getProperty("os.name").startsWith("Windows"), "Windows has no : in names")
        file("a:b.md")
        assertEquals("./a:b.md", pathCompletions(context(""), root, root).single().insertText)
    }

    @Test
    fun `a name with a line break is never offered`() {
        file("a\nb.md")
        assertEquals(emptyList(), pathCompletions(context("", bracketed = true), root, root))
    }

    private val sample = "# Intro\n\n## Setup\n\n## Setup\n\ntext\n\n### `Code` and **bold**\n"

    @Test
    fun `anchors are the headings' ids with their level and text`() {
        val anchors = headingAnchors(sample)
        assertEquals(listOf("intro", "setup", "setup-1", "code-and-bold"), anchors.map { it.id })
        val items = anchorCompletions(anchors, "")
        assertEquals(listOf("intro", "setup", "setup-1", "code-and-bold"), labels(items))
        assertEquals("H2 Setup", items[1].detail)
        assertEquals("H3 Code and bold", items[3].detail)
    }

    @Test
    fun `anchors filter by the fixed part of the typed fragment`() {
        val anchors = headingAnchors("# My Topic\n\n# My Other\n\n# Zed\n")
        assertEquals(listOf("my-topic", "my-other"), labels(anchorCompletions(anchors, "my-")))
        assertEquals(listOf("my-topic", "my-other"), labels(anchorCompletions(anchors, "my-t")))
        assertEquals(3, anchorCompletions(anchors, "ZE").size)
    }

    @Test
    fun `the anchors of a file need a Markdown file of at most 1 MiB`() {
        assertEquals(listOf("a"), anchorsOfFile(file("a.md", "# A\n")).map { it.id })
        assertEquals(listOf("a"), anchorsOfFile(file("b.MARKDOWN", "# A\n")).map { it.id })
        assertEquals(listOf("a"), anchorsOfFile(file("c.mdx", "# A\n")).map { it.id })
        assertEquals(emptyList(), anchorsOfFile(file("d.txt", "# A\n")))
        assertEquals(emptyList(), anchorsOfFile(root.resolve("missing.md")))
        assertEquals(emptyList(), anchorsOfFile(root.resolve("dir.md").also(Files::createDirectory)))
        val big = "# A\n" + "x".repeat(1024 * 1024)
        assertEquals(emptyList(), anchorsOfFile(file("big.md", big)))
        val exact = "# A\n" + "x".repeat(1024 * 1024 - 4)
        assertEquals(listOf("a"), anchorsOfFile(file("exact.md", exact)).map { it.id })
    }

    private val now = Executor { it.run() }

    private fun source(project: Path? = root) = MarkdownLinkCompletionSource({ project }, now)

    private fun ask(
        marked: String,
        markdownFile: Path = root.resolve("README.md"),
    ): dev.sluide.editors.intelligence.SourceCompletions? {
        val (text, selection) = parseMarked(marked)
        val editor = RecordingEditor(markdownFile)
        editor.text = text
        editor.selection = selection
        return source().complete(editor, selection.start)?.get()
    }

    @Test
    fun `the source completes paths next to the Markdown file`() {
        file("img/a.png")
        file("notes.md")
        val answer = assertNotNull(ask("see [x](‸"))
        assertEquals(listOf("img/", "notes.md"), labels(answer.items))
        assertEquals(8, answer.anchor)
    }

    @Test
    fun `the source completes the headings of this document from the editor's text, not the file`() {
        file("README.md", "# Old\n")
        val answer = assertNotNull(ask("# New one\n\n[x](#‸"))
        assertEquals(listOf("new-one"), labels(answer.items))
        assertEquals(16, answer.anchor)
    }

    @Test
    fun `the source completes the headings of another file`() {
        file("other.md", "# First\n\n# Second\n")
        val answer = assertNotNull(ask("[x](other.md#‸"))
        assertEquals(listOf("first", "second"), labels(answer.items))
        assertEquals(emptyList(), assertNotNull(ask("[x](nope.md#‸")).items)
        assertEquals(emptyList(), assertNotNull(ask("[x](other.txt#‸")).items)
        assertEquals(listOf("first", "second"), labels(assertNotNull(ask("[x](/other.md#f‸")).items))
    }

    @Test
    fun `the source answers nothing outside a link destination`() {
        assertNull(ask("plain text ‸"))
        assertNull(ask("```\n[x](‸\n```"))
    }

    @Test
    fun `the source is triggered by the opening parenthesis, the slash and the hash`() {
        assertEquals(listOf("(", "/", "#"), source().triggerCharacters)
    }

    @Test
    fun `without a project the Markdown folder is the root`() {
        file("sub/a.md")
        file("sub/b.md")
        val editor = RecordingEditor(root.resolve("sub/x.md"))
        editor.text = "[x](/‸".replace("‸", "")
        val answer = MarkdownLinkCompletionSource({ null }, now).complete(editor, editor.text.length)?.get()
        assertEquals(listOf("a.md", "b.md"), labels(assertNotNull(answer).items))
    }

    @Test
    fun `a failing listing is no items and never an exception`() {
        val answer = assertNotNull(ask("[x](\u0000bad/‸"))
        assertEquals(emptyList(), answer.items)
    }

    @Test
    fun `a slash path starts at the project root also from a file in a subfolder`() {
        file("top.md")
        file("docs/inner.md")
        val answer = assertNotNull(ask("[x](/‸", root.resolve("docs/README.md")))
        assertEquals(listOf("docs/", "top.md"), labels(answer.items))
    }

    @Test
    fun `a slash path to another file's headings reads the file at the project root`() {
        file("other.md", "# Root heading\n")
        file("docs/other.md", "# Local heading\n")
        val answer = assertNotNull(ask("[x](/other.md#‸", root.resolve("docs/README.md")))
        assertEquals(listOf("root-heading"), labels(answer.items))
    }

    @Test
    fun `an underscore belongs to the word the popup filters by`() {
        file("x.md")
        assertEquals(listOf("x.md"), labels(pathCompletions(context("a_b"), root, root)))
    }

    @Test
    fun `names that differ only in case sort upper case first`() {
        file("b.md")
        file("B.md")
        assumeTrue(Files.list(root).use { it.count() } == 2L, "a case-insensitive file system")
        assertEquals(listOf("B.md", "b.md"), labels(pathCompletions(context(""), root, root)))
    }

    @Test
    fun `a name with a carriage return is not offered`() {
        file("ok.md")
        try {
            file("a\rb.md")
        } catch (e: java.nio.file.InvalidPathException) {
            assumeTrue(false, "the file system refuses the name: $e")
        }
        assertEquals(listOf("ok.md"), labels(pathCompletions(context("", bracketed = true), root, root)))
    }

    @Test
    fun `percent, hash and question mark are escaped in the inserted text and understood in the typed one`() {
        file("a#b.png")
        file("100%.md")
        file("sub#/in.md")
        val items = pathCompletions(context(""), root, root).associate { it.label to it.insertText }
        assertEquals("a%23b.png", items["a#b.png"])
        assertEquals("100%25.md", items["100%.md"])
        assertEquals("sub%23/", items["sub#/"])
        assertEquals(listOf("in.md"), labels(pathCompletions(context("sub%23/"), root, root)))
    }

    @Test
    fun `any escape in the typed path is decoded, a broken one is taken as typed`() {
        file("my folder/in.md")
        file("100%x/in.md")
        assertEquals(listOf("in.md"), labels(pathCompletions(context("my%20folder/"), root, root)))
        assertEquals(listOf("in.md"), labels(pathCompletions(context("my%20f%6Flder/"), root, root)))
        assertEquals(listOf("in.md"), labels(pathCompletions(context("100%x/"), root, root)))
    }

    @Test
    fun `an escaped slash in the typed path does not make a folder`() {
        file("a/in.md")
        assertEquals(emptyList(), labels(pathCompletions(context("a%2F"), root, root)))
        assertEquals(listOf("in.md"), labels(pathCompletions(context("a/"), root, root)))
    }

    @Test
    fun `a relative path to another file's headings reads the file next to the Markdown file`() {
        file("other.md", "# Root heading\n")
        file("docs/other.md", "# Local heading\n")
        val answer = assertNotNull(ask("[x](other.md#‸", root.resolve("docs/README.md")))
        assertEquals(listOf("local-heading"), labels(answer.items))
    }

    @Test
    fun `a path the system cannot form gives an answer without items`() {
        assertEquals(emptyList(), assertNotNull(ask("[x](a\u0000b.md#‸")).items)
    }

    @Test
    fun `names are sorted ignoring case before the exact name`() {
        file("a.md")
        file("B.md")
        assertEquals(listOf("a.md", "B.md"), labels(pathCompletions(context(""), root, root)))
    }

    @Test
    fun `a path with escapes to another file's headings reads the file with the real name`() {
        file("a#b.md", "# H\n")
        assertEquals(listOf("h"), labels(assertNotNull(ask("[x](a%23b.md#‸")).items))
    }

    @Test
    fun `a path above the file system root gives an answer without items`() {
        val answer = assertNotNull(ask("[x](" + "../".repeat(40) + "#‸"))
        assertEquals(emptyList(), answer.items)
    }
}
