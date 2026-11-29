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
    private fun place(marked: String) = renderPlace(marked, true).replace("\n", "\\n")

    private fun check(
        marked: String,
        expected: String,
    ) = assertEquals(expected, place(marked))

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
}
