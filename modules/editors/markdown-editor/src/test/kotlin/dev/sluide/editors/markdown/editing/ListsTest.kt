package dev.sluide.editors.markdown.editing

import dev.sluide.editors.markupediting.applied
import dev.sluide.editors.markupediting.case
import dev.sluide.editors.markupediting.parseMarked
import dev.sluide.textediting.IndentStyle
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals

internal class ListsTest {
    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("enter")
    fun `Enter continues the item`(
        input: String,
        expected: String,
    ) {
        val (text, selection) = parseMarked(input)
        val change = continueList(text, selection.start)
        assertEquals(expected, change?.let { applied(text, it) } ?: "null", "for: $input")
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("tab")
    fun `Tab indents the items`(
        input: String,
        expected: String,
    ) = indented(input, expected, outdent = false, IndentStyle.DEFAULT)

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("shiftTab")
    fun `Shift+Tab outdents the items`(
        input: String,
        expected: String,
    ) = indented(input, expected, outdent = true, IndentStyle.DEFAULT)

    @ParameterizedTest(name = "{0} -> {1} ({2})")
    @MethodSource("styles")
    fun `an item without a sibling above stays on Tab and an outdent without parent moves by the indent style`(
        input: String,
        expected: String,
        outdent: Boolean,
        style: IndentStyle,
    ) = indented(input, expected, outdent, style)

    private fun indented(
        input: String,
        expected: String,
        outdent: Boolean,
        style: IndentStyle,
    ) {
        val (text, selection) = parseMarked(input)
        val change = indentListItems(text, selection, outdent, style)
        assertEquals(expected, change?.let { applied(text, it) } ?: "null", "for: $input")
    }

    @Test
    fun `Enter edits only the lines that change`() {
        assertEquals(1, continueList("1. a\n3. b", 4)!!.edits.size)
        assertEquals(2, continueList("1. a\n2. b", 4)!!.edits.size)
    }

    companion object {
        @JvmStatic
        fun enter(): Stream<Arguments> =
            Stream.of(
                case("- a‸", "- a\n- ‸"),
                case("* a‸", "* a\n* ‸"),
                case("+ a‸", "+ a\n+ ‸"),
                case("1. a‸", "1. a\n2. ‸"),
                case("1) a‸", "1) a\n2) ‸"),
                case("9. a‸", "9. a\n10. ‸"),
                case("- [ ] a‸", "- [ ] a\n- [ ] ‸"),
                case("- [x] a‸", "- [x] a\n- [ ] ‸"),
                case("- [X] a‸", "- [X] a\n- [ ] ‸"),
                case("1. [x] a‸", "1. [x] a\n2. [ ] ‸"),
                case("> a‸", "> a\n> ‸"),
                case(">a‸", ">a\n>‸"),
                case("> > a‸", "> > a\n> > ‸"),
                case("> - a‸", "> - a\n> - ‸"),
                case("> 1. a‸\n> 2. b", "> 1. a\n> 2. ‸\n> 3. b"),
                case("  - a‸", "  - a\n  - ‸"),
                case("\t- a‸", "\t- a\n\t- ‸"),
                case("-   a‸", "-   a\n-   ‸"),
                case("- foo‸bar", "- foo\n- ‸bar"),
                case("- a‸\nx", "- a\n- ‸\nx"),
                case("- a\n  1. b‸", "- a\n  1. b\n  2. ‸"),
                case("- 日本‸", "- 日本\n- ‸"),
                case("- 🐱‸", "- 🐱\n- ‸"),
                // renumbering
                case("1. a‸\n2. b\n3. c", "1. a\n2. ‸\n3. b\n4. c"),
                case("1. a‸\n3. b", "1. a\n2. ‸\n3. b"),
                case("1. a‸\n2. b\n\ntext\n1. x", "1. a\n2. ‸\n3. b\n\ntext\n1. x"),
                case("1. a‸\n   - n\n2. b", "1. a\n2. ‸\n   - n\n3. b"),
                case("1. a‸\n   1. n\n2. b", "1. a\n2. ‸\n   1. n\n3. b"),
                case("1. a‸\n   cont\n2. b", "1. a\n2. ‸\n   cont\n3. b"),
                case("- p\n  1. a‸\n  2. b\n1. z", "- p\n  1. a\n  2. ‸\n  3. b\n1. z"),
                case("1. a‸\n\n2. b", "1. a\n2. ‸\n\n3. b"),
                case("1. a‸\n2) b", "1. a\n2. ‸\n2) b"),
                case("1. a‸\n- b", "1. a\n2. ‸\n- b"),
                case("1. a‸\n2. b\ntext\n3. c", "1. a\n2. ‸\n3. b\ntext\n3. c"),
                case("1. a‸\n  2. b\n2. c", "1. a\n2. ‸\n  2. b\n3. c"),
                case("1. a‸\n2. b\n\n\n3. c", "1. a\n2. ‸\n3. b\n\n\n4. c"),
                case("> 1. a‸\n1. b", "> 1. a\n> 2. ‸\n1. b"),
                // an empty item ends the list
                case("- a\n- ‸", "- a\n‸"),
                case("- ‸", "‸"),
                case("-‸", "‸"),
                case("1. ‸", "‸"),
                case("  - ‸", "‸"),
                case("- a\n  - ‸", "- a\n‸"),
                case("- [ ] ‸", "‸"),
                case("> ‸", "‸"),
                case(">‸", "‸"),
                case("> - ‸", "> ‸"),
                case("> 1. ‸", "> ‸"),
                case("> > ‸", "‸"),
                case("> ```\n> - a‸\n> ```", "null"),
                case("- ```js‸", "null"),
                case("1. a‸\n   ```\n2. x\n   ```\n2. b", "1. a\n2. ‸\n   ```\n2. x\n   ```\n3. b"),
                case("- ```\n  - a‸\n  ```", "null"),
                case("> ```\n> x\n> ```\n> - a‸", "> ```\n> x\n> ```\n> - a\n> - ‸"),
                case("- a\n- ‸\n- b", "- a\n‸\n- b"),
                // plain Enter
                case("plain‸", "null"),
                case("‸", "null"),
                case("a\n‸", "null"),
                case("‸- a", "null"),
                case("-‸ a", "null"),
                case("- ‸a", "null"),
                case("1.‸ a", "null"),
                case("> ‸a", "null"),
                case("  ‸- a", "null"),
                case("---‸", "null"),
                case("* * *‸", "null"),
                case("-a‸", "null"),
                case("-- a‸", "null"),
                case("1.a‸", "null"),
                // fenced code
                case("```\n- a‸\n```", "null"),
                case("~~~\n- a‸\n~~~", "null"),
                case("```js\n- a‸", "null"),
                case("````\n```\n- a‸", "null"),
                case("```\n~~~\n- a‸", "null"),
                case("```\n- a\n```\n- b‸", "```\n- a\n```\n- b\n- ‸"),
                case("~~~\n- a\n~~~\n- b‸", "~~~\n- a\n~~~\n- b\n- ‸"),
                case("````\n```\n````\n- b‸", "````\n```\n````\n- b\n- ‸"),
                case("```\n```\n- b‸", "```\n```\n- b\n- ‸"),
                case("``` x\n- a‸", "null"),
                case("~~~ a`b\n- x‸", "null"),
                case("```\n- a\n``` x\n- b‸", "null"),
                case("8. a‸\n9. b\n10. c", "8. a\n9. ‸\n10. b\n11. c"),
                case("9. a‸\n10. b", "9. a\n10. ‸\n11. b"),
                case("```a`b\n- a‸", "```a`b\n- a\n- ‸"),
            )

        @JvmStatic
        fun tab(): Stream<Arguments> =
            Stream.of(
                case("- a\n- b‸", "- a\n  - b‸"),
                case("1. a\n2. b‸", "1. a\n   1. b‸"),
                case("- a\n- b‸\n- c", "- a\n  - b‸\n- c"),
                case("* a\n+ b‸", "* a\n  + b‸"),
                case("10. a\n11. b‸", "10. a\n    1. b‸"),
                case("- a\n⟨- b\n- c⟩", "- a\n  ⟨- b\n  - c⟩"),
                case("- a\n- b‸\n  cont\n- c", "- a\n  - b‸\n    cont\n- c"),
                case("- a\n- b‸\n  - child\n- c", "- a\n  - b‸\n    - child\n- c"),
                case("- a\n- b‸\nlazy\n- c", "- a\n  - b‸\n  lazy\n- c"),
                case("- a\n- b‸\n\n  more\n- c", "- a\n  - b‸\n\n    more\n- c"),
                case("1. a\n2. b‸\n3. c", "1. a\n   1. b‸\n2. c"),
                case("1. a\n   1. x\n2. b‸", "1. a\n   1. x\n   2. b‸"),
                case("> - a\n> - b‸", "> - a\n>   - b‸"),
                case("- a\n- b‸\n- c\n\ntext", "- a\n  - b‸\n- c\n\ntext"),
                case("- a\n‸- b", "- a\n  ‸- b"),
                case("- a\n- ⟨b\nplain\n- c⟩", "- a\n  - ⟨b\n  plain\n  - c⟩"),
                case("⟨plain\n- b⟩", "⟨plain\n- b⟩"),
                case("plain‸", "null"),
                case("‸", "null"),
                case("text\n\n‸more", "null"),
                case("- a\n- 日本‸", "- a\n  - 日本‸"),
                case("- a\n\n\n- b‸", "- a\n\n\n  - b‸"),
                case("1. a\n\n\n2. b‸", "1. a\n\n\n   1. b‸"),
                case("-   a\n- b‸", "-   a\n    - b‸"),
                case("-\n- b‸", "-\n  - b‸"),
                case("- a\n  - b‸", "- a\n  - b‸"),
                case("- z\n\npara\n\n- b‸", "- z\n\npara\n\n- b‸"),
                case("- z\n\npara\n- b‸", "- z\n\npara\n- b‸"),
                case("Intro\n\nSteps:\n1. x\n2. y‸\n3. z", "Intro\n\nSteps:\n1. x\n   1. y‸\n2. z"),
                case("```\n- a\n- b‸\n```", "null"),
                case("1. a\n2. b‸\n```\ncode\n```", "1. a\n   1. b‸\n```\ncode\n```"),
                case("x\n```\n⟨- a\n```\n- b⟩", "null"),
                case("⟨x\n```\n- a⟩", "null"),
                case(
                    "1. a\n2. b‸\n3. c\n```\n9. f\n```\n4. d\n4. e",
                    "1. a\n   1. b‸\n2. c\n```\n9. f\n```\n4. d\n4. e",
                ),
                case("- z\n- ⟨a\n```\n- q\n```⟩", "- z\n  - ⟨a\n```\n- q\n```⟩"),
                case("- z\n```\n1. f\n```\n- b‸", "- z\n```\n1. f\n```\n- b‸"),
                case("- z\n   ```\n1. f\n   ```\n- b‸", "- z\n   ```\n1. f\n   ```\n  - b‸"),
                case("- a\n- b‸\n  ```\n- q\n  ```", "- a\n  - b‸\n    ```\n  - q\n    ```"),
                case("1. a\n2. b‸\n\n```\nx\n```\n\n1. y", "1. a\n   1. b‸\n\n```\nx\n```\n\n1. y"),
                case(
                    "1. a\n   1. x\n   2. y‸\n   3. z\n      ```\n- q\n      ```\n   4. w",
                    "1. a\n   1. x\n      1. y‸\n   2. z\n      ```\n- q\n      ```\n   3. w",
                ),
                case(
                    "1. a\n2. b‸\n3. c\n   ```\n9. f\n   ```\n4. d",
                    "1. a\n   1. b‸\n2. c\n   ```\n9. f\n   ```\n3. d",
                ),
                case(
                    "1. a\n   1. x\n   2. y‸\n   3. z\n```\n- q\n```\n   4. w",
                    "1. a\n   1. x\n      1. y‸\n   2. z\n```\n- q\n```\n   4. w",
                ),
                case(
                    "1. a\n2. b‸\n3. c\n```\n9. f\n```\n4. d",
                    "1. a\n   1. b‸\n2. c\n```\n9. f\n```\n4. d",
                ),
                case("~~~\n1. a\n2. b‸\n~~~", "null"),
                case("1. a\n2. b‸\n3. c\n   ```\n   9. q\n   ```", "1. a\n   1. b‸\n2. c\n   ```\n   9. q\n   ```"),
                case("1. a\n2. b‸\n3. c\n   ~~~\n   9. q\n   ~~~", "1. a\n   1. b‸\n2. c\n   ~~~\n   9. q\n   ~~~"),
                case("1. a\n2. b‸\n\n\n3. c", "1. a\n   1. b‸\n\n\n2. c"),
                case("1. a\n   1. x\n   2. y‸\n   3. z", "1. a\n   1. x\n      1. y‸\n   2. z"),
                case("1. a\n1. a2\n2. b‸", "1. a\n1. a2\n   1. b‸"),
                case("- z\nlazy\n- b‸", "- z\nlazy\n  - b‸"),
                case("- a\n- b‸\n\n\n  more", "- a\n  - b‸\n\n\n    more"),
                case("- a\n- b‸\nlazy\n\n- c", "- a\n  - b‸\n  lazy\n\n- c"),
                case("1. a\n   1. x\n   2. y‸\n2. b\n   5. n", "1. a\n   1. x\n      1. y‸\n2. b\n   5. n"),
                case("1. a\n2. b‸\n     7. deep\n3. c", "1. a\n   1. b‸\n        7. deep\n2. c"),
                case("1. a\n   1) x\n9. y‸", "1. a\n   1) x\n   9. y‸"),
                case("  1. x\n  2. y‸\n  3. z\nlazy\n  4. w", "  1. x\n     1. y‸\n  2. z\nlazy\n  3. w"),
                case("3. a‸", "3. a‸"),
                case("1. a\n2. b‸\n\ntext\n\n1. s\n1. s2", "1. a\n   1. b‸\n\ntext\n\n1. s\n1. s2"),
                case("1. a\n   - x\n2. b‸", "1. a\n   - x\n   2. b‸"),
                case("para\n- a\n- b‸", "para\n- a\n  - b‸"),
                case("- a\n  - b\n  - c‸", "- a\n  - b\n    - c‸"),
            )

        @JvmStatic
        fun shiftTab(): Stream<Arguments> =
            Stream.of(
                case("- a\n  - b‸", "- a\n- b‸"),
                case("- a\n    - b‸", "- a\n- b‸"),
                case("1. a\n   1. b‸\n2. c", "1. a\n2. b‸\n3. c"),
                case("1. a\n   1. x\n   2. y‸\n   3. z", "1. a\n   1. x\n2. y‸\n   1. z"),
                case("- a\n  - b‸\n    - c", "- a\n- b‸\n  - c"),
                case("- a\n  - b‸\n    cont", "- a\n- b‸\n  cont"),
                case("- a‸", "- a‸"),
                case("  - a‸", "- a‸"),
                case("\t- a‸", "- a‸"),
                case("- a\n  - ⟨b\n  - c⟩", "- a\n- ⟨b\n- c⟩"),
                case("> - a\n>   - b‸", "> - a\n> - b‸"),
                case("- a\n  - b‸\n\n    more", "- a\n- b‸\n\n  more"),
                case("1. a\n   - b‸", "1. a\n- b‸"),
                case("plain‸", "null"),
                case("   x‸", "null"),
                case("- a\n      - b‸", "- a\n- b‸"),
                case("- a\n  - b\n    - c‸", "- a\n  - b\n  - c‸"),
                case("- a\n  - b‸\n      cont", "- a\n- b‸\n    cont"),
                case("  3. a‸", "3. a‸"),
                case("1. z\n   7. q\n\npara\n    3. r‸", "1. z\n   7. q\n\npara\n3. r‸"),
                case("1. a\n  2. b‸\n\n  more\n9. c", "1. a\n2. b‸\n\n  more\n3. c"),
                case("- a\n  - b‸\nlazy\n- c", "- a\n- b‸\nlazy\n- c"),
                case("1. a\n   1. b‸\n      ```\n      7. x\n      ```", "1. a\n2. b‸\n   ```\n   7. x\n   ```"),
                case(
                    "1. a\n   1. b‸\n      ```\n      c\n      ```\n      5. q",
                    "1. a\n2. b‸\n   ```\n   c\n   ```\n   5. q",
                ),
                case("1. a\n   1. b‸\n      ~~~\n      7. x\n      ~~~", "1. a\n2. b‸\n   ~~~\n   7. x\n   ~~~"),
                case("1. a\n  1. b‸\n  2. c\n  cont\n  3. d", "1. a\n2. b‸\n  1. c\n  cont\n  2. d"),
                case("text\n\n  3. a‸", "text\n\n3. a‸"),
                case("1. z\n   7. q\n\npara\n\n    3. r‸", "1. z\n   7. q\n\npara\n\n3. r‸"),
            )

        @JvmStatic
        fun styles(): Stream<Arguments> =
            Stream.of(
                Arguments.of("- a‸", "- a‸", false, IndentStyle(useTabs = false, size = 2)),
                Arguments.of("- a‸", "- a‸", false, IndentStyle.DEFAULT),
                Arguments.of("- a‸", "- a‸", false, IndentStyle(useTabs = true, size = 4)),
                Arguments.of("\t- a‸", "- a‸", true, IndentStyle(useTabs = true, size = 4)),
                Arguments.of("    - a‸", "- a‸", true, IndentStyle.DEFAULT),
                Arguments.of("      - a‸", "  - a‸", true, IndentStyle.DEFAULT),
                Arguments.of("- a\n- b‸", "- a\n  - b‸", false, IndentStyle(useTabs = true, size = 4)),
                Arguments.of("  - a‸", "- a‸", true, IndentStyle(useTabs = false, size = 4)),
                Arguments.of("    - a‸", "  - a‸", true, IndentStyle(useTabs = false, size = 2, tabWidth = 8)),
                Arguments.of("      - a‸", "- a‸", true, IndentStyle(useTabs = true, size = 2, tabWidth = 8)),
                Arguments.of("\t\t- a‸", "\t- a‸", true, IndentStyle(useTabs = true, size = 4)),
            )
    }
}
