package dev.sluide.editors.core

import kotlin.test.Test
import kotlin.test.assertEquals

/** Which lines an edit of a text replaces ([LineEdit]), for marks of lines that follow edits. */
class LineEditTest {
    @Test
    fun `typing within a line edits that line`() {
        assertEquals(LineEdit(3, 1, 1), LineEdit.of(3, startsLine = false, endsLine = false, "", "x"))
        assertEquals(LineEdit(3, 1, 1), LineEdit.of(3, startsLine = true, endsLine = true, "", "x"))
        assertEquals(LineEdit(3, 1, 1), LineEdit.of(3, startsLine = true, endsLine = false, "a", ""))
        // At the end of the line, but not whole lines either.
        assertEquals(LineEdit(3, 1, 1), LineEdit.of(3, startsLine = false, endsLine = true, "a", ""))
        assertEquals(LineEdit(3, 1, 1), LineEdit.of(3, startsLine = false, endsLine = true, "", "x"))
    }

    @Test
    fun `a line break within a line splits it`() {
        assertEquals(LineEdit(3, 1, 2), LineEdit.of(3, startsLine = false, endsLine = false, "", "\n"))
        // Joining with the next line, which is not empty.
        assertEquals(LineEdit(3, 2, 1), LineEdit.of(3, startsLine = false, endsLine = false, "\n", ""))
    }

    @Test
    fun `whole lines leave the line they are next to alone`() {
        // Enter at the end of line 3, also with an indent.
        assertEquals(LineEdit(4, 0, 1), LineEdit.of(3, startsLine = false, endsLine = true, "", "\n"))
        assertEquals(LineEdit(4, 0, 1), LineEdit.of(3, startsLine = false, endsLine = true, "", "\n    "))
        // Enter at the start of line 3.
        assertEquals(LineEdit(3, 0, 1), LineEdit.of(3, startsLine = true, endsLine = false, "", "\n"))
        // Pasting two lines at the start of line 3; deleting line 3 with its line break.
        assertEquals(LineEdit(3, 0, 2), LineEdit.of(3, startsLine = true, endsLine = false, "", "a\nb\n"))
        assertEquals(LineEdit(3, 1, 0), LineEdit.of(3, startsLine = true, endsLine = false, "abc\n", ""))
        // Deleting line 4 from the end of line 3.
        assertEquals(LineEdit(4, 1, 0), LineEdit.of(3, startsLine = false, endsLine = true, "\nabc", ""))
    }

    @Test
    fun `an edit is found in the text before it`() {
        assertEquals(LineEdit(1, 1, 1), LineEdit.at("a\nbc\nd", 3, "c", "x"))
        assertEquals(LineEdit(2, 0, 1), LineEdit.at("a\nbc\nd", 4, "", "\nnew"))
        // Where the edit starts and ends decides whether it is whole lines: at the text's start and end, at line breaks.
        assertEquals(LineEdit(0, 0, 1), LineEdit.at("ab", 0, "", "x\n"))
        assertEquals(LineEdit(0, 1, 2), LineEdit.at("ab", 1, "", "x\n"))
        assertEquals(LineEdit(1, 0, 1), LineEdit.at("a\nb", 2, "", "x\n"))
        assertEquals(LineEdit(1, 1, 0), LineEdit.at("a\nb", 1, "\nb", ""))
        assertEquals(LineEdit(1, 1, 0), LineEdit.at("a\nb\nc", 1, "\nb", ""))
        assertEquals(LineEdit(0, 2, 1), LineEdit.at("a\nbc", 1, "\nb", ""))
        assertEquals(LineEdit(1, 1, 0), LineEdit.between("a\nb\nc", "a\nc"))
        assertEquals(null, LineEdit.between("a", "a"))
    }
}
