package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.TokenStyle
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test

/** Macros, URLs and cross references: name and target are attributes, the bracket text stays prose. */
class AsciidocMacrosTest {
    @ParameterizedTest
    @CsvSource(
        "xref:chapter.adoc#id[Chapter], xref:chapter.adoc#id, Chapter",
        "link:https://a.b/c[A site], link:https://a.b/c, A site",
        "mailto:me@a.b[Mail me], mailto:me@a.b, Mail me",
        "image:logo.png[Logo], image:logo.png, Logo",
        "image::logo.png[Logo], image::logo.png, Logo",
        "include::parts/a.adoc[tag=x], include::parts/a.adoc, tag=x",
        "kbd:[Ctrl+C], kbd:, Ctrl+C",
        "btn:[OK], btn:, OK",
        "menu:File[Save As], menu:File, Save As",
        "footnote:[A note], footnote:, A note",
        "pass:[<b>x</b>], pass:, <b>x</b>",
        "ifdef::flag[Then text], ifdef::flag, Then text",
        "ifndef::flag[], ifndef::flag, ",
        "ifeval::[{x} > 1], ifeval::, ",
        "endif::[], endif::, ",
        "include::{partials}/a.adoc[], include::{partials}/a.adoc, ",
    )
    fun `a macro has its name and target as an attribute`(
        macro: String,
        styled: String,
        text: String?,
    ) {
        val doc = adoc("before $macro after\n")
        doc.assertExactly(TokenStyle.ATTRIBUTE, styled)
        if (!text.isNullOrEmpty()) doc.assertUnstyled(text)
        doc.assertUnstyled("before")
        doc.assertUnstyled("after")
    }

    @Test
    fun `the text of a macro is prose with its inline marks`() {
        val doc = adoc("link:a.html[*Bold* and {name}]\n")
        doc.assertExactly(TokenStyle.KEYWORD, "*Bold*")
        doc.assertExactly(TokenStyle.PROPERTY, "{name}")
        doc.assertExactly(TokenStyle.ATTRIBUTE, "link:a.html")
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["link:a.html", "link:a b[x]", "link:[", "xref:x[unclosed", "foo:bar[x]", "image::", "Link:a[x]"],
    )
    fun `text that is no macro has no attribute`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.ATTRIBUTE)
    }

    @Test
    fun `a macro name inside a word is none`() {
        adoc("sublink:a[x] _link:a[x]\n").assertNoStyle(TokenStyle.ATTRIBUTE)
    }

    @ParameterizedTest
    @ValueSource(strings = ["http://a.b/c?d=e#f", "https://a.b", "ftp://a.b/x", "irc://a.b/chan"])
    fun `a bare URL is an attribute`(url: String) {
        adoc("see $url now\n").assertExactly(TokenStyle.ATTRIBUTE, url)
    }

    @Test
    fun `a URL with bracket text keeps the text as prose`() {
        val doc = adoc("see https://a.b/c[the *site*] now\n")
        doc.assertExactly(TokenStyle.ATTRIBUTE, "https://a.b/c")
        doc.assertExactly(TokenStyle.KEYWORD, "*site*")
        doc.assertUnstyled("the ")
    }

    @ParameterizedTest
    @CsvSource(
        "see https://a.b. Next, https://a.b",
        "'see https://a.b, next', https://a.b",
        "(see https://a.b), https://a.b",
        "is it https://a.b?, https://a.b",
        "'say ''https://a.b''', https://a.b",
        "https://a.b/x_(y) ok, https://a.b/x_(y)",
        "https://a.b;, https://a.b",
        "https://a.b:, https://a.b",
        "https://a.b!!, https://a.b",
        "<https://a.b> ok, https://a.b",
        "\"https://a.b\" ok, https://a.b",
    )
    fun `a URL ends before trailing punctuation and closing brackets`(
        text: String,
        url: String,
    ) {
        adoc("$text\n").assertExactly(TokenStyle.ATTRIBUTE, url)
    }

    @ParameterizedTest
    @ValueSource(strings = ["http://", "https://\nx", "see http:// x", "http:/a.b", "xhttp://a.b"])
    fun `text that is no URL has no attribute`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.ATTRIBUTE)
    }

    @Test
    fun `a URL holds its underscores literally`() {
        adoc("_a https://a.b/c_d_e_ f_\n").assertExactly(TokenStyle.ATTRIBUTE, "https://a.b/c_d_e_")
    }

    @ParameterizedTest
    @CsvSource("<<id>>, <<id>>", "'<<id,text>>', '<<id,text>>'", "'<<id,Some text>>', '<<id,Some text>>'")
    fun `a cross reference is an attribute as a whole`(
        source: String,
        reference: String,
    ) {
        adoc("see $source now\n").assertExactly(TokenStyle.ATTRIBUTE, reference)
    }

    @Test
    fun `two cross references on a line are two attributes`() {
        val doc = adoc("<<a>> and <<b>>\n")
        doc.assertExactly(TokenStyle.ATTRIBUTE, "<<a>>")
        doc.assertExactly(TokenStyle.ATTRIBUTE, "<<b>>")
    }

    @ParameterizedTest
    @ValueSource(strings = ["<<>>", "<<a", "<< a>>", "<a>", "<<<a>>", "<<\n>>", "a >> b"])
    fun `text that is no cross reference has no attribute`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.ATTRIBUTE)
    }
}
