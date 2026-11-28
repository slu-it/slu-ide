package dev.sluide.codeintelligence.diagnostics

import dev.sluide.codeintelligence.DiagnosticsSource
import dev.sluide.codeintelligence.OverlayEditor
import dev.sluide.codeintelligence.SourceDiagnostic
import dev.sluide.codeintelligence.SourceFix
import dev.sluide.codeintelligence.SourceSeverity
import dev.sluide.fileviewers.OffsetEdit
import dev.sluide.fileviewers.StyledRange
import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * When an editor's diagnostics source runs and what of its results shows: at once on attach, then after the delay
 * following the last change, never two at a time, a result for an older text dropped, a failure showing nothing. The
 * analysis, the hop back and the delays are run by hand, all on the test thread playing the FX thread.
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
    fun `changes run the source once after the delay since the last one, on the new text`() {
        val runner = runner()
        finishRun()
        assertNull(underlines, "an empty result where nothing shows sets nothing")

        editor.edit(0, 0, "a")
        editor.edit(0, 0, "b")
        assertEquals(0, tasks.size)
        assertEquals(listOf(300.milliseconds), delays.map { it.first }, "the first change's delay was cancelled")
        endDelay()
        analyze()

        assertEquals("ba0123456789", asked.last().second)
        assertEquals(2, runner.version)
    }

    @Test
    fun `the delay follows the text's length through the changes`() {
        val mib = 1_048_576
        val big = OverlayEditor(file, "x".repeat(2 * mib))
        runner(big)

        big.edit(0, 1, "")
        assertEquals(listOf(399.milliseconds), delays.map { it.first }, "just under 2 MiB")
        big.edit(0, 0, "ab")
        assertEquals(listOf(400.milliseconds), delays.map { it.first }, "just over 2 MiB")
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
    fun `a rename during a run cancels it, drops its result and analyses the new name when it ends`() {
        answer = { listOf(warning(2, 4)) }
        val runner = runner()
        analyze()
        val renamed = Path.of("/p/a.jsonc")

        editor.fileProperty.set(renamed)
        runner.fileChanged()

        assertTrue(asked.single().third())
        assertEquals(0, tasks.size, "no second run while the first one is out")
        deliver()
        assertNull(underlines, "the result for the old name is dropped")
        analyze()
        assertEquals(renamed, asked.last().first)
        assertEquals(1, runner.version)
    }

    @Test
    fun `a change during a run cancels it, and the follow-up starts when it ends if the delay ended meanwhile`() {
        answer = { listOf(warning(2, 4)) }
        runner()
        analyze()
        val cancelled = asked.single().third
        assertFalse(cancelled())

        editor.edit(0, 0, "a")
        assertTrue(cancelled())
        endDelay()
        assertEquals(0, tasks.size, "no second run while the first one is out")

        deliver()
        assertNull(underlines, "the result for the older text is dropped")
        assertEquals(1, tasks.size, "the follow-up starts as the run ends")
        finishRun()
        assertEquals(listOf(StyledRange(2, 4, "diagnostic-warning")), underlines)
        assertEquals(0, tasks.size + results.size + delays.size, "exactly one follow-up")
    }

    @Test
    fun `a run that ends before the delay since the last change leaves the follow-up to the delay`() {
        runner()
        analyze()
        editor.edit(0, 0, "a")

        deliver()
        assertEquals(0, tasks.size, "waits for the delay")

        endDelay()
        assertEquals(1, tasks.size)
    }

    @Test
    fun `a change after the delay ended during a run makes the follow-up wait for its own delay`() {
        runner()
        analyze()
        editor.edit(0, 0, "a")
        endDelay()
        editor.edit(0, 0, "b")

        deliver()
        assertEquals(0, tasks.size, "waits for the second change's delay")

        endDelay()
        assertEquals(1, tasks.size)
    }

    @Test
    fun `only the version decides, a result for the same text after two changes is dropped`() {
        answer = { listOf(warning(2, 4)) }
        val runner = runner()
        analyze()
        editor.edit(0, 0, "a")
        editor.edit(0, 1, "")
        assertEquals("0123456789", editor.text)

        deliver()
        assertNull(underlines)
        assertNull(runner.analysedVersion)

        endDelay()
        finishRun()
        assertEquals(listOf(2 to 4), runner.placed())
        assertEquals(2, runner.analysedVersion)
    }

    @Test
    fun `a source that throws shows nothing, is logged without the text, and runs again on the next change`() {
        answer = { listOf(warning(2, 4)) }
        val runner = runner()
        finishRun()
        answer = { error("cannot read \"$it\"") }
        editor.edit(0, 0, "secret")
        endDelay()

        val log =
            LogCapture(SourceDiagnosticsRunner::class.java.name).use { capture ->
                finishRun()
                capture.messages() to capture.thrown.toList()
            }

        assertEquals(emptyList(), underlines)
        assertEquals(emptyList(), runner.placed())
        assertEquals(1, log.first.size)
        assertTrue("JSON" in log.first.single(), log.first.single())
        assertTrue("IllegalStateException" in log.first.single(), log.first.single())
        assertFalse("secret" in log.first.single(), "no text in the log")
        assertEquals(emptyList(), log.second, "no exception, whose message may quote the text")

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
    fun `closing cancels a pending delay`() {
        val runner = runner()
        finishRun()
        editor.edit(0, 0, "a")

        runner.close()

        assertEquals(0, delays.size)
    }
}
