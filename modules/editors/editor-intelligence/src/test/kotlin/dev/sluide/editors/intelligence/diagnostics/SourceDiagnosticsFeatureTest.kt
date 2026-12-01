package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.OverlayEditor
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceSeverity
import dev.sluide.textediting.TextPosition
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What a diagnostics source adds to an editor and takes away again: the stylesheet, the editor's one gutter column
 * following the source's diagnostics, the registry's owner and hover. When it runs is `SourceDiagnosticsRunnerTest`'s,
 * the hover section in a shown editor `DiagnosticsUiTest`'s.
 */
class SourceDiagnosticsFeatureTest {
    private val editor = OverlayEditor(Path.of("/p/a.json"), "{}\n{}\n")
    private val tasks = ArrayDeque<Runnable>()
    private val feature = SourceDiagnosticsFeature(tasks::addLast, Runnable::run, { _, _ -> AutoCloseable {} })
    private val source =
        DiagnosticsSource { _, _, _ -> listOf(SourceDiagnostic(3, 4, SourceSeverity.ERROR, "m", "code")) }

    @Test
    fun `attaching shows the source's diagnostics with the stylesheet, the gutter, the registry and the hover`() {
        editor.shownLines = 1..1

        feature.attach(editor, "JSON", source)
        tasks.removeFirstOrNull()?.run()

        assertEquals(listOf(DIAGNOSTICS_CSS), editor.stylesheets)
        assertEquals(listOf(12.0), editor.gutterColumns.map { it.first })
        assertEquals(1, editor.gutterRefreshes, "the gutter marks line 1, the only one shown")
        assertEquals(listOf(3 to 4), EditorDiagnostics.ownerOf(editor)?.diagnostics()?.map { it.start to it.end })
        assertTrue(EditorDiagnostics.showHoverAt(editor, 0), "the hover has a provider")
    }

    @Test
    fun `closing takes everything away again`() {
        editor.shownLines = 0..1
        val handle = feature.attach(editor, "JSON", source)
        tasks.removeFirstOrNull()?.run()

        handle.close()

        assertEquals(emptyList(), editor.stylesheets)
        assertEquals(emptyList(), editor.layers[DIAGNOSTICS_LAYER])
        assertEquals(2, editor.gutterRefreshes, "the mark goes")
        assertNull(EditorDiagnostics.ownerOf(editor))
        assertFalse(EditorDiagnostics.showHoverAt(editor, 3))
        assertEquals(1, editor.subscribed, "only the gutter's change listener, which lives with the editor")
    }

    /** An editor that counts the reads of its whole text and finds lines without it, as the real one does. */
    private class CountingEditor(
        file: Path,
        text: String,
    ) : FakeCodeEditor(file, text) {
        var textReads = 0

        override val text: String
            get() {
                textReads++
                return currentText
            }

        override fun positionOf(offset: Int) = TextPosition.of(currentText, offset)
    }

    @Test
    fun `the gutter finds the lines of the findings without reading the whole text after a change`() {
        val counting = CountingEditor(Path.of("/p/a.json"), "{}\n{}\n")
        feature.attach(counting, "JSON", source)
        tasks.removeFirstOrNull()?.run()
        counting.textReads = 0

        counting.edit(3, 3, " ")
        gutterOf(counting).changed()

        assertEquals(0, counting.textReads)
    }

    @Test
    fun `a rename told to the handle analyses again with the new name`() {
        val asked = mutableListOf<Path>()
        val handle =
            feature.attach(editor, "JSON") { file, _, _ ->
                asked.add(file)
                emptyList()
            }
        tasks.removeFirstOrNull()?.run()

        editor.fileProperty.set(Path.of("/p/a.jsonc"))
        handle.fileChanged()
        tasks.removeFirstOrNull()?.run()

        assertEquals(listOf(Path.of("/p/a.json"), Path.of("/p/a.jsonc")), asked)
    }

    @Test
    fun `the registry's owner is the runner, which tells the versions`() {
        feature.attach(editor, "JSON", source)
        tasks.removeFirstOrNull()?.run()
        val owner = assertNotNull(EditorDiagnostics.ownerOf(editor) as? SourceDiagnosticsRunner)

        editor.edit(0, 0, " ")

        assertEquals(0, owner.analysedVersion)
        assertEquals(1, owner.version)
        assertSame(owner, EditorDiagnostics.ownerOf(editor))
    }
}
