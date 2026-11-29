package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Duration

/** The place of completion in YAML; `‸` marks the caret, `\n` in a table row is a line break (see [renderPlace]). */
class CompletionPlacesYamlTest {
    private fun place(marked: String) = renderPlace(marked, true)

    private fun check(
        marked: String,
        expected: String,
    ) = assertEquals(unescape(expected), place(marked))

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """‸|«»;0 KEY - keys= q=false i=[]""",
            """ke‸|«ke»;0 KEY - keys= q=false i=[]""",
            """my ke‸|«my ke»;0 KEY - keys= q=false i=[]""",
            """a: 1\n‸|a: 1\n«»;0 KEY - keys=a q=false i=[]""",
            """a: 1\nke‸|a: 1\n«ke»;0 KEY - keys=a q=false i=[]""",
            """a: 1\r\n‸|a: 1\r\n«»;0 KEY - keys=a q=false i=[]""",
            """na‸me: 1\nb: 2|«name»: 1\nb: 2;0 KEY - keys=b q=false i=[]""",
            """a:\n  ‸|a:\n  «»;0 KEY a keys= q=false i=[  ]""",
            """a:\n  b: 1\n  ‸|a:\n  b: 1\n  «»;0 KEY a keys=b q=false i=[  ]""",
            """a:\n  b:\n    ‸|a:\n  b:\n    «»;0 KEY a/b keys= q=false i=[    ]""",
            """a:\n  b: 1\n‸|a:\n  b: 1\n«»;0 KEY - keys=a q=false i=[]""",
            """a:\n- x\n‸|a:\n- x\n«»;0 KEY - keys=a q=false i=[]""",
            """"na‸|«"na»;0 KEY - keys= q=true i=[]""",
            """'na‸'|«'na'»;0 KEY - keys= q=true i=[]""",
            """a: 1\n"k‸": 2|a: 1\n«"k"»: 2;0 KEY - keys=a q=true i=[]""",
            """"a #b‸|«"a #b»;0 KEY - keys= q=true i=[]""",
        ],
    )
    fun `finds the key being typed in a block mapping`(
        marked: String,
        expected: String,
    ) = check(marked, expected)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """key: ‸|key: «»;0 VALUE key keys= q=false i=[]""",
            """key: va‸|key: «va»;0 VALUE key keys= q=false i=[]""",
            """key: va‸lue|key: «value»;0 VALUE key keys= q=false i=[]""",
            """key: two wor‸|key: «two wor»;0 VALUE key keys= q=false i=[]""",
            """key: "va‸|key: «"va»;0 VALUE key keys= q=true i=[]""",
            """key: "va‸"|key: «"va"»;0 VALUE key keys= q=true i=[]""",
            """key: 'va‸|key: «'va»;0 VALUE key keys= q=true i=[]""",
            """"a b": va‸|"a b": «va»;0 VALUE a b keys= q=false i=[]""",
            """"a: b": va‸|"a: b": «va»;0 VALUE a: b keys= q=false i=[]""",
            """a:\n  key: ‸|a:\n  key: «»;0 VALUE a/key keys= q=false i=[  ]""",
            """a:\n  key:   ‸|a:\n  key:   «»;0 VALUE a/key keys= q=false i=[  ]""",
            """- name: va‸|- name: «va»;0 VALUE #0/name keys= q=false i=[  ]""",
            """key: it's‸|key: «it's»;0 VALUE key keys= q=false i=[]""",
            """key: "x # y‸|key: «"x # y»;0 VALUE key keys= q=true i=[]""",
        ],
    )
    fun `finds the value being typed after a key`(
        marked: String,
        expected: String,
    ) = check(marked, expected)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """- ‸|- «»;0 VALUE #0 keys= q=false i=[]""",
            """- a\n- ‸|- a\n- «»;0 VALUE #1 keys= q=false i=[]""",
            """- na‸|- «na»;0 KEY #0 keys= q=false i=[  ]""",
            """- "na‸|- «"na»;0 KEY #0 keys= q=true i=[  ]""",
            """- name: x\n  ‸|- name: x\n  «»;0 KEY #0 keys=name q=false i=[  ]""",
            """- name: x\n  ke‸|- name: x\n  «ke»;0 KEY #0 keys=name q=false i=[  ]""",
            """- name: x\n- ‸|- name: x\n- «»;0 VALUE #1 keys= q=false i=[]""",
            """items:\n  - ‸|items:\n  - «»;0 VALUE items/#0 keys= q=false i=[  ]""",
            """items:\n  - n‸|items:\n  - «n»;0 KEY items/#0 keys= q=false i=[    ]""",
            """- - ‸|- - «»;0 VALUE #0/#0 keys= q=false i=[  ]""",
            """- a: 1\n  b:\n    - ‸|- a: 1\n  b:\n    - «»;0 VALUE #0/b/#0 keys= q=false i=[    ]""",
        ],
    )
    fun `finds list items`(
        marked: String,
        expected: String,
    ) = check(marked, expected)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """{a: 1, ‸|{a: 1, «»;0 KEY - keys=a q=false i=[]""",
            """{a: 1, ‸}|{a: 1, «»};0 KEY - keys=a q=false i=[]""",
            """{a: 1, b‸}|{a: 1, «b»};0 KEY - keys=a q=false i=[]""",
            """{a: 1, "b‸|{a: 1, «"b»;0 KEY - keys=a q=true i=[]""",
            """{a: 1, ‸ b: 2}|{a: 1, «» b: 2};0 KEY - keys=a q=false i=[]""",
            """{a: ‸|{a: «»;0 VALUE a keys= q=false i=[]""",
            """{a: ‸}|{a: «»};0 VALUE a keys= q=false i=[]""",
            """{a: va‸}|{a: «va»};0 VALUE a keys= q=false i=[]""",
            """{"a":‸|{"a":«»;0 VALUE a keys= q=false i=[]""",
            """a: {b: 1, ‸|a: {b: 1, «»;0 KEY a keys=b q=false i=[]""",
            """a:\n  { b: 1,\n    ‸|a:\n  { b: 1,\n    «»;0 KEY a keys=b q=false i=[    ]""",
            """{a: 1, # c\n  ‸|{a: 1, # c\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """a: {b:\n  ‸|a: {b:\n  «»;0 VALUE a/b keys= q=false i=[  ]""",
            """[a, ‸|[a, «»;0 VALUE #1 keys= q=false i=[]""",
            """[‸|[«»;0 VALUE #0 keys= q=false i=[]""",
            """a: [‸|a: [«»;0 VALUE a/#0 keys= q=false i=[]""",
            """[a, b‸|[a, «b»;0 KEY #1 keys= q=false i=[]""",
            """{a: [1, ‸|{a: [1, «»;0 VALUE a/#1 keys= q=false i=[]""",
        ],
    )
    fun `finds places in flow collections`(
        marked: String,
        expected: String,
    ) = check(marked, expected)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """a: 1\n---\nb: 2\n‸|a: 1\n---\nb: 2\n«»;1 KEY - keys=b q=false i=[]""",
            """a: 1\n---\n‸|a: 1\n---\n«»;1 KEY - keys= q=false i=[]""",
            """a: 1\n‸\n---\nb: 2|a: 1\n«»\n---\nb: 2;0 KEY - keys=a q=false i=[]""",
            """a: 1\n---\nb: 2\n---\nke‸|a: 1\n---\nb: 2\n---\n«ke»;2 KEY - keys= q=false i=[]""",
            """---\n- ‸|---\n- «»;0 VALUE #0 keys= q=false i=[]""",
        ],
    )
    fun `finds the document`(
        marked: String,
        expected: String,
    ) = check(marked, expected)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """# c\n‸|# c\n«»;0 KEY - keys= q=false i=[]""",
            """a: 1 # c\n‸|a: 1 # c\n«»;0 KEY - keys=a q=false i=[]""",
            """# x‸|null""",
            """a: 1 # c ‸|null""",
            """a: 1 #‸|null""",
            """a: 1\n  # x‸|null""",
            """a: 'x # y' ‸|null""",
            """a: "x" ‸|null""",
            """a: x#y‸|a: «x#y»;0 VALUE a keys= q=false i=[]""",
        ],
    )
    fun `skips comments and takes a hash in a quoted string or a word for no comment`(
        marked: String,
        expected: String,
    ) = check(marked, expected)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """key:‸|null""",
            """-‸|null""",
            """---‸|null""",
            """...‸|null""",
            """a: >‸|null""",
            """a: &x ‸|null""",
            """a: *x‸|null""",
            """a: [x] ‸|null""",
            """"a" ‸|null""",
            """foo "bar‸|null""",
            """a: >\n  x\n  ‸|null""",
            """a: >\n  key: va‸|null""",
            """a: 1\n  ‸|null""",
            """- name: x\n‸|null""",
            """a:\n  - x\n  ‸|null""",
            """a: [1\nb: 2\n‸|null""",
            """? ‸|null""",
        ],
    )
    fun `gives no place where completion makes no sense or the text has no such place`(
        marked: String,
        expected: String,
    ) = check(marked, expected)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """a: 1\nke‸\nc: 2\nb: [1|a: 1\n«ke»\nc: 2\nb: [1;0 KEY - keys=a,b,c q=false i=[]""",
            """ke‸\n  - [ }|«ke»\n  - [ };0 KEY - keys= q=false i=[]""",
            """a: 1\nke‸ foo|a: 1\n«ke» foo;0 KEY - keys=a q=false i=[]""",
            """a: ‸\n  b: 1|a: «»\n  b: 1;0 VALUE a keys= q=false i=[]""",
        ],
    )
    fun `works in text that is broken behind the caret`(
        marked: String,
        expected: String,
    ) = check(marked, expected)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """-x‸|«-x»;0 KEY - keys= q=false i=[]""",
            """..‸|«..»;0 KEY - keys= q=false i=[]""",
            """---x‸|«---x»;0 KEY - keys= q=false i=[]""",
            """--- ‸|null""",
            """---\t‸|null""",
            """?x‸|«?x»;0 KEY - keys= q=false i=[]""",
            """?‸|null""",
            """? a‸|null""",
            """: ‸|null""",
            """a: b: c‸|a: «b: c»;0 VALUE a keys= q=false i=[]""",
            """a:\tva‸|null""",
            """a: b‸\n  c: 1|a: «b»\n  c: 1;0 VALUE a keys= q=false i=[]""",
            """key: "a\"b‸|key: «"a\"b»;0 VALUE key keys= q=true i=[]""",
            """key: 'it''s‸|key: «'it''s»;0 VALUE key keys= q=true i=[]""",
            """key: 'a''‸|key: «'a''»;0 VALUE key keys= q=true i=[]""",
            """key: 'a'‸|null""",
            """'a' ‸|null""",
            """"a ": va‸|"a ": «va»;0 VALUE a  keys= q=false i=[]""",
            """a: 1\nna‸:|a: 1\n«na»:;0 KEY - keys=a q=false i=[]""",
            """na‸ : 1|«na» : 1;0 KEY - keys= q=false i=[]""",
            """na‸\t: 1|«na»\t: 1;0 KEY - keys= q=false i=[]""",
            """na‸:b|«na»:b;0 KEY - keys= q=false i=[]""",
            """a: 1\r\nb: 2\r\n‸|a: 1\r\nb: 2\r\n«»;0 KEY - keys=a,b q=false i=[]""",
            """a:\r\n  b: 1\r\n  ‸|a:\r\n  b: 1\r\n  «»;0 KEY a keys=b q=false i=[  ]""",
            """{a: 1,\r\n  ‸|{a: 1,\r\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """a: b: c\nke‸|null""",
        ],
    )
    fun `reads the line before the caret exactly`(
        marked: String,
        expected: String,
    ) = check(marked, expected)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """{‸|{«»;0 KEY - keys= q=false i=[]""",
            """{b‸|{«b»;0 KEY - keys= q=false i=[]""",
            """[b‸|[«b»;0 KEY #0 keys= q=false i=[]""",
            """[a ‸|null""",
            """{a: 1 ‸|null""",
            """{a:‸|{a:«»;0 VALUE a keys= q=false i=[]""",
            """{a: "x‸, b: 1}|{a: «"x», b: 1};0 VALUE a keys= q=true i=[]""",
            """{na‸:}|{«na»:};0 KEY - keys= q=false i=[]""",
            """{na‸:, b: 1}|{«na»:, b: 1};0 KEY - keys=b q=false i=[]""",
            """["a‸|[«"a»;0 KEY #0 keys= q=true i=[]""",
            """{"a‸|{«"a»;0 KEY - keys= q=true i=[]""",
            """[a,"b‸|[a,«"b»;0 KEY #1 keys= q=true i=[]""",
            """{a:"b‸|{a:«"b»;0 VALUE a keys= q=true i=[]""",
            """a: {b: 1}\n‸|a: {b: 1}\n«»;0 KEY - keys=a q=false i=[]""",
            """a: [1, 2]\nke‸|a: [1, 2]\n«ke»;0 KEY - keys=a q=false i=[]""",
            """{a: 1,\n\n  ‸|{a: 1,\n\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{a: 1,\n\t‸|{a: 1,\n\t«»;0 KEY - keys=a q=false i=[\t]""",
            """{a: "x#y",\n  ‸|{a: "x#y",\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{a: x#y,\n  ‸|{a: x#y,\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{a: 1, # c "z\n  ‸|{a: 1, # c "z\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{"a #": 1,\n  ‸|{"a #": 1,\n  «»;0 KEY - keys=a # q=false i=[  ]""",
            """{a: 'it''s',\n  ‸|{a: 'it''s',\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{a: "x,\n  ‸|null""",
        ],
    )
    fun `finds more places in flow collections`(
        marked: String,
        expected: String,
    ) = check(marked, expected)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            """na‸ : 1\nb: 2|«na» : 1\nb: 2;0 KEY - keys=b q=false i=[]""",
            """na‸\t: 1\nb: 2|«na»\t: 1\nb: 2;0 KEY - keys=b q=false i=[]""",
            """na‸:\nb: 2|«na»:\nb: 2;0 KEY - keys=b q=false i=[]""",
            """na‸:\r\nb: 2|«na»:\r\nb: 2;0 KEY - keys=b q=false i=[]""",
            """na‸:b\nb: 2|«na»:b\nb: 2;0 KEY - keys=b q=false i=[]""",
            """key: "ab" ‸|null""",
            """key: "abc" ‸|null""",
            """key: 'ab' ‸|null""",
            """key: 'abc' ‸|null""",
            """key: "a\"b" ‸|null""",
            """key: "a\\" ‸|null""",
            """key: 'a''b' ‸|null""",
            """["x #y‸|[«"x #y»;0 KEY #0 keys= q=true i=[]""",
            """{"x #y‸|{«"x #y»;0 KEY - keys= q=true i=[]""",
            """[a,"x #y‸|[a,«"x #y»;0 KEY #1 keys= q=true i=[]""",
            """{a:"x #y‸|{a:«"x #y»;0 VALUE a keys= q=true i=[]""",
            """{a: "x #y‸|{a: «"x #y»;0 VALUE a keys= q=true i=[]""",
            """[a,\t"x #y‸|[a,\t«"x #y»;0 KEY #1 keys= q=true i=[]""",
            """{a: 'x # y',\n  ‸|{a: 'x # y',\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{a: 1,\t# c\n  ‸|{a: 1,\t# c\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{a: ["x#y"],\n  ‸|{a: ["x#y"],\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{a: {"x#y": 1},\n  ‸|{a: {"x#y": 1},\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{"a":"x#y",\n  ‸|{"a":"x#y",\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{a: [1,"x#y"],\n  ‸|{a: [1,"x#y"],\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{a: [1,\t"x#y"],\n  ‸|{a: [1,\t"x#y"],\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{a: it's, # c\n  ‸|{a: it's, # c\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """key: it's # c‸|null""",
            """key: 'a'' # c‸|key: «'a'' # c»;0 VALUE key keys= q=true i=[]""",
            """key: 'a''b' # c‸|null""",
            """{a: 1, #c\n  ‸|{a: 1, #c\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """key: 'a\' ‸|null""",
            """key: "a"" ‸|null""",
            """a:‸b|null""",
            """a:b‸|«a:b»;0 KEY - keys= q=false i=[]""",
            """a:b: va‸|a:b: «va»;0 VALUE a:b keys= q=false i=[]""",
            """key: "a"'‸|null""",
            """{a: 1,\n# c\n  ‸|{a: 1,\n# c\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """on: [pu‸|on: [«pu»;0 KEY on/#0 keys= q=false i=[]""",
            """on:\n  - pu‸|on:\n  - «pu»;0 KEY on/#0 keys= q=false i=[    ]""",
            """types: [op‸|types: [«op»;0 KEY types/#0 keys= q=false i=[]""",
            """{a: 'x #',\n  ‸|{a: 'x #',\n  «»;0 KEY - keys=a q=false i=[  ]""",
        ],
    )
    fun `reads keys, quotes and comments of flow context and key colons exactly`(
        marked: String,
        expected: String,
    ) = check(marked, expected)

    @Test
    fun `keeps the blanks behind the token`() {
        check("ke‸   ", "«ke»   ;0 KEY - keys= q=false i=[]")
    }

    @Test
    fun `a caret outside the text has no place`() {
        assertNull(CompletionPlaces.at("a: 1", 5, true, null))
        assertNull(CompletionPlaces.at("a: 1", -1, true, null))
    }

    @Test
    fun `refuses a nesting deeper than 200 and handles 8 MiB`() {
        val deep = "[".repeat(300)
        assertNull(CompletionPlaces.at(deep, deep.length, true, null))
        val text = "k: v\n".repeat(1_800_000)
        val found =
            assertTimeoutPreemptively(
                Duration.ofSeconds(30),
                ThrowingSupplier {
                    CompletionPlaces.at(text, text.length, true, null)
                },
            )
        assertEquals(setOf("k"), found?.presentKeys)
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            """‸|false""",
            """ke‸|false""",
            """a: ‸|false""",
            """- ‸|false""",
            """- na‸|false""",
            """a:\n  b: {x: 1}\n  ‸|false""",
            """a: [1, 2]\nb: ‸|false""",
            """a: [‸|true""",
            """a: {‸|true""",
            """a: {x: ‸|true""",
            """a: {x: 1, ‸|true""",
            """a: [b, ‸|true""",
            """a: [\n  b,\n  ‸|true""",
            """a: {x: [‸|true""",
            """a: {"k‸|true""",
        ],
    )
    fun `a place knows whether it stands in a flow collection`(
        marked: String,
        flow: Boolean,
    ) {
        val raw = unescape(marked)
        val caret = raw.indexOf('‸')
        val found = CompletionPlaces.at(raw.removeRange(caret, caret + 1), caret, true, null)
        assertEquals(flow, found?.flow, marked)
    }

    @Test
    fun `the replace range of the first line starts after a byte order mark`() {
        assertEquals(1, CompletionPlaces.at("\uFEFFna", 3, true, null)?.replaceStart)
        assertEquals(1, CompletionPlaces.at("\uFEFF", 1, true, null)?.replaceStart)
        // A caret in front of the mark starts where it is.
        assertEquals(0, CompletionPlaces.at("\uFEFFna", 0, true, null)?.replaceStart)
        assertEquals("\uFEFF«na»;0 KEY - keys= q=false i=[]", place("\uFEFFna‸"))
    }
}
