package dev.sluide.editors.markdown.editing

import dev.sluide.editors.markupediting.checkChange
import dev.sluide.editors.markupediting.parseMarked
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.util.stream.Stream
import kotlin.test.assertEquals

internal class LinksTest {
    private val folder = Path.of("/p/docs")

    /** [MarkdownLinkSyntax]'s link to the file [target], labelled with its file name. */
    private fun link(target: String) =
        Path.of(target).let { MarkdownLinkSyntax.fileLink(it.fileName?.toString().orEmpty(), it, folder) }

    private fun folderLink(target: String) =
        Path.of(target).let { MarkdownLinkSyntax.folderLink(it.fileName?.toString().orEmpty(), it, folder) }

    @Test
    fun `an image is its name and the relative path, inline and on a line of its own alike`() {
        val file = Path.of("/p/docs/img/cat.png")
        assertEquals("![cat](img/cat.png)", MarkdownLinkSyntax.image("cat", file, folder, block = false))
        assertEquals("![cat](img/cat.png)", MarkdownLinkSyntax.image("cat", file, folder, block = true))
    }

    @Test
    fun `an image name and path are escaped as every link's`() {
        val file = Path.of("/p/docs/<img src=x onerror=alert(1)>.png")
        assertEquals(
            "![\\<img src=x onerror=alert(1)>](<%3Cimg src=x onerror=alert(1)%3E.png>)",
            MarkdownLinkSyntax.image("<img src=x onerror=alert(1)>", file, folder, block = false),
        )
    }

    @Test
    fun `another file keeps its extension in the text`() {
        assertEquals("[notes.txt](notes.txt)", link("/p/docs/notes.txt"))
    }

    @Test
    fun `a target outside the folder goes up with dot dot`() {
        assertEquals("[x.pdf](../other/x.pdf)", link("/p/other/x.pdf"))
    }

    @Test
    fun `a folder link ends in a slash, escaped as every link`() {
        assertEquals("[src](../src/)", folderLink("/p/src"))
        assertEquals("[docs](./)", folderLink("/p/docs"))
        assertEquals("[sp ace](<sp ace/>)", folderLink("/p/docs/sp ace"))
        assertEquals("[a#b](sub%23/a%23b/)", folderLink("/p/docs/sub#/a#b"))
    }

    @Test
    fun `percent, hash and question mark in a name are escaped for the preview`() {
        assertEquals("![a#b](a%23b.png)", MarkdownLinkSyntax.image("a#b", Path.of("/p/docs/a#b.png"), folder, false))
        assertEquals("[100%.md](100%25.md)", link("/p/docs/100%.md"))
        assertEquals("[q?.md](q%3F.md)", link("/p/docs/q?.md"))
        assertEquals("[a b%.md](<a b%25.md>)", link("/p/docs/a b%.md"))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("hostileTargets")
    fun `hostile names stay one link`(
        target: String,
        expected: String,
    ) {
        assertEquals(expected, link(target))
    }

    @Test
    fun `the root as target links to the folders above`() {
        assertEquals("[](../..)", link("/"))
    }

    @Test
    fun `a relative target and an absolute folder give the target as it is`() {
        assertEquals("[b.md](a/b.md)", MarkdownLinkSyntax.fileLink("b.md", Path.of("a/b.md"), folder))
    }

    @Test
    fun `an absolute target and a relative folder give the absolute path`() {
        assertEquals("[y.md](/x/y.md)", MarkdownLinkSyntax.fileLink("y.md", Path.of("/x/y.md"), Path.of("rel")))
    }

    @Test
    fun `an empty selection gets one edit and a selection two`() {
        assertEquals(1, insertLink("ab", parseMarked("a‸b").selection, null).edits.size)
        assertEquals(2, insertLink("ab", parseMarked("⟨a⟩b").selection, null).edits.size)
    }

    @Test
    fun `a target equal to the folder links to a dot`() {
        assertEquals("[docs](.)", link("/p/docs"))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "https://example.com", "http://a.b/c?d=e", "mailto:a@b.c", "HTTPS://EXAMPLE.COM",
            "  https://example.com\n",
        ],
    )
    fun `urls are recognized`(text: String) {
        assertEquals(true, isUrl(text))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "", " ", "example.com", "ftp://a.b", "see https://example.com", "https://a.b c", "https://", "www.",
            "www.example.com",
            "mailto:", "https://a.b\nhttps://c.d", "file:///etc/passwd",
        ],
    )
    fun `other text is no url`(text: String) {
        assertEquals(false, isUrl(text))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("linkCases")
    fun `insertLink wraps the selection or leaves a skeleton`(
        input: String,
        expected: String,
        url: String?,
    ) {
        checkChange(input, expected) { text, selection -> insertLink(text, selection, url) }
    }

    @Test
    fun `other Unicode spaces are escaped as UTF-8 for the URI, the plain space is not`() {
        // Not a hostileTargets row: a Path of such a name is unmappable under a POSIX locale.
        assertEquals("<a%C2%A0b%E2%80%A8c d.md>", pathDestination("a\u00A0b\u2028c d.md"))
    }

    @Test
    fun `only a relative path with a colon in its first segment gets a dot-slash`() {
        assertEquals("./a:b.md", pathDestination("a:b.md"))
        assertEquals("./a:b/c.md", pathDestination("a:b/c.md"))
        assertEquals("sub/a:b.md", pathDestination("sub/a:b.md"))
        assertEquals("/a:b.md", pathDestination("/a:b.md"))
        assertEquals("C:/x/y.png", pathDestination("C:/x/y.png"), "another Windows drive is a follow-up")
    }

    companion object {
        @JvmStatic
        fun hostileTargets(): Stream<Arguments> =
            Stream.of(
                Arguments.of("/p/docs/my file.png", "[my file.png](<my file.png>)"),
                Arguments.of("/p/docs/a(1).png", "[a(1).png](<a(1).png>)"),
                Arguments.of("/p/docs/a<b>.png", "[a\\<b>.png](a%3Cb%3E.png)"),
                Arguments.of("/p/docs/[x].md", "[\\[x\\].md](%5Bx%5D.md)"),
                Arguments.of("/p/docs/a\\b.md", "[a\\\\b.md](a%5Cb.md)"),
                Arguments.of("/p/docs/a\nb.md", "[a\nb.md](a%0Ab.md)"),
                Arguments.of("/p/docs/*a`.md", "[\\*a\\`.md](*a%60.md)"),
                Arguments.of("/p/docs/__init__.py", "[\\_\\_init\\_\\_.py](__init__.py)"),
                Arguments.of("/p/docs/~a~.md", "[\\~a\\~.md](~a~.md)"),
                Arguments.of("/p/docs/sub dir/../x y.md", "[x y.md](<x y.md>)"),
                Arguments.of("/p/docs/a\tb.md", "[a\tb.md](a%09b.md)"),
                Arguments.of("/p/docs/a\rb.md", "[a\rb.md](a%0Db.md)"),
            )

        @JvmStatic
        fun linkCases(): Stream<Arguments> =
            Stream.of(
                Arguments.of("see ⟨docs⟩ now", "see [docs](‸) now", null),
                Arguments.of("see ⟨docs⟩ now", "see [docs](http://x.io)‸ now", "http://x.io"),
                Arguments.of("‸", "[‸]()", null),
                Arguments.of("a‸b", "a[‸]()b", null),
                Arguments.of("a‸b", "a[‸](http://x.io)b", "http://x.io"),
                Arguments.of("⟨a\nb⟩", "[a\nb](‸)", null),
                Arguments.of("⟨docs⟩", "[docs](<a b>)‸", "a b"),
                Arguments.of("⟨docs⟩", "[docs](<https://w/a_\\<b\\>_(c)>)‸", "https://w/a_<b>_(c)"),
                Arguments.of("⟨docs⟩", "[docs]()‸", ""),
            )
    }
}
