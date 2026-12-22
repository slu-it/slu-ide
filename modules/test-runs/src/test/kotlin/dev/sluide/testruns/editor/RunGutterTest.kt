package dev.sluide.testruns.editor

import org.junit.jupiter.api.Test
import java.lang.ref.WeakReference
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The ▶ column as far as it needs no scene: added once, and when its rows are made again. */
class RunGutterTest {
    private data class Mark(
        val name: String,
    )

    private val marks = RunMarks<Mark>()
    private val editor = FakeGutterEditor()

    private fun gutter(of: FakeGutterEditor = editor) = RunGutter(of, marks, Mark::name) { _, _ -> }

    @Test
    fun `an editor gets one 16 px column, empty while nothing is marked, and the stylesheet until closed`() {
        val gutter = gutter()

        assertEquals(listOf(16.0), editor.columnWidths)
        assertNull(editor.gutterColumns.single()(3))
        assertEquals(listOf("run-gutter.css"), editor.stylesheets.map { it.substringAfterLast('/') })
        gutter.close()
        assertEquals(emptyList(), editor.stylesheets)
    }

    @Test
    fun `the rows are made again only when the mark of a shown line changed`() {
        gutter()

        marks.marks = mapOf(5 to Mark("a"))
        assertEquals(1, editor.gutterRefreshes)
        marks.marks = mapOf(5 to Mark("a"))
        assertEquals(1, editor.gutterRefreshes, "an equal answer")
        marks.marks = mapOf(5 to Mark("a"), 50 to Mark("b"))
        assertEquals(1, editor.gutterRefreshes, "a change on a line not shown")
        marks.marks = mapOf(5 to Mark("c"), 50 to Mark("b"))
        assertEquals(2, editor.gutterRefreshes, "another mark on a shown line")
        editor.shownLines = 60..80
        marks.marks = emptyMap()
        assertEquals(2, editor.gutterRefreshes, "no mark on the shown lines either way")
    }

    @Test
    fun `the rows are made again when the mark of a shown line disappears`() {
        gutter()
        marks.marks = mapOf(5 to Mark("a"))

        marks.marks = emptyMap()

        assertEquals(2, editor.gutterRefreshes)
    }

    @Test
    fun `a closed gutter follows the marks no more`() {
        gutter().close()

        marks.marks = mapOf(5 to Mark("a"))

        assertEquals(0, editor.gutterRefreshes)
    }

    @Test
    fun `the marks do not keep the editor of their gutter alive`() {
        val disposed = disposedEditor()

        // Poll with a deadline: one System.gc() is only a request.
        val deadline = System.nanoTime() + 5_000_000_000
        while (disposed.get() != null && System.nanoTime() < deadline) {
            System.gc()
            Thread.sleep(10)
        }
        assertNull(disposed.get(), "the editor still reachable from the marks")
        // The marks may outlive the editor: a later change finds none and does nothing.
        marks.marks = mapOf(6 to Mark("b"))
    }

    /** An editor with a gutter that was not closed, referenced by nothing here but weakly. */
    private fun disposedEditor(): WeakReference<FakeGutterEditor> {
        val editor = FakeGutterEditor()
        gutter(editor)
        marks.marks = mapOf(5 to Mark("a"))
        return WeakReference(editor)
    }
}
