package dev.sluide.editors.markdown

import dev.sluide.editors.preview.TaskBox
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.assertEquals

class TaskBoxesTest {
    companion object {
        /** Text, line, and the box the click on that line flips (null: none). */
        @JvmStatic
        fun cases(): List<Arguments> =
            listOf(
                Arguments.of("- [ ] a", 0, TaskBox(2, 5, false)),
                Arguments.of("* [x] a", 0, TaskBox(2, 5, true)),
                Arguments.of("+ [X] a", 0, TaskBox(2, 5, true)),
                Arguments.of("1. [ ] a", 0, TaskBox(3, 6, false)),
                Arguments.of("2) [x] a", 0, TaskBox(3, 6, true)),
                Arguments.of("intro\n\n- [ ] a\n- [x] b\n", 3, TaskBox(17, 20, true)),
                Arguments.of("- [ ] a\n  - [x] b\n", 1, TaskBox(12, 15, true)),
                Arguments.of("- [ ] a\n  - [x] b\n", 0, TaskBox(2, 5, false)),
                Arguments.of("> - [ ] a\n", 0, TaskBox(4, 7, false)),
                Arguments.of("- [x] a\n  continues here\n", 0, TaskBox(2, 5, true)),
                Arguments.of("- [ ] a\n- [ ] b\n\n- [ ] c\n", 3, TaskBox(19, 22, false)),
                Arguments.of("---\ntitle: t\n---\n- [ ] a\n", 3, TaskBox(19, 22, false)),
                Arguments.of("-\t[ ] a", 0, TaskBox(2, 5, false)),
                Arguments.of("- \\[ ] a", 0, null),
                Arguments.of("- &#91; ] a", 0, null),
                Arguments.of("- [&#32;] a", 0, null),
                Arguments.of("- a\n", 0, null),
                Arguments.of("- [y] a\n", 0, null),
                Arguments.of("- [ ]\n", 0, null),
                Arguments.of("[ ] a\n", 0, null),
                Arguments.of("text [ ] a\n", 0, null),
                Arguments.of("```\n- [ ] a\n```\n", 1, null),
                Arguments.of("<li data-line=\"0\"><input type=\"checkbox\"></li>\n", 0, null),
                Arguments.of("- [ ] a\n", -1, null),
                Arguments.of("- [ ] a\n", 1, null),
                Arguments.of("- [ ] a\n", 99, null),
                Arguments.of("", 0, null),
            )
    }

    @ParameterizedTest
    @MethodSource("cases")
    fun `finds the box of the task item on the line`(
        text: String,
        line: Int,
        expected: TaskBox?,
    ) {
        assertEquals(expected, markdownTaskBox(text, line))
    }
}
