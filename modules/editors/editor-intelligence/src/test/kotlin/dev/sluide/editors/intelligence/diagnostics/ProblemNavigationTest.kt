package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.NEXT_PROBLEM_KEYS
import dev.sluide.editors.intelligence.PREVIOUS_PROBLEM_KEYS
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticSeverity
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Next and Previous Problem: the pure rule over the problems' starts, which diagnostics count as problems, and the
 * controller of one editor (caret moved, hover asked, the note when there is none, unconsumed without an owner).
 */
class ProblemNavigationTest {
    @ParameterizedTest(name = "{0}: from {1} {2} goes to {3}")
    @CsvSource(
        "'', 5, true, ",
        "'', 5, false, ",
        "'10', 0, true, 10",
        "'10', 20, true, 10",
        "'10', 10, true, 10",
        "'10', 0, false, 10",
        "'10', 20, false, 10",
        "'10 20 30', 0, true, 10",
        "'10 20 30', 15, true, 20",
        "'10 20 30', 30, true, 10",
        "'10 20 30', 35, true, 10",
        "'10 20 30', 20, true, 30",
        "'10 20 30', 35, false, 30",
        "'10 20 30', 25, false, 20",
        "'10 20 30', 20, false, 10",
        "'10 20 30', 10, false, 30",
        "'10 20 30', 5, false, 30",
    )
    fun `the next problem is the first start after the caret, else the first, and the previous mirrors it`(
        starts: String,
        caret: Int,
        forward: Boolean,
        expected: Int?,
    ) {
        val list = starts.split(' ').filter { it.isNotEmpty() }.map(String::toInt)
        assertEquals(expected, nextProblem(list, caret, forward))
    }

    private fun placed(
        start: Int,
        severity: DiagnosticSeverity?,
    ) = PlacedDiagnostic(
        Diagnostic(Range(Position(0, 0), Position(0, 0)), "m").apply { this.severity = severity },
        start,
        start + 1,
    )

    @Test
    fun `problems are errors and warnings, a diagnostic without severity an error, one stop per start, ascending`() {
        val diagnostics =
            listOf(
                placed(30, DiagnosticSeverity.Error),
                placed(5, DiagnosticSeverity.Information),
                placed(10, DiagnosticSeverity.Warning),
                placed(7, DiagnosticSeverity.Hint),
                placed(20, null),
                placed(10, DiagnosticSeverity.Error),
            )
        assertEquals(listOf(10, 20, 30), problemStarts(diagnostics))
    }

    private val editor = FakeCodeEditor(Path.of("a.json"), "x".repeat(40))
    private val notes = mutableListOf<Pair<Int, String>>()
    private val navigation = ProblemNavigation(editor) { offset, text -> notes += offset to text }
    private val handles = mutableListOf<AutoCloseable>()
    private val hovers = mutableListOf<Int>()

    @AfterEach
    fun close() {
        navigation.close()
        handles.forEach { it.close() }
    }

    private fun own(vararg diagnostics: PlacedDiagnostic) {
        handles += EditorDiagnostics.own(editor) { diagnostics.toList() }
        handles +=
            EditorDiagnostics.hover(editor) {
                hovers += it
                true
            }
    }

    @Test
    fun `next and previous move the caret to the problem and open the hover there`() {
        own(placed(10, DiagnosticSeverity.Error), placed(25, DiagnosticSeverity.Warning))
        editor.moveCaret(12)
        editor.caretMoves.clear()

        assertTrue(navigation.next())
        assertEquals(25, editor.caretOffset)
        assertEquals(listOf(25), editor.caretMoves)
        assertEquals(listOf(25), hovers)

        assertTrue(navigation.previous())
        assertEquals(10, editor.caretOffset)
        assertEquals(listOf(25, 10), hovers)
        assertEquals(emptyList(), notes)
    }

    @Test
    fun `without problems the key is consumed, the caret stays, nothing opens and a note says so`() {
        own(placed(10, DiagnosticSeverity.Information))
        editor.moveCaret(12)
        editor.caretMoves.clear()

        assertTrue(navigation.next())
        assertTrue(navigation.previous())
        assertEquals(emptyList(), editor.caretMoves)
        assertEquals(emptyList(), hovers)
        assertEquals(listOf(12 to "No problems shown in this file", 12 to "No problems shown in this file"), notes)
    }

    @Test
    fun `without an owner nothing is consumed or moved`() {
        editor.moveCaret(12)
        editor.caretMoves.clear()

        assertFalse(navigation.hasOwner)
        assertFalse(navigation.next())
        assertFalse(navigation.previous())
        assertFalse(editor.keyActions.getValue(NEXT_PROBLEM_KEYS)())
        assertFalse(editor.keyActions.getValue(PREVIOUS_PROBLEM_KEYS)())
        assertEquals(emptyList(), editor.caretMoves)
        assertEquals(emptyList(), notes)
        assertNull(EditorDiagnostics.ownerOf(editor))
    }

    @Test
    fun `an editor with an owner has navigation even while its owner shows nothing`() {
        own()
        assertTrue(navigation.hasOwner)
    }

    @Test
    fun `the editor's F2 and Shift+F2 are the navigation's, until it closes`() {
        own(placed(10, DiagnosticSeverity.Error))
        assertEquals(setOf(NEXT_PROBLEM_KEYS, PREVIOUS_PROBLEM_KEYS), editor.keyBindings.toSet())
        assertTrue(editor.keyActions.getValue(NEXT_PROBLEM_KEYS)())
        assertEquals(listOf(10), hovers)
        assertTrue(editor.keyActions.getValue(PREVIOUS_PROBLEM_KEYS)())
        assertEquals(listOf(10, 10), hovers)
        navigation.close()
        assertEquals(emptyList(), editor.keyBindings)
    }
}
