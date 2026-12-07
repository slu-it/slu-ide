package dev.sluide.editors.markdown.editing.images

import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals

class DropLinksTest {
    private val folder = Path.of("/p/docs")

    private fun links(
        vararg files: String,
        directories: Set<String> = emptySet(),
    ) = dropLinks(files.map(Path::of), folder) { it.toString() in directories }

    @Test
    fun `an image becomes an image link, another file a plain link`() {
        assertEquals("![shot](img/shot.png)", links("/p/docs/img/shot.png"))
        assertEquals("[a.pdf](../a.pdf)", links("/p/a.pdf"))
    }

    @Test
    fun `a folder gets a trailing slash and no image link even when named like an image`() {
        assertEquals("[src](../src/)", links("/p/src", directories = setOf("/p/src")))
        assertEquals("[x.png](x.png/)", links("/p/docs/x.png", directories = setOf("/p/docs/x.png")))
        assertEquals("[docs](./)", links("/p/docs", directories = setOf("/p/docs")))
    }

    @Test
    fun `several files go one per line in the order given`() {
        assertEquals("![a](a.png)\n[b.md](b.md)", links("/p/docs/a.png", "/p/docs/b.md"))
    }

    @Test
    fun `hostile names are escaped as every link is`() {
        assertEquals("[\\<script>.md](<\\<script\\>.md>)", links("/p/docs/<script>.md"))
        assertEquals("[a b(1).txt](<a b(1).txt>)", links("/p/docs/a b(1).txt"))
        assertEquals("[sp ace](<sp ace/>)", links("/p/docs/sp ace", directories = setOf("/p/docs/sp ace")))
        assertEquals("![x](../../x.png)", links("/x.png"))
    }

    @Test
    fun `no files give no text`() {
        assertEquals("", links())
    }

    @Test
    fun `a file system root has no name and still gets a link`() {
        assertEquals("[](../../)", dropLinks(listOf(Path.of("/")), folder) { true })
    }

    @Test
    fun `percent, hash and question mark in a name are escaped for the preview`() {
        assertEquals("![a#b](a%23b.png)", links("/p/docs/a#b.png"))
        assertEquals("[100%.md](100%25.md)", links("/p/docs/100%.md"))
        assertEquals("[q?.md](q%3F.md)", links("/p/docs/q?.md"))
        assertEquals("[a#b](sub%23/a%23b/)", links("/p/docs/sub#/a#b", directories = setOf("/p/docs/sub#/a#b")))
        assertEquals("[a b%.md](<a b%25.md>)", links("/p/docs/a b%.md"))
    }
}
