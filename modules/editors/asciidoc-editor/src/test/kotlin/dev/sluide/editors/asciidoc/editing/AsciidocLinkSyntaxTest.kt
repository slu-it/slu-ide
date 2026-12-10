package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.asciidoc.engine.page
import dev.sluide.editors.asciidoc.engine.startedEngine
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.nio.file.Path
import java.nio.file.Paths
import java.util.stream.Stream
import kotlin.test.assertEquals

internal class AsciidocLinkSyntaxTest {
    @Test
    fun `an image is a block macro on a line of its own and an inline macro inside text`() {
        assertEquals("image::img/a.png[a]", image("a", "img/a.png", block = true))
        assertEquals("image:img/a.png[a]", image("a", "img/a.png", block = false))
    }

    @Test
    fun `paths go up with dots and a folder ends in a slash`() {
        assertEquals("image:../a.png[a]", image("a", "../a.png", block = false))
        assertEquals("link:sub/[sub]", AsciidocLinkSyntax.folderLink("sub", at("sub"), folder))
        assertEquals("link:./[docs]", AsciidocLinkSyntax.folderLink("docs", folder, folder))
    }

    @Test
    fun `adoc files are cross references and other files links`() {
        assertEquals("xref:b.adoc[b.adoc]", AsciidocLinkSyntax.fileLink("b.adoc", at("b.adoc"), folder))
        assertEquals("xref:x/c.asciidoc[c]", AsciidocLinkSyntax.fileLink("c", at("x/c.asciidoc"), folder))
        assertEquals("link:d.pdf[d.pdf]", AsciidocLinkSyntax.fileLink("d.pdf", at("d.pdf"), folder))
    }

    @Test
    fun `a target keeps only letters, digits, slashes and dots, hyphens and underscores between two of them`() {
        assertEquals("image:a%20b%5B1%5D%2550.png[a]", image("a", "a b[1]%50.png", block = false))
        assertEquals("link:don%27t.pdf[x]", AsciidocLinkSyntax.fileLink("x", at("don't.pdf"), folder))
        assertEquals("link:a%2D%2Db.pdf[x]", AsciidocLinkSyntax.fileLink("x", at("a--b.pdf"), folder))
        assertEquals("link:a-b_c.d.pdf[x]", AsciidocLinkSyntax.fileLink("x", at("a-b_c.d.pdf"), folder))
        assertEquals("link:C%23x%3Fy.pdf[x]", AsciidocLinkSyntax.fileLink("x", at("C#x?y.pdf"), folder))
        assertEquals("ä.pdf", AsciidocLinkSyntax.encoded("ä.pdf"))
        assertEquals("./%E2%82%AC.pdf", AsciidocLinkSyntax.encoded("€.pdf"))
        assertEquals("%F0%9F%90%B1x/b", AsciidocLinkSyntax.encoded("🐱x/b").removePrefix("./"))
        assertEquals("xref:./%2Dx.adoc[x]", file("x", "-x.adoc"))
        assertEquals("xref:./%5Bd%5D%20n.adoc[x]", file("x", "[d] n.adoc"))
        assertEquals("xref:sub/%5F%5Finit%5F%5F.py.adoc[x]", file("x", "sub/__init__.py.adoc"))
        assertEquals("image::../x/%5Fa.png[a]", image("a", "../x/_a.png", block = true))
    }

    @Test
    fun `an empty label is written empty and a dot or hyphen at the end or start of a name is encoded`() {
        assertEquals("link:d.pdf[]", AsciidocLinkSyntax.fileLink("", at("d.pdf"), folder))
        assertEquals("image:a.png[]", image("", "a.png", block = false))
        assertEquals(".hidden.pdf", AsciidocLinkSyntax.encoded(".hidden.pdf"))
        assertEquals("dir%2D", AsciidocLinkSyntax.encoded("dir-"))
        assertEquals("a%2E", AsciidocLinkSyntax.encoded("a."))
        assertEquals("a%2E.b", AsciidocLinkSyntax.encoded("a..b"))
        assertEquals("notes%20%281%29.adoc", AsciidocLinkSyntax.encoded("notes (1).adoc"))
    }

    @Test
    fun `a label of letters, digits, spaces and joined dots, hyphens and underscores is written as it is`() {
        assertEquals("link:d.pdf[d.pdf]", AsciidocLinkSyntax.fileLink("d.pdf", at("d.pdf"), folder))
        assertEquals("link:d.pdf[a b-c_d 1]", AsciidocLinkSyntax.fileLink("a b-c_d 1", at("d.pdf"), folder))
        assertEquals("link:d.pdf[++a-++]", AsciidocLinkSyntax.fileLink("a-", at("d.pdf"), folder))
        assertEquals("link:d.pdf[++_a++]", AsciidocLinkSyntax.fileLink("_a", at("d.pdf"), folder))
        assertEquals("link:d.pdf[++a.++]", AsciidocLinkSyntax.fileLink("a.", at("d.pdf"), folder))
        assertEquals("link:d.pdf[++a(1)++]", AsciidocLinkSyntax.fileLink("a(1)", at("d.pdf"), folder))
        assertEquals("image:a.png[a b]", image("a b", "a.png", block = false))
        assertEquals("image::a.png[a b]", image("a b", "a.png", block = true))
    }

    @Test
    fun `a label is a passthrough, or escapes the closing bracket where it holds a plus`() {
        assertEquals("link:d.pdf[++x]y++]", AsciidocLinkSyntax.fileLink("x]y", at("d.pdf"), folder))
        assertEquals("link:d.pdf[x\\]y+]", AsciidocLinkSyntax.fileLink("x]y+", at("d.pdf"), folder))
        assertEquals("link:d.pdf[\"a=b\\]c+\"]", AsciidocLinkSyntax.fileLink("a=b]c+", at("d.pdf"), folder))
        assertEquals("image::a.png[\"a, b&#93;&quot;\"]", image("a, b]\"", "a.png", block = true))
        assertEquals("image::a.png[\"a=b\"]", image("a=b", "a.png", block = true))
        assertEquals("image:a.png[\"a, b&#93;&quot;\"]", image("a, b]\"", "a.png", block = false))
        assertEquals("image:a.png[\"a=b+\"]", image("a=b+", "a.png", block = false))
        assertEquals("image:a.png[++a, b=c]++]", image("a, b=c]", "a.png", block = false))
        assertEquals("image:a.png[a&quot;b]", image("a\"b", "a.png", block = false))
        assertEquals("image:a.png[a&#93;b+]", image("a]b+", "a.png", block = false))
        assertEquals("image::a.png[a&#93;b]", image("a]b", "a.png", block = true))
        assertEquals("image::a.png[a&quot;b+]", image("a\"b+", "a.png", block = true))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("written")
    fun `what it writes is what the engine converts to the target and the label`(
        form: String,
        selector: String,
        attribute: String,
        expected: String,
        label: String?,
    ) {
        val result = startedEngine().convert(form, folder.resolve("main.adoc"), folder)
        val element = page(result).selectFirst(selector)
        assertEquals(expected, element?.attr(attribute), result.body)
        if (label != null) assertEquals(label, element?.text(), result.body)
    }

    companion object {
        private val folder: Path = Paths.get("/work/docs").toAbsolutePath()

        private fun at(relative: String): Path = folder.resolve(relative).normalize()

        private fun image(
            name: String,
            relative: String,
            block: Boolean,
        ) = AsciidocLinkSyntax.image(name, at(relative), folder, block)

        private fun file(
            name: String,
            relative: String,
        ) = AsciidocLinkSyntax.fileLink(name, at(relative), folder)

        @JvmStatic
        fun written(): Stream<Arguments> =
            Stream.of(
                Arguments.of(image("a", "img/a.png", true), "img", "src", "img/a.png", null),
                Arguments.of(image("a b", "img/a.png", true), "img", "alt", "a b", null),
                Arguments.of("text " + image("a", "img/a.png", false) + " more", "img", "src", "img/a.png", null),
                Arguments.of(image("my pic", "my dir/my pic.png", true), "img", "src", "my%20dir/my%20pic.png", null),
                Arguments.of(image("a", "a[1].png", false), "img", "src", "a%5B1%5D.png", null),
                Arguments.of(image("a", "50%.png", false), "img", "src", "50%25.png", null),
                Arguments.of(image("a", "don't.png", false), "img", "src", "don%27t.png", null),
                Arguments.of(image("a", "a--b.png", false), "img", "src", "a%2D%2Db.png", null),
                Arguments.of(image("a", "my pic's.png", true), "img", "src", "my%20pic%27s.png", null),
                Arguments.of(image("a]b", "a.png", true), "img", "alt", "a]b", null),
                Arguments.of(image("a, b", "a.png", true), "img", "alt", "a, b", null),
                Arguments.of(image("a=b", "a.png", true), "img", "alt", "a=b", null),
                Arguments.of(image("a\"b", "a.png", true), "img", "alt", "a\"b", null),
                Arguments.of(image("a=b, c]d", "a.png", false), "img", "alt", "a=b, c]d", null),
                Arguments.of(image("a]b", "a.png", false), "img", "alt", "a]b", null),
                Arguments.of(image("a\"b", "a.png", false), "img", "alt", "a\"b", null),
                Arguments.of(image("__init__ a]b", "a.png", false), "img", "alt", "__init__ a]b", null),
                Arguments.of(image("x^", "a.png", false), "img", "alt", "x^", null),
                Arguments.of(image("x\\", "a.png", false), "img", "alt", "x\\", null),
                Arguments.of(image("a+b, c", "a.png", false), "img", "alt", "a+b, c", null),
                Arguments.of(file("b", "b.adoc"), "a", "href", "b.adoc", "b"),
                Arguments.of(file("a b", "my dir/a b.adoc"), "a", "href", "my%20dir/a%20b.adoc", "a b"),
                Arguments.of(file("x", "C#x.adoc"), "a", "href", "C%23x.adoc", "x"),
                Arguments.of(file("x", "-x.adoc"), "a", "href", "./%2Dx.adoc", "x"),
                Arguments.of(file("x", "[d] n.adoc"), "a", "href", "./%5Bd%5D%20n.adoc", "x"),
                Arguments.of(file("x", "a--b.adoc"), "a", "href", "a%2D%2Db.adoc", "x"),
                Arguments.of(file("x", "don't.adoc"), "a", "href", "don%27t.adoc", "x"),
                Arguments.of(file("x", "__init__.pdf"), "a", "href", "./%5F%5Finit%5F%5F.pdf", "x"),
                Arguments.of(file("x", "notes (1).adoc"), "a", "href", "notes%20%281%29.adoc", "x"),
                Arguments.of(file("x", "a[1].adoc"), "a", "href", "a%5B1%5D.adoc", "x"),
                Arguments.of(file("x", "a[1].asciidoc"), "a", "href", "a%5B1%5D.asciidoc", "x"),
                Arguments.of(file("x", "x-.adoc"), "a", "href", "x%2D.adoc", "x"),
                Arguments.of(file("x", ".hidden.adoc"), "a", "href", ".hidden.adoc", "x"),
                Arguments.of(file("x", "x^2^.pdf"), "a", "href", "x%5E2%5E.pdf", "x"),
                Arguments.of(file("d.pdf", "d.pdf"), "a", "href", "d.pdf", "d.pdf"),
                Arguments.of(file("x]y", "d.pdf"), "a", "href", "d.pdf", "x]y"),
                Arguments.of(file("x, y", "d.pdf"), "a", "href", "d.pdf", "x, y"),
                Arguments.of(file("a=b", "d.pdf"), "a", "href", "d.pdf", "a=b"),
                Arguments.of(file("a=\"b]c", "d.pdf"), "a", "href", "d.pdf", "a=\"b]c"),
                Arguments.of(file("\"q\" r", "d.pdf"), "a", "href", "d.pdf", "\"q\" r"),
                Arguments.of(file("x]y", "d.adoc"), "a", "href", "d.adoc", "x]y"),
                Arguments.of(file("__init__.py", "d.pdf"), "a", "href", "d.pdf", "__init__.py"),
                Arguments.of(file("x^", "d.pdf"), "a", "href", "d.pdf", "x^"),
                Arguments.of(file("x\\", "d.pdf"), "a", "href", "d.pdf", "x\\"),
                Arguments.of(file("{empty}x", "d.pdf"), "a", "href", "d.pdf", "{empty}x"),
                Arguments.of(file("a+b", "d.pdf"), "a", "href", "d.pdf", "a+b"),
                Arguments.of(AsciidocLinkSyntax.folderLink("sub", at("sub"), folder), "a", "href", "sub/", "sub"),
                Arguments.of(AsciidocLinkSyntax.folderLink("s p", at("s p"), folder), "a", "href", "s%20p/", "s p"),
                Arguments.of(AsciidocLinkSyntax.folderLink("x", at("_a"), folder), "a", "href", "./%5Fa/", "x"),
                Arguments.of(
                    AsciidocLinkSyntax.folderLink("x", at("it's/a--b"), folder),
                    "a",
                    "href",
                    "it%27s/a%2D%2Db/",
                    "x",
                ),
            )
    }
}
