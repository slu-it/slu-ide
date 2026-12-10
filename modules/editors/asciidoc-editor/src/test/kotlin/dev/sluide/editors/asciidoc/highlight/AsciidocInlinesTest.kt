package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.TokenStyle
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test

/** Inline marks, attribute references, anchors and role prefixes. */
class AsciidocInlinesTest {
    @ParameterizedTest
    @CsvSource(
        "*bold*, KEYWORD",
        "**bold**, KEYWORD",
        "_italic_, TYPE",
        "__italic__, TYPE",
        "`mono`, STRING",
        "``mono``, STRING",
        "+pass+, STRING",
        "++pass++, STRING",
        "+++pass+++, STRING",
    )
    fun `every inline mark has its style over the marks and its text`(
        mark: String,
        style: TokenStyle,
    ) {
        adoc("some $mark here\n").assertExactly(style, mark)
    }

    @Test
    fun `a highlighted mark is styled as a whole and its surroundings are not`() {
        val doc = adoc("a *b* c\n")
        doc.assertUnstyled("a ")
        doc.assertUnstyled(" c")
    }

    @Test
    fun `a mark has no style`() {
        adoc("a #marked# text\n").assertNoStyle(TokenStyle.KEYWORD)
        adoc("a #marked# text\n").assertUnstyled("#marked#")
    }

    @ParameterizedTest
    @ValueSource(strings = ["a*b*c", "a_b_c", "snake_case_name here", "a`b`c", "a+b+c", "x#y#z", "a*b*1"])
    fun `a constrained mark inside a word has no style`(text: String) {
        adoc("$text\n").assertUnstyled(text)
    }

    @ParameterizedTest
    @CsvSource("a**b**c, **b**, KEYWORD", "a__b__c, __b__, TYPE", "a``b``c, ``b``, STRING", "a++b++c, ++b++, STRING")
    fun `an unconstrained mark may sit inside a word`(
        text: String,
        mark: String,
        style: TokenStyle,
    ) {
        adoc("$text\n").assertExactly(style, mark)
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["a*b* c", "a_b_ c", "a`b` c", "a+b+ c", "9*b* c", "_*b* c", "x *b*c d", "x *b*9 d", "x *b*_ d"],
    )
    fun `a constrained mark next to a word character has no style`(text: String) {
        val doc = adoc("$text\n")
        doc.assertNoStyle(TokenStyle.KEYWORD)
        doc.assertNoStyle(TokenStyle.TYPE)
        doc.assertNoStyle(TokenStyle.STRING)
    }

    @ParameterizedTest
    @CsvSource("(*b*), *b*", "\"*b*\", *b*", "*b*., *b*", "-*b*-, *b*", "*b*;, *b*")
    fun `a constrained mark may be surrounded by punctuation`(
        text: String,
        mark: String,
    ) {
        adoc("$text\n").assertExactly(TokenStyle.KEYWORD, mark)
    }

    @ParameterizedTest
    @ValueSource(strings = ["* b*", "*b *", "2 * 3 * 4", "a * b", "*b*c", "x*", "*", "**", "*** x ***", "* *"])
    fun `a mark with blanks inside its marks, or too long a run, has no style`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @ParameterizedTest
    @ValueSource(strings = ["\\*escaped*", "\\_escaped_", "\\`escaped`", "\\**escaped**", "\\+escaped+"])
    fun `an escaped mark has no style`(text: String) {
        val doc = adoc("$text\n")
        doc.assertNoStyle(TokenStyle.KEYWORD)
        doc.assertNoStyle(TokenStyle.TYPE)
        doc.assertNoStyle(TokenStyle.STRING)
    }

    @Test
    fun `an unclosed mark has no style`() {
        adoc("*bold and more\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `a mark spans the lines of its paragraph`() {
        adoc("some *bold\nstill bold* here\n").assertExactly(TokenStyle.KEYWORD, "*bold\nstill bold*")
    }

    @Test
    fun `a mark never spans a blank line`() {
        adoc("some *bold\n\nstill bold* here\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `a mark never spans a block line`() {
        adoc("some *bold\n----\ncode\n----\nstill bold* here\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `a mark pairs the first opener with the first closer, as Asciidoctor does`() {
        adoc("*a *b* c\n").assertExactly(TokenStyle.KEYWORD, "*a *b*")
    }

    @Test
    fun `marks of one kind close one after the other`() {
        val doc = adoc("*one* and *two*\n")
        doc.assertExactly(TokenStyle.KEYWORD, "*one*")
        doc.assertExactly(TokenStyle.KEYWORD, "*two*")
    }

    @Test
    fun `a mark inside another keeps its own style and the outer one fills the rest`() {
        val doc = adoc("*bold _it_ end*\n")
        doc.assertExactly(TokenStyle.KEYWORD, "*bold ")
        doc.assertExactly(TokenStyle.TYPE, "_it_")
        doc.assertExactly(TokenStyle.KEYWORD, " end*")
    }

    @Test
    fun `a mark that opens inside another and closes outside of it is dropped`() {
        val doc = adoc("*a _b* c_\n")
        doc.assertExactly(TokenStyle.KEYWORD, "*a _b*")
        doc.assertUnstyled(" c_")
    }

    @Test
    fun `monospace and passthrough hold their content literally`() {
        adoc("`*not bold* {attr}`\n").assertExactly(TokenStyle.STRING, "`*not bold* {attr}`")
        adoc("+_x_ {attr}+\n").assertExactly(TokenStyle.STRING, "+_x_ {attr}+")
    }

    @Test
    fun `a mark after an admonition label is found`() {
        adoc("NOTE: some *bold* text\n").assertExactly(TokenStyle.KEYWORD, "*bold*")
    }

    @Test
    fun `an attribute reference is a property`() {
        val doc = adoc("Hello {name}, v{app-version_2}!\n")
        doc.assertExactly(TokenStyle.PROPERTY, "{name}")
        doc.assertExactly(TokenStyle.PROPERTY, "{app-version_2}")
    }

    @ParameterizedTest
    @ValueSource(strings = ["{}", "{ x}", "{-x}", "{name", "{na me}", "\\{name}", "{na.me}", "{{name"])
    fun `a brace text that is no attribute reference has no property`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.PROPERTY)
    }

    @Test
    fun `an escaped attribute reference stays text but the next one is found`() {
        val doc = adoc("\\{a} {b}\n")
        doc.assertUnstyled("{a}")
        doc.assertExactly(TokenStyle.PROPERTY, "{b}")
    }

    @Test
    fun `an anchor in a paragraph is an annotation`() {
        val doc = adoc("text [[anchor-id]] more\n")
        doc.assertExactly(TokenStyle.ANNOTATION, "[[anchor-id]]")
    }

    @ParameterizedTest
    @ValueSource(strings = ["[[]]", "[[id]", "[[id", "text [x] more"])
    fun `brackets that are no anchor have no annotation`(text: String) {
        adoc("x $text y\n").assertNoStyle(TokenStyle.ANNOTATION)
    }

    @ParameterizedTest
    @CsvSource(
        "'[.role]#x#', '[.role]', ",
        "'[#id]*x*', '[#id]', KEYWORD",
        "'[.a.b]_x_', '[.a.b]', TYPE",
        "'[#id.role]`x`', '[#id.role]', STRING",
    )
    fun `a role or id prefix before a closed mark is an annotation`(
        text: String,
        prefix: String,
        style: TokenStyle?,
    ) {
        val doc = adoc("a $text b\n")
        doc.assertExactly(TokenStyle.ANNOTATION, prefix)
        if (style != null) doc.assertExactly(style, text.substring(prefix.length))
    }

    @ParameterizedTest
    @ValueSource(strings = ["[.role]*x", "[.role] *x*", "[x]*y*", "[.role]x", "[.role]* x*"])
    fun `a bracket that does not prefix a closed mark has no annotation`(text: String) {
        adoc("a $text b\n").assertNoStyle(TokenStyle.ANNOTATION)
    }

    @Test
    fun `every prefix of a line has its own closing bracket`() {
        val doc = adoc("[.a]*x* and [.bb]_y_ then [#c]`z`\n")
        doc.assertExactly(TokenStyle.ANNOTATION, "[.a]")
        doc.assertExactly(TokenStyle.ANNOTATION, "[.bb]")
        doc.assertExactly(TokenStyle.ANNOTATION, "[#c]")
    }

    @Test
    fun `a prefix before a mark that could not open belongs to no later mark`() {
        adoc("[.r]* x *y*\n").assertNoStyle(TokenStyle.ANNOTATION)
    }

    @ParameterizedTest
    @ValueSource(strings = ["\\link:a[x]", "\\https://a.b", "\\xref:a[b]", "\\image::a.png[x]"])
    fun `a backslash before a macro or URL takes its meaning away`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.ATTRIBUTE)
    }

    @Test
    fun `a prefix before a mark that cannot close is no annotation`() {
        adoc("a[.role]*b*c\n").assertNoStyle(TokenStyle.ANNOTATION)
    }

    @Test
    fun `a cross reference closed on a later line is none and the next one still is`() {
        adoc("<<a\n<<b>>\n").assertExactly(TokenStyle.ATTRIBUTE, "<<b>>")
    }

    @Test
    fun `a cross reference does not span lines`() {
        adoc("<<a\nb>>\n").assertNoStyle(TokenStyle.ATTRIBUTE)
    }

    @Test
    fun `attribute references accept letters of both cases, digits and underscores`() {
        val doc = adoc("{a} {z} {A} {Z} {0} {9} {a_b} {a-b}\n")
        for (name in listOf(
            "{a}",
            "{z}",
            "{A}",
            "{Z}",
            "{0}",
            "{9}",
            "{a_b}",
            "{a-b}",
        )) {
            doc.assertExactly(TokenStyle.PROPERTY, name)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["{-a}", "{a b}", "{}", "{a", "{a-", "{`}", "{{}", "{@}", "{[}", "{/}", "{:}", "{a`}"])
    fun `a brace text that is no attribute name has no style`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.PROPERTY)
    }

    @Test
    fun `an empty anchor is none`() {
        adoc("x [[]] y\n").assertNoStyle(TokenStyle.ANNOTATION)
    }

    @ParameterizedTest
    @ValueSource(strings = ["text [[a]]", "text [[a]]\n"])
    fun `an anchor at the end of the text is an annotation`(text: String) {
        adoc(text).assertExactly(TokenStyle.ANNOTATION, "[[a]]")
    }

    @Test
    fun `a bracket with a mark inside is no prefix of the next word`() {
        val doc = adoc("[.a *b*] c\n")
        doc.assertNoStyle(TokenStyle.ANNOTATION)
        doc.assertExactly(TokenStyle.KEYWORD, "*b*")
    }

    @ParameterizedTest
    @ValueSource(strings = ["x [.r]", "x [#r]", "x [.r"])
    fun `a prefix at the end of the text has no annotation`(text: String) {
        adoc(text).assertNoStyle(TokenStyle.ANNOTATION)
    }

    @Test
    fun `a mark that closes a mark around an open one drops the open one`() {
        val doc = adoc("*a _b* c_\n")
        doc.assertExactly(TokenStyle.KEYWORD, "*a _b*")
        doc.assertNoStyle(TokenStyle.TYPE)
    }

    @Test
    fun `a mark inside a plain mark keeps its own style`() {
        adoc("#a *b* c#\n").assertExactly(TokenStyle.KEYWORD, "*b*")
    }

    @ParameterizedTest
    @ValueSource(strings = ["xref a[b]", "xref:a[b\nc]", "xref:a][b", "xref:\n[b]"])
    fun `a macro name without its target and bracket on the line has no style`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.ATTRIBUTE)
    }

    @ParameterizedTest
    @ValueSource(strings = ["x:*b*:", "x;*b*;", "{a}*b*"])
    fun `a constrained mark does not open after a colon, a semicolon or a brace`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `a mark that closes inside an outer mark keeps the outer mark open`() {
        val doc = adoc("x _a *b* c_ y\n")
        doc.assertExactly(TokenStyle.TYPE, "_a ")
        doc.assertExactly(TokenStyle.KEYWORD, "*b*")
        doc.assertExactly(TokenStyle.TYPE, " c_")
    }

    @Test
    fun `an anchor closed on the next line is none`() {
        adoc("x [[a\nb]] y\n").assertNoStyle(TokenStyle.ANNOTATION)
    }

    @Test
    fun `two anchors next to each other are both annotations`() {
        val doc = adoc("[[a]][[b]]\n")
        doc.assertExactly(TokenStyle.ANNOTATION, "[[a]]")
        doc.assertExactly(TokenStyle.ANNOTATION, "[[b]]")
    }

    @ParameterizedTest
    @ValueSource(strings = ["{_} a_ b", "<<_>> a_ b", "[[_]] a_ b", "[._]*b* a_ b"])
    fun `the characters inside a reference, anchor or prefix open no mark`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.TYPE)
    }

    @Test
    fun `a backslash before a word takes the word and nothing after it`() {
        adoc("\\xref *b* c\n").assertExactly(TokenStyle.KEYWORD, "*b*")
    }

    @Test
    fun `a backslash before a word at the end of the text is fine`() {
        adoc("\\abc").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `a backslash before a backslash escapes only the next character`() {
        adoc("\\\\*b* x\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `a backslash before a word leaves the reference and the mark after it`() {
        val doc = adoc("\\abc{x} \\a``y`` z\n")
        doc.assertExactly(TokenStyle.PROPERTY, "{x}")
        doc.assertExactly(TokenStyle.STRING, "``y``")
    }

    @Test
    fun `a backslash before a brace or a backtick escapes it`() {
        val doc = adoc("\\{x} \\`y` z\n")
        doc.assertNoStyle(TokenStyle.PROPERTY)
        doc.assertNoStyle(TokenStyle.STRING)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "\"`foo`\"", "`it`'s", "a '`b`' c", "x\"`y` z", "`a`\" b", "x'`y` z", "`a`' b", "x``y` z", "`a``` b",
        ],
    )
    fun `monospace does not open after a quote or backtick and does not close before one`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.STRING)
    }

    @ParameterizedTest
    @ValueSource(strings = ["a&[.r]#b#", "a;[.r]#b#", "a:[.r]#b#", "a}[.r]#b#", "a[.r]#b#", "a_[.r]#b#"])
    fun `a mark with a prefix opens by the character before the prefix`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.ANNOTATION)
    }

    @ParameterizedTest
    @ValueSource(strings = ["a [.r]#b#", "a ([.r]#b#)", "a\"[.r]#b#", "a'[.r]#b#", "a`[.r]#b#"])
    fun `a mark with a prefix after a character that lets it open has the prefix annotated`(text: String) {
        adoc("$text\n").assertExactly(TokenStyle.ANNOTATION, "[.r]")
    }

    @ParameterizedTest
    @ValueSource(strings = ["a\"*b* c", "a'*b* c", "a`*b* c", "a\"_b_ c", "a'_b_ c"])
    fun `a bold or italic mark may open after a quote or backtick`(text: String) {
        val doc = adoc("$text\n")
        doc.assertExactly(if ('*' in text) TokenStyle.KEYWORD else TokenStyle.TYPE, if ('*' in text) "*b*" else "_b_")
    }

    @ParameterizedTest
    @ValueSource(strings = ["a&#b#", "a&[.r]#b#"])
    fun `a mark after an ampersand has no mark`(text: String) {
        adoc("$text *c*\n").assertNoStyle(TokenStyle.ANNOTATION)
    }

    @Test
    fun `a single opening mark with a doubled closing run closes with the last character`() {
        adoc("[.line-through]#C##\n").assertExactly(TokenStyle.ANNOTATION, "[.line-through]")
        adoc("*C** x\n").assertExactly(TokenStyle.KEYWORD, "*C**")
        adoc("_a__ x\n").assertExactly(TokenStyle.TYPE, "_a__")
        adoc("`a`` x\n").assertExactly(TokenStyle.STRING, "`a``")
    }

    @Test
    fun `a doubled run before a word opens an unconstrained mark inside a constrained one`() {
        val doc = adoc("*a **b** c*\n")
        doc.assertExactly(TokenStyle.KEYWORD, "**b**")
        doc.assertExactly(TokenStyle.KEYWORD, "*a ")
        doc.assertExactly(TokenStyle.KEYWORD, " c*")
    }

    @Test
    fun `a doubled closing run followed by a word does not close the single mark`() {
        adoc("*C**d x\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @ParameterizedTest
    @ValueSource(strings = ["`a``'", "`a``\"", "`a```", "*C**d", "_a__1"])
    fun `a doubled closing run before a word or a quote does not close the single mark`(text: String) {
        adoc("$text x\n").assertNoStyle(TokenStyle.STRING)
        adoc("$text x\n").assertNoStyle(TokenStyle.KEYWORD)
        adoc("$text x\n").assertNoStyle(TokenStyle.TYPE)
    }

    @Test
    fun `a doubled run that closed a single mark opens no doubled mark`() {
        val doc = adoc("*C**) x** y\n")
        doc.assertExactly(TokenStyle.KEYWORD, "*C**")
        doc.assertUnstyled(") x** y")
    }
}
