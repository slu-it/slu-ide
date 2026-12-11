package dev.sluide.editors.preview

import dev.sluide.editors.core.OffsetEdit
import javafx.event.EventType
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Which edit a click on a task box makes ([taskToggleEdit]), and the page's answer naming its line ([taskLineOf]). */
class PreviewTaskToggleTest {
    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '"',
        value = [
            "- [ ] a      | 2 | false | x",
            "- [x] a      | 2 | true  | ' '",
            "- [X] a      | 2 | true  | ' '",
            "* [*] a      | 2 | true  | ' '",
            "[ ] at start | 0 | false | x",
            "a\\n- [x]    | 4 | true  | ' '",
        ],
    )
    fun `an unchecked box gets an x, a checked one a space`(
        text: String,
        start: Int,
        checked: Boolean,
        flipped: String,
    ) {
        val source = text.replace("\\n", "\n")
        val box = TaskBox(start, start + 3, checked)

        assertEquals(OffsetEdit(start + 1, start + 2, flipped.trim('\'')), taskToggleEdit(true, source) { box })
    }

    @Test
    fun `a page that is not current flips nothing and asks for no box`() {
        var asked = false

        val edit =
            taskToggleEdit(false, "- [ ] a") {
                asked = true
                TaskBox(2, 5, false)
            }

        assertNull(edit)
        assertEquals(false, asked)
    }

    @Test
    fun `a line without a task item flips nothing`() {
        assertNull(taskToggleEdit(true, "- [ ] a") { null })
    }

    @ParameterizedTest
    @MethodSource("badBoxes")
    fun `a box that is not a bracket, one character and a bracket within the text flips nothing`(
        text: String,
        box: TaskBox,
    ) {
        assertNull(taskToggleEdit(true, text) { box })
    }

    @Test
    fun `the page's answer names a line only as a non-negative integer`() {
        assertEquals(3, taskLineOf(3))
        assertEquals(0, taskLineOf(0))
        assertNull(taskLineOf(-1))
        assertNull(taskLineOf(2.5))
        assertNull(taskLineOf("3"))
        assertNull(taskLineOf(null))
    }

    @ParameterizedTest
    @MethodSource("clicks")
    fun `only a click of the primary button, not moved since the press and without a modifier, is plain, its press too`(
        button: MouseButton,
        stillSincePress: Boolean,
        modifier: KeyCode?,
        plainClick: Boolean,
        plainPress: Boolean,
    ) {
        fun event(type: EventType<MouseEvent>) =
            MouseEvent(
                type,
                1.0,
                1.0,
                1.0,
                1.0,
                button,
                1,
                modifier == KeyCode.SHIFT,
                modifier == KeyCode.CONTROL,
                modifier == KeyCode.ALT,
                modifier == KeyCode.META,
                type == MouseEvent.MOUSE_PRESSED && button == MouseButton.PRIMARY,
                false,
                type == MouseEvent.MOUSE_PRESSED && button == MouseButton.SECONDARY,
                false,
                false,
                stillSincePress,
                null,
            )

        assertEquals(plainClick, isPlainClick(event(MouseEvent.MOUSE_CLICKED)), "the click")
        // A press is still since the press only as the second of a double-click (Scene.ClickGenerator).
        assertEquals(plainPress, isPlainPress(event(MouseEvent.MOUSE_PRESSED)), "the press")
    }

    companion object {
        @JvmStatic
        fun clicks() =
            listOf(
                Arguments.of(MouseButton.PRIMARY, true, null, true, true),
                Arguments.of(MouseButton.SECONDARY, true, null, false, false),
                Arguments.of(MouseButton.MIDDLE, true, null, false, false),
                Arguments.of(MouseButton.PRIMARY, false, null, false, true),
                Arguments.of(MouseButton.PRIMARY, true, KeyCode.SHIFT, false, false),
                Arguments.of(MouseButton.PRIMARY, true, KeyCode.CONTROL, false, false),
                Arguments.of(MouseButton.PRIMARY, true, KeyCode.ALT, false, false),
                Arguments.of(MouseButton.PRIMARY, true, KeyCode.META, false, false),
            )

        @JvmStatic
        fun badBoxes() =
            listOf(
                Arguments.of("[ ] a", TaskBox(-1, 2, false)),
                Arguments.of("- [ ", TaskBox(2, 5, false)),
                Arguments.of("- [xx] a", TaskBox(2, 6, true)),
                Arguments.of("- ( ] a", TaskBox(2, 5, false)),
                Arguments.of("- [ ) a", TaskBox(2, 5, false)),
            )
    }
}
