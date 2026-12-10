package dev.sluide.editors.asciidoc.editing

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * The edges of [AsciidocWordCounter]'s rules (`AsciidocWordCounterTest` has the constructs): where a delimiter, a
 * title, an entry or a macro begins and ends. A line `:a: b` after a line shows whether the line before left a block
 * start: it is no words as an entry, two as text.
 */
class AsciidocWordCounterEdgesTest {
    private fun check(vararg cases: Pair<String, Int>) {
        for ((text, expected) in cases) assertEquals(expected, AsciidocWordCounter.words(text), text)
    }

    @Test
    fun `a block delimiter has its full length`() {
        check(
            "x\n\n---\ncode here\n---" to 3,
            "+++\nmore text\n+++" to 2,
            "-x\nword" to 2,
            "|==\n2+|a" to 2,
            "|=x=\n2+|a" to 3,
            "!===\n2+!a\n!===" to 1,
            "!==\n2+!a" to 2,
        )
        for (c in "=*_") {
            check(
                "$c$c$c\n:a: b" to 2,
                "$c$c$c$c\n:a: b" to 0,
            )
        }
        check(
            ",===\n:a: b" to 0,
            ",==\n:a: b" to 2,
            ":===\n:a: b" to 0,
            ":==\n:a: b" to 2,
            "x===\n:a: b" to 3,
            "a-\n:a: b" to 3,
            "--x\n:a: b" to 3,
        )
    }

    @Test
    fun `a fence is three backticks without backticks in its info string`() {
        check(
            "``\nword" to 1,
            "``\n:a: b" to 2,
            "```a`b\n:a: b" to 4,
            "x\n```" to 1,
            "```\ncode\nxyz\n```\nafter" to 1,
            "```a`b\nword" to 3,
            "````\nx\n````" to 1,
            "```\ncode\n````\nmore\n```\nafter\n```\nlast" to 1,
            "```\ncode\n``\nmore\n```\nafter" to 1,
            "``` \ncode\n```\nafter" to 1,
            "```kotlin\nx\n```kotlin\ny\n```\nz" to 1,
        )
    }

    @Test
    fun `a block comment closes with a line of its own length`() {
        check(
            "///\n:a: b" to 2,
            "//\n:a: b" to 0,
            "//x\n:a: b" to 0,
            "////\n// inner\n////\nafter" to 1,
            "/////\nx\n////\ny\n/////\nz" to 1,
            "keep\n\n///\nword" to 2,
            "keep\n//\nx" to 2,
            "////\nx\n////\n:a: b" to 0,
        )
    }

    @Test
    fun `a verbatim paragraph ends at the first blank line`() {
        check(
            "[source]\ncode\n  \nafter" to 1,
            "[source]\nl1\nl2\n\nafter" to 1,
            "[source]\r\ncode\r\n\r\nafter" to 1,
            "[source]\ncode" to 0,
            "[source]\ncode\n\nword\n\nmore" to 2,
        )
    }

    @Test
    fun `a verbatim attribute line applies to the next block only`() {
        check(
            "[source]\n====\nword" to 1,
            "[source]\n```\ncode\n```\nword" to 1,
            "[source]\n== Title\nafter" to 2,
            "[source]\nTitle\n-----\nafter" to 2,
            "[source]\n[x]\ncode\n\nafter" to 1,
        )
    }

    @Test
    fun `these styles make the next paragraph no words, others do not`() {
        for (style in listOf("source", "listing", "literal", "pass", "stem", "latexmath", "asciimath", "comment")) {
            check("[$style]\ncode\n\nafter" to 1)
        }
        check(
            "[plantuml]\ncode\n\nafter" to 1,
            "[mermaid]\ncode\n\nafter" to 1,
            "[listing#id]\ncode\n\nafter" to 1,
            "[listing.role]\ncode\n\nafter" to 1,
            "[listing%opt]\ncode\n\nafter" to 1,
            "[ source ]\ncode\n\nafter" to 1,
            "[,java]\ncode\n\nafter" to 1,
            "[quote,Author]\ntext\n\nafter" to 2,
            "[sourcex]\ntext" to 1,
            "[]\ntext" to 1,
            "para\n[quote]\n:a: b" to 1,
        )
    }

    @Test
    fun `table lines are cells split at their separators`() {
        check(
            "|===\n/// x\n|===" to 1,
            "|===\n//x\n|===" to 0,
            "|===\n|a |b" to 2,
            "|===\nx2+|a\n|===" to 2,
            "|===\n 2+|a\n|===" to 1,
            "|===\n|a 2+|b\n|===" to 2,
            "|===\n|x a|y\n|===" to 2,
            "|===\n|it is all|next\n|===" to 4,
            "|===\n|Version 2|x\n|===" to 3,
            "|===\n|a 2.3+|b\n|===" to 2,
            "|===\n|a .3+|b\n|===" to 2,
            "|===\n|a <.>m|b\n|===" to 2,
            "|===\n|a .^|b\n|===" to 2,
            "|===\n|a ^|b\n|===" to 2,
            "|===\n|a >|b\n|===" to 2,
            "|===\n|a x|b\n|===" to 2,
            "|===\n|a 2*|b\n|===" to 2,
            "|===\n|a 3|b\n|===" to 3,
            "|===\n|a 2.|b\n|===" to 3,
            "|===\n|a ab|b\n|===" to 3,
            "|===\n3|a\n|===" to 2,
            "|===\n2+{|y\n|===" to 2,
            "some longer text\n----\ncode\n----\n:a: b" to 3,
            "some longer text\n```\ncode\n```\n:a: b" to 3,
            "|===\n|x/2+|c\n|===" to 3,
            "|===\n|a 2*|b\n|===" to 2,
            "|===\n|a 2m|b\n|===" to 3,
            "|===\n|a <^m|b\n|===" to 3,
            "|===\n|a <mz|b\n|===" to 3,
            "|===\n|a <.mz|b\n|===" to 3,
            "|===\n|a .+m|b\n|===" to 3,
            "|===\n|a +m|b\n|===" to 3,
            "|===\n|a *m|b\n|===" to 3,
            "|===\n|a z|b\n|===" to 2,
            "|===\n|a 2+^m|b\n|===" to 2,
            "|===\n|a ^.>m|b\n|===" to 2,
            "|===\n|a .^m|b\n|===" to 2,
            "|===\n|a <m|b\n|===" to 2,
            "|===\n|a 2.+|b\n|===" to 2,
            "|===\n|a\t2+|b\n|===" to 2,
            "|===\n|a .m|b\n|===" to 3,
            "|===\n2.3+^.>a|x\n|===" to 1,
            "|===\na|text\n|===" to 1,
            "|===\n|a\n|b\n|===" to 2,
            "|===\nab\n|cd\n|===" to 2,
            "|===\n|a\n|====\n|b\n|===" to 2,
        )
    }

    @Test
    fun `a section title ends the document header only when it is the first block`() {
        check(
            "= T\nAuthor Name\n:a: b" to 1,
            "= T\n.Title-ish author\n\nbody" to 2,
            "= T\nA\n:-a: b\n\nbody" to 4,
            "= T\n:-a: b\n\nbody" to 2,
            "= T\nXa: b\nR\nafter\n\nbody" to 3,
            "= T\n:a: b \\\ncont\nAuthor\nrev\nafter\n\nbody" to 3,
            "= T\nA\nRev line\n\nbody" to 2,
            "= T\nA\nB\n:a: b" to 1,
            "= T\nA\nB\nC\n:a: b" to 4,
            "= T\nJohn Doe <john@example.org>\nv1.0, 2020-01-01: Draft\n\nbody" to 2,
            "= T\n:a: b\nAuthor\n// c\n:c: d\nRev\nafter\n:e: f" to 4,
            "= T\n\nX\n:a: b" to 4,
            "== S\nAuthor Name\n:a: b" to 5,
            "# T\nX\n:a: b" to 4,
            "# T\n:a: b" to 1,
            ":a: b\n-----" to 0,
            "~~~~\n~~~~\n:a: b" to 2,
            "para\n\nTitle\n=====\nAuthor\n:a: b" to 5,
            "para\n\n= T\nX\n:a: b" to 5,
            "Title\n=====\nAuthor\n:a: b" to 1,
            "Title\n-----\nAuthor\n:a: b" to 4,
            ":x: y\n// c\nifdef::a[]\n\n= T\nX\n:a: b" to 1,
        )
    }

    @Test
    fun `every block but entries, comments and directives is content before a title`() {
        val title = "= T\nX\n:a: b"
        check(
            "----\ncode\n----\n\n$title" to 4,
            "====\n\n$title" to 4,
            "```\nc\n```\n\n$title" to 4,
            "[source]\ncode\n\n$title" to 4,
            "== S\n\n$title" to 5,
            "'''\n\n$title" to 4,
            "image::a.png[]\n\n$title" to 4,
            "Title\n-----\n\n$title" to 5,
            "text\n\n$title" to 5,
        )
    }

    @Test
    fun `a break line is three quotes or three angle brackets`() {
        check(
            "''\n:a: b" to 2,
            "'''\n:a: b" to 0,
            "<<<\n:a: b" to 0,
            "<<\n:a: b" to 2,
            "<<<<\n:a: b" to 2,
            "a\n\n''\n:a: b" to 3,
            "a\n\n'''\n:a: b" to 1,
            "a\n\n<<<\n:a: b" to 1,
            "a\n\n<<\n:a: b" to 3,
        )
    }

    @Test
    fun `a block title needs text right after its dot`() {
        check(
            "keep\n\n." to 1,
            "." to 0,
            ". item" to 1,
            ".x" to 1,
            "..x" to 1,
            ".x\n:a: b" to 1,
            ". x\n:a: b" to 3,
            "..x\n:a: b" to 3,
        )
    }

    @Test
    fun `a block macro has a target and brackets without a blank between`() {
        check(
            "image:: text" to 2,
            "image::target" to 2,
            "image::a b[c]" to 4,
            "images::x[alt]" to 0,
            "imag::x[alt]" to 0,
            "::x[y]" to 2,
            "image::p.png[alt text]" to 2,
            "image::p.png[a,b] trailing" to 1,
            "image::p.png[alt] trailing" to 1,
            "image::p.png[a" to 1,
            "include::x" to 2,
            "include::x[y]" to 0,
            "[a]b" to 2,
        )
    }

    @Test
    fun `an attribute entry has a valid name, a colon and a blank or the end`() {
        check(
            ":a b: c" to 0,
            ":a.b: c" to 0,
            ":a:b" to 2,
            ":a:" to 0,
            ":a:\tb" to 0,
            ":-a: b" to 2,
            ":a-b: c" to 0,
            ":_x: y" to 0,
            ":9a: b" to 0,
            ":!: x" to 1,
            ":a!b: c" to 0,
            ":a. x" to 2,
            ":" to 0,
            ":!" to 0,
            ":a" to 1,
        )
    }

    @Test
    fun `an attribute value goes on while a line ends with a blank and a backslash or plus`() {
        check(
            ":a: x +\ny\nz" to 1,
            ":a: x\\\ny" to 1,
            ":a: x \\\n\nz" to 1,
            ":a: x \\\ny \\\nz\nw" to 1,
            ":a: x \\" to 0,
            ":a: x y\nz" to 1,
            "= T\n:a: x \\\n\nX\n:b: y" to 4,
            ":a: \\\nnext line\n\nw" to 1,
        )
    }

    @Test
    fun `a lone plus ends the list continuation and the paragraph`() {
        check(
            "text\n+\n:a: b" to 1,
            "a\n  +\n:a: b" to 1,
            "++\n:a: b" to 2,
            "  term:: def" to 2,
            "a\n  b" to 2,
            "keep\n\n  literal one\nplain two\n\nmore" to 2,
            "  x" to 0,
            "\tx" to 0,
        )
    }

    @Test
    fun `an admonition label is at the start of a paragraph and followed by a blank`() {
        for (label in listOf("NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION")) check("$label: x" to 1)
        check(
            "NOTE:text" to 2,
            "NOTE:" to 1,
            "NOTE: " to 1,
            "NOTE:\ttext" to 1,
            "a\nNOTE: x" to 3,
            "<1>" to 1,
            "<1" to 1,
            "<.> x" to 1,
            "<a> x" to 2,
            "NOTES x" to 2,
            "x1> y" to 2,
        )
    }

    @Test
    fun `inline escapes, references, anchors and cross references have exact ends`() {
        check(
            "a\\*b" to 2,
            "a\\bc" to 1,
            "a{b" to 2,
            "a[[x]]b" to 2,
            "a[#x]b" to 3,
            "a<<id,b>>c" to 3,
            "a<<b" to 2,
            "<<a b,c>>" to 1,
            "x [#a b] y" to 4,
            "x [[a]" to 2,
            "a\\" to 1,
            "x{a-b_c1}y" to 2,
            "{a" to 1,
            "{}x" to 1,
            "x [[a] y" to 3,
            "x [[id, Ref Text]]" to 1,
            "x [#a" to 2,
            "x [.a b]" to 3,
            "a[b]c" to 3,
            "a[" to 1,
            "x [.big]b" to 3,
            "<<id" to 1,
            "<< x,y>>" to 2,
            "<<id>" to 1,
            "<<" to 0,
            "a <<" to 1,
            "<<a<b>>" to 2,
            "a <" to 1,
            "a <b" to 2,
            "<<a b" to 2,
            "<<id," to 1,
            "<<id>>x" to 1,
        )
    }

    @Test
    fun `a URL and a macro target end at their delimiters`() {
        check(
            "http://" to 1,
            "http://a" to 0,
            "see https://" to 2,
            "http://a<b>" to 1,
            "http://a>x" to 1,
            "kbd:[Ctrl+C]" to 2,
            "see image::x.png[a b]" to 3,
            "xlink:y" to 2,
            "alink:x[y]" to 3,
            "link:a b" to 3,
            "link:a" to 2,
            "a footnote:[note text] b" to 4,
            "link:x[y]" to 1,
            "link:x[a" to 1,
            "https://e.org[a" to 1,
            "link:x[a link:x[b" to 2,
            "link:x.html[label,window=_blank]" to 1,
            "image:x.png[two words,20]" to 2,
            "mailto:a@b.c[Me,Subject]" to 1,
            "link:x[a,b]" to 2,
            "link:x[window=_blank]" to 0,
            "link:x[a b,c d,role=x]" to 2,
            "link:x[a=b,c]" to 0,
            "https://e.org[a b,role=x]" to 2,
            "stem:[x^2^]" to 1,
            "pass:[abc]" to 1,
            "link[x]" to 2,
        )
    }

    @Test
    fun `a mark pairs only within its paragraph, list item, cell or title, any other is text that ends the word`() {
        check(
            "a*b" to 2,
            "snake_case_name" to 3,
            "a_b_c" to 3,
            "`code`s" to 2,
            "**bold**ing" to 1,
            "*bold*ing" to 2,
            "a__b" to 2,
            "foo__bar" to 2,
            "a**b" to 2,
            "a*#b" to 2,
            "a***b" to 2,
            "2^10" to 2,
            "x~y" to 2,
            "x^2^y" to 1,
            "x~2~y" to 1,
            "a~b c~d" to 4,
            "x^ y^" to 2,
            "x**a**" to 1,
            "a^^b" to 2,
            "x~~y" to 2,
            "^^" to 0,
            "**a\nb**c" to 2,
            "**a\n\nb**c" to 3,
            "*a* [[id]]b" to 2,
            "x**y\nz**w" to 2,
            "un__der\nline__s" to 2,
            "\"a**b\n".repeat(4) to 4,
            "term::\n  a**b\n  c**d" to 3,
            "* a**b\n* c**d" to 4,
            ". a**b\n. c**d" to 4,
            "* a**b\nc**d" to 2,
            "* a**b\n  c**d" to 2,
            "* a\nb**c\n* d**e" to 5,
            "x**y\n* z**w" to 2,
            "* a**b\n\nx**y\n* z**w" to 4,
            "* a\n+\nb**c\n* d**e" to 5,
            "* a\n+\nb\n\nc**d\n* e**f" to 4,
            "a**b:: c**d" to 4,
            "a**b::\nc**d" to 4,
            "term**x;; c**d" to 4,
            "a:: b**c\nd**e:: f" to 6,
            "a:: b**c\n* d**e" to 5,
            "x**y\na:: b**z" to 3,
            "* a**b:: c**d" to 2,
            "<1> a**b\n<2> c**d" to 4,
            "<.> a**b\n<.> c**d" to 4,
            "<1> a**b\nc**d" to 2,
            "<1>a**b\n<2>c**d" to 4,
            "x**y\n<1> z**w" to 3,
            "callout <1> a**b\n<2> c**d" to 5,
            "<.>\ta**b\n<.>\tc**d" to 4,
            "<.>a**b\n<.>c**d" to 2,
            "<> a**b\n<> c**d" to 2,
            "<.. a**b\n<.. c**d" to 2,
            "<" to 0,
            "x\n1. y" to 3,
            "x\na. y" to 3,
            "x\niv) y" to 3,
            "x\n* [x] y" to 3,
            "* a\n+\n--\nopen**a\n* inner**b\n--" to 3,
            "* a\n+\n====\nopen**a\n* inner**b\n====\n* c**d" to 5,
            "* a\n+\n--\nx\n--\npara**x\n* b**y" to 6,
            "* aaaaaa\n====\nx\n====\npara**x\n* b**y" to 4,
            "x\n+\n--\ny\n--\npara**x\n* b**y" to 4,
            "* a\n+\n--\nx\n--\n+\n--\ny**z\n* w**v\n--" to 4,
            "* a\n+\n====\n--\nx\n--\npara**x\n* b**y\n====" to 4,
            "* a\n+\n====\n--\nx\n--\n====\npara**x\n* b**y" to 6,
            "* a\n+\n--\nx\n+\ny**z\n* w**v\n--" to 4,
            "* a\n+\n====\nx\n====\n\npara**x\n* b**y" to 4,
            "* a\n+\n----\nx\n----\n\npara**x\n* b**y" to 3,
            "|===\n|a**b |c**d\n|===" to 4,
            "|===\n|a**b\nc**d |e\n|===" to 3,
            "long text a**b\n|===\nz**w|q\n|===" to 7,
            "== A**b\nc**d" to 4,
            ".Ti**tle\nc**d" to 4,
            "Ti**x\n-----\nc**d" to 4,
            "image::x.png[a**b]\nc**d" to 4,
            "+a+b" to 2,
            "x +a+ y" to 3,
        )
    }

    @Test
    fun `a role runs to the first closing bracket and goes with the mark after it if that pairs, else it is text`() {
        check(
            "x [.a [.b]#y# z" to 3,
            "x [.a[b]#y# z" to 3,
            "link:u[[.r]**b**" to 2,
            "a [.role]#mark#ed" to 4,
            "x [.a b]#y# z" to 3,
            "x [.r]^y z" to 4,
            "x [.r]^2^ y" to 3,
            "a[.r]**y**z" to 1,
            "x [.a][.b]#y# z" to 4,
            "x [.role] y" to 3,
            "x [.r]**y\nz** w" to 4,
            "x [.r]**y\n\nz** w" to 5,
            "* [.r]**y\n* z** w" to 4,
            "x [#a[b] y" to 4,
            "x [[a[b]] y" to 4,
        )
    }

    @Test
    fun `odd brackets, marks and cross references at the end of a line`() {
        check(
            "3*.5" to 2,
            "3.*5" to 2,
            "[[a]" to 1,
            "x [[a[]] y" to 3,
            "3***.5" to 2,
            "x [[a]" to 2,
            "<<a<>>" to 1,
            "<<a>b c" to 3,
            "https://a.org x=y] z" to 3,
        )
    }
}
