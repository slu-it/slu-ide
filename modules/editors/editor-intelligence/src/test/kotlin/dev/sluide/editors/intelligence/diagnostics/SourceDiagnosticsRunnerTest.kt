package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.core.StyledRange
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.OverlayEditor
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceFix
import dev.sluide.editors.intelligence.SourceSeverity
import dev.sluide.editors.intelligence.binding.SourceRunner
import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/**
 * What of an editor's diagnostics source shows: its result, underlined and told to the gutter, following the edits until
 * the next one, gone on a rename, a failure or closing; the fixes at a place while the text is unchanged. When it runs
 * is `SourceRunnerTest`'s. The analysis, the hop back and the delays are run by hand, all on the test thread playing the
 * FX thread.
 */
class SourceDiagnosticsRunnerTest {
    private val file = Path.of("/p/a.json")
    private val editor = OverlayEditor(file, "0123456789")

    /** Analyses started and not yet run, results dispatched and not yet delivered, delays not yet ended. */
    private val tasks = ArrayDeque<Runnable>()
    private val results = ArrayDeque<Runnable>()
    private val delays = mutableListOf<Pair<Duration, () -> Unit>>()
    private var shown = 0

    /** What the source was asked: file, text and the run's cancel flag. */
    private val asked = mutableListOf<Triple<Path, String, () -> Boolean>>()
    private var answer: (String) -> List<SourceDiagnostic> = { emptyList() }
    private val source =
        DiagnosticsSource { path, text, cancelled ->
            asked += Triple(path, text, cancelled)
            answer(text)
        }

    private fun runner(on: OverlayEditor = editor) =
        SourceDiagnosticsRunner(on, "JSON", source, tasks::addLast, results::addLast, ::schedule) { shown++ }

    private fun schedule(
        delay: Duration,
        action: () -> Unit,
    ): AutoCloseable {
        val entry = delay to action
        delays += entry
        return AutoCloseable { delays.remove(entry) }
    }

    private fun analyze() = tasks.removeFirst().run()

    private fun deliver() = results.removeFirst().run()

    private fun finishRun() {
        analyze()
        deliver()
    }

    private fun endDelay() {
        val (_, action) = delays.single()
        delays.clear()
        action()
    }

    private fun warning(
        start: Int,
        end: Int,
    ) = SourceDiagnostic(start, end, SourceSeverity.WARNING, "m", "duplicate-key")

    private val underlines get() = editor.layers[DIAGNOSTICS_LAYER]

    private fun SourceDiagnosticsRunner.placed() = diagnostics().map { it.start to it.end }

    @Test
    fun `the first run starts at once on the editor's file and text, and its result shows`() {
        answer = { listOf(warning(2, 4)) }
        val runner = runner()
        assertEquals(1, tasks.size, "asked without a delay")
        assertEquals(emptyList(), delays)

        analyze()
        assertNull(underlines, "nothing before the result is back on the FX thread")
        assertEquals(emptyList(), runner.placed())
        deliver()

        assertEquals(listOf(file to "0123456789"), asked.map { it.first to it.second })
        assertEquals(listOf(StyledRange(2, 4, "diagnostic-warning")), underlines)
        assertEquals(listOf(2 to 4), runner.placed())
        assertEquals(1, shown, "the gutter is told")
        assertEquals(0, runner.analysedVersion)
    }

    @Test
    fun `a rename analyses again at once with the new name, and what showed goes`() {
        answer = { listOf(warning(2, 4)) }
        val runner = runner()
        finishRun()
        editor.edit(0, 0, "a")
        val renamed = Path.of("/p/a.jsonc")

        editor.fileProperty.set(renamed)
        runner.fileChanged()

        assertEquals(emptyList(), underlines)
        assertEquals(emptyList(), runner.placed())
        assertEquals(0, delays.size, "the change's delay is not needed any more")
        assertEquals(2, runner.version)
        analyze()
        assertEquals(renamed to "a0123456789", asked.last().first to asked.last().second)
        deliver()
        assertEquals(listOf(StyledRange(2, 4, "diagnostic-warning")), underlines)
        assertEquals(2, runner.analysedVersion)
    }

    @Test
    fun `a source that throws shows nothing, logged as the source's diagnostics, until it finds something again`() {
        answer = { listOf(warning(2, 4)) }
        val runner = runner()
        finishRun()
        answer = { error("cannot read") }
        editor.edit(0, 0, "x")
        endDelay()

        val log = LogCapture(SourceRunner::class.java.name).use { capture -> finishRun().let { capture.messages() } }

        assertEquals(emptyList(), underlines)
        assertEquals(emptyList(), runner.placed())
        assertTrue("JSON diagnostics" in log.single(), log.single())

        answer = { listOf(warning(1, 3)) }
        editor.edit(0, 0, "x")
        endDelay()
        finishRun()
        assertEquals(listOf(StyledRange(1, 3, "diagnostic-warning")), underlines)
    }

    @Test
    fun `while the next run is pending the diagnostics follow the edits, dropped where an edit touches them`() {
        answer = { listOf(warning(2, 4), warning(6, 8)) }
        val runner = runner()
        finishRun()

        editor.edit(5, 5, "XY")
        assertEquals(listOf(2 to 4, 8 to 10), runner.placed())
        assertEquals(listOf(8 to 10), runner.diagnostics().drop(1).map { it.ownStart to it.ownEnd })

        editor.edit(3, 3, "Z")
        assertEquals(listOf(9 to 11), runner.placed())
        assertEquals(1, editor.overlayCalls[DIAGNOSTICS_LAYER], "the editor's overlay follows by itself")

        answer = { listOf(warning(9, 11)) }
        endDelay()
        finishRun()
        assertEquals(1, editor.overlayCalls[DIAGNOSTICS_LAYER], "a result where the followed ones are sets nothing")
    }

    @Test
    fun `closing cancels the running analysis and clears what shows, its late result changes nothing`() {
        answer = { listOf(warning(2, 4)) }
        val runner = runner()
        finishRun()
        editor.edit(0, 0, "a")
        endDelay()
        analyze()

        runner.close()
        assertTrue(asked.last().third())
        assertEquals(emptyList(), underlines)
        assertEquals(emptyList(), runner.placed())

        deliver()
        assertEquals(emptyList(), underlines)
        assertEquals(0, tasks.size)
        editor.edit(0, 0, "b")
        assertEquals(0, delays.size, "changes are not followed any more")
        assertEquals(0, editor.subscribed)
    }

    @Test
    fun `the fixes at a caret or selection are those of the diagnostics there, only while the text is unchanged`() {
        val quote = SourceFix("Quote value", listOf(OffsetEdit(2, 2, "\""), OffsetEdit(4, 4, "\"")))
        val other = SourceFix("Other", emptyList())
        answer = {
            listOf(
                SourceDiagnostic(2, 4, SourceSeverity.WARNING, "m", fixes = listOf(quote)),
                SourceDiagnostic(4, 6, SourceSeverity.WARNING, "m", fixes = listOf(other)),
                SourceDiagnostic(7, 8, SourceSeverity.WARNING, "m"),
            )
        }
        val runner = runner()
        assertNull(runner.fixesAt(3, 3), "nothing found yet")
        assertFalse(runner.checked, "not checked yet")
        finishRun()
        assertTrue(runner.checked)

        assertEquals(listOf(quote), runner.fixesAt(3, 3))
        assertEquals(listOf(quote, other), runner.fixesAt(4, 4), "a caret at both ends")
        assertEquals(listOf(other), runner.fixesAt(5, 7), "a selection overlapping")
        assertEquals(emptyList(), runner.fixesAt(7, 7), "a diagnostic without fixes")

        editor.edit(9, 9, "x")
        assertNull(runner.fixesAt(3, 3), "the text changed since")
        assertTrue(runner.checked, "changed since is not unchecked")
        endDelay()
        finishRun()
        assertEquals(listOf(quote), runner.fixesAt(3, 3))
    }

    @Test
    fun `an empty result where nothing shows sets no overlay`() {
        runner()

        finishRun()

        assertNull(underlines)
        assertEquals(1, shown, "the gutter is told all the same")
    }
}
