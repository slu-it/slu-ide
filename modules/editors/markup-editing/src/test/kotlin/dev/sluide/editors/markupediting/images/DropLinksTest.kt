package dev.sluide.editors.markupediting.images

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.test.assertEquals

class DropLinksTest {
    private val folder = Path.of("/p/docs")
    private val syntax = TestLinkSyntax()

    private fun links(
        vararg files: String,
        directories: Set<String> = emptySet(),
        block: Boolean = false,
    ) = dropLinks(files.map(Path::of), folder, syntax, block) { it.toString() in directories }

    @Test
    fun `an image becomes an image link, another file a plain link`() {
        assertEquals("![shot](img/shot.png)", links("/p/docs/img/shot.png"))
        assertEquals("[a.pdf](../a.pdf)", links("/p/a.pdf"))
        assertEquals(
            listOf("image shot /p/docs/img/shot.png /p/docs false", "file a.pdf /p/a.pdf /p/docs"),
            syntax.calls,
        )
    }

    @Test
    fun `a folder gets a folder link and no image link even when named like an image`() {
        assertEquals("[src](../src/)", links("/p/src", directories = setOf("/p/src")))
        assertEquals("[x.png](x.png/)", links("/p/docs/x.png", directories = setOf("/p/docs/x.png")))
        assertEquals("[docs](./)", links("/p/docs", directories = setOf("/p/docs")))
        assertEquals("folder x.png /p/docs/x.png /p/docs", syntax.calls[1])
    }

    @Test
    fun `several files go one per line in the order given`() {
        assertEquals("![a](a.png)\n[b.md](b.md)", links("/p/docs/a.png", "/p/docs/b.md"))
    }

    @Test
    fun `images get the block flag given`() {
        links("/p/docs/a.png", "/p/docs/b.md", "/p/docs/c.gif", block = true)
        links("/p/docs/d.png")

        assertEquals(listOf(true, true, false), syntax.blocks)
    }

    @Test
    fun `no files give no text`() {
        assertEquals("", links())
    }

    @Test
    fun `a file system root has no name and still gets a link`() {
        assertEquals("[](../../)", dropLinks(listOf(Path.of("/")), folder, syntax, false) { true })
    }

    @Test
    fun `an image name is the file name without its last extension`() {
        assertEquals("cat", imageName(Path.of("/p/docs/img/cat.png")))
        assertEquals("a.tar", imageName(Path.of("/p/docs/a.tar.gz")))
    }

    @Test
    fun `an image name keeps a leading dot and a name without extension`() {
        assertEquals(".env", imageName(Path.of("/p/docs/.env")))
        assertEquals("Makefile", imageName(Path.of("/p/docs/Makefile")))
        assertEquals("", imageName(Path.of("/")))
    }

    @ParameterizedTest(name = "[{1}, {2}) in \"{0}\" (| a line break): {3}")
    @CsvSource(
        "'', 0, 0, true",
        "'|ab', 0, 0, true",
        "'a||b', 2, 2, true",
        "'a|  \t|b', 3, 3, true",
        "'a|  x', 2, 2, false",
        "'x  |b', 3, 3, false",
        "'x|', 1, 1, false",
        "'ab|cd', 0, 5, true",
        "'ab|cd', 1, 5, false",
        "'ab|cd', 0, 4, false",
        "' ab|cd ', 1, 6, true",
    )
    fun `a range has its line to itself when only whitespace stays beside it`(
        text: String,
        start: Int,
        end: Int,
        expected: Boolean,
    ) {
        assertEquals(expected, onOwnLine(text.replace('|', '\n'), start, end))
    }
}
