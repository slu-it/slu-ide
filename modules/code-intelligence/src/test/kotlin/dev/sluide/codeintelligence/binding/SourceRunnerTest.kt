package dev.sluide.codeintelligence.binding

import dev.sluide.codeintelligence.FakeCodeEditor
import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * When an in-process source runs over an editor's text and which of its results count: at once on attach, then after
 * the delay following the last change, never two at a time, a result for an older text dropped, a failure counting as
 * none. The run, the hop back and the delays are run by hand, all on the test thread playing the FX thread.
 */
class SourceRunnerTest {
    private val file = Path.of("/p/a.json")
    private val editor = FakeCodeEditor(file, "0123456789")

    /** Runs started and not yet run, results dispatched and not yet delivered, delays not yet ended. */
    private val tasks = ArrayDeque<Runnable>()
    private val results = ArrayDeque<Runnable>()
    private val delays = mutableListOf<Pair<Duration, () -> Unit>>()

    /** What the source was asked: file, text and the run's cancel flag. */
    private val asked = mutableListOf<Triple<Path, String, () -> Boolean>>()

    /** The source's answer for a text; its length by default. */
    private var answer: (String) -> Int? = { it.length }

    /** The results told to the runner's `arrived`, in order. */
    private val arrived = mutableListOf<Int?>()

    private fun runner(on: FakeCodeEditor = editor) =
        SourceRunner<Int>(on, "JSON test", tasks::addLast, results::addLast, ::schedule, { path, text, cancelled ->
            asked += Triple(path, text, cancelled)
            answer(text)
        }) { arrived += it }

    private fun schedule(
        delay: Duration,
        action: () -> Unit,
    ): AutoCloseable {
        val entry = delay to action
        delays += entry
        return AutoCloseable { delays.remove(entry) }
    }

    private fun compute() = tasks.removeFirst().run()

    private fun deliver() = results.removeFirst().run()

    private fun finishRun() {
        compute()
        deliver()
    }

    private fun endDelay() {
        val (_, action) = delays.single()
        delays.clear()
        action()
    }

    @ParameterizedTest(name = "{0} chars wait {1} ms")
    @CsvSource(
        "0, 300",
        "1048576, 300",
        // 1.5 MiB: 200 ms per MiB reaches the floor.
        "1572864, 300",
        "1572870, 300",
        "2097152, 400",
        "10485760, 2000",
        // No Int overflow on the way: 2^31 - 1 chars is just under 2 GiB.
        "2147483647, 409599",
    )
    fun `a change waits 300 ms, and 200 ms per MiB of text above 1,5 MiB`(
        length: Int,
        millis: Long,
    ) {
        assertEquals(millis.milliseconds, sourceDelay(length))
    }

    @Test
    fun `the first run starts at once on the editor's file and text, and its result counts once back`() {
        val runner = runner()
        assertEquals(1, tasks.size, "asked without a delay")
        assertEquals(emptyList(), delays)

        compute()
        assertEquals(emptyList(), arrived, "nothing before the result is back on the FX thread")
        assertNull(runner.resultVersion)
        assertFalse(runner.fresh)
        deliver()

        assertEquals(listOf(file to "0123456789"), asked.map { it.first to it.second })
        assertEquals(listOf<Int?>(10), arrived)
        assertEquals(10, runner.result)
        assertEquals(0, runner.resultVersion)
        assertTrue(runner.fresh)
    }

    @Test
    fun `changes run the source once after the delay since the last one, on the new text`() {
        val runner = runner()
        finishRun()

        editor.edit(0, 0, "a")
        editor.edit(0, 0, "b")
        assertEquals(0, tasks.size)
        assertFalse(runner.fresh, "the result is for an older text")
        assertEquals(10, runner.result, "and kept")
        assertEquals(listOf(300.milliseconds), delays.map { it.first }, "the first change's delay was cancelled")
        endDelay()
        finishRun()

        assertEquals("ba0123456789", asked.last().second)
        assertEquals(2, runner.version)
        assertEquals(2, runner.resultVersion)
        assertEquals(listOf<Int?>(10, 12), arrived)
    }

    @Test
    fun `the delay follows the text's length through the changes`() {
        val mib = 1_048_576
        val big = FakeCodeEditor(file, "x".repeat(2 * mib))
        runner(big)

        big.edit(0, 1, "")
        assertEquals(listOf(399.milliseconds), delays.map { it.first }, "just under 2 MiB")
        big.edit(0, 0, "ab")
        assertEquals(listOf(400.milliseconds), delays.map { it.first }, "just over 2 MiB")
    }

    @Test
    fun `a rename runs again at once with the new name`() {
        val runner = runner()
        finishRun()
        editor.edit(0, 0, "a")
        val renamed = Path.of("/p/a.jsonc")

        editor.fileProperty.set(renamed)
        runner.fileChanged()

        assertEquals(0, delays.size, "the change's delay is not needed any more")
        assertEquals(2, runner.version)
        assertFalse(runner.fresh)
        compute()
        assertEquals(renamed to "a0123456789", asked.last().first to asked.last().second)
        deliver()
        assertEquals(2, runner.resultVersion)
    }

    @Test
    fun `a rename during a run cancels it, drops its result and runs for the new name when it ends`() {
        val runner = runner()
        compute()
        val renamed = Path.of("/p/a.jsonc")

        editor.fileProperty.set(renamed)
        runner.fileChanged()

        assertTrue(asked.single().third())
        assertEquals(0, tasks.size, "no second run while the first one is out")
        deliver()
        assertEquals(emptyList(), arrived, "the result for the old name is dropped")
        assertNull(runner.resultVersion)
        compute()
        assertEquals(renamed, asked.last().first)
        assertEquals(1, runner.version)
    }

    @Test
    fun `a change during a run cancels it, and the follow-up starts when it ends if the delay ended meanwhile`() {
        runner()
        compute()
        val cancelled = asked.single().third
        assertFalse(cancelled())

        editor.edit(0, 0, "a")
        assertTrue(cancelled())
        endDelay()
        assertEquals(0, tasks.size, "no second run while the first one is out")

        deliver()
        assertEquals(emptyList(), arrived, "the result for the older text is dropped")
        assertEquals(1, tasks.size, "the follow-up starts as the run ends")
        finishRun()
        assertEquals(listOf<Int?>(11), arrived)
        assertEquals(0, tasks.size + results.size + delays.size, "exactly one follow-up")
    }

    @Test
    fun `a run that ends before the delay since the last change leaves the follow-up to the delay`() {
        runner()
        compute()
        editor.edit(0, 0, "a")

        deliver()
        assertEquals(0, tasks.size, "waits for the delay")

        endDelay()
        assertEquals(1, tasks.size)
    }

    @Test
    fun `a change after the delay ended during a run makes the follow-up wait for its own delay`() {
        runner()
        compute()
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
        val runner = runner()
        compute()
        editor.edit(0, 0, "a")
        editor.edit(0, 1, "")
        assertEquals("0123456789", editor.text)

        deliver()
        assertEquals(emptyList(), arrived)
        assertNull(runner.resultVersion)

        endDelay()
        finishRun()
        assertEquals(2, runner.resultVersion)
    }

    @Test
    fun `a source that throws counts as no result, is logged without the text, and runs again on the next change`() {
        val runner = runner()
        finishRun()
        answer = { error("cannot read \"$it\"") }
        editor.edit(0, 0, "secret")
        endDelay()

        val log =
            LogCapture(SourceRunner::class.java.name).use { capture ->
                finishRun()
                capture.messages() to capture.thrown.toList()
            }

        assertEquals(listOf(10, null), arrived)
        assertNull(runner.result)
        assertTrue(runner.fresh, "a failure is the answer for this text")
        assertEquals(1, log.first.size)
        assertTrue("JSON test" in log.first.single(), log.first.single())
        assertTrue("IllegalStateException" in log.first.single(), log.first.single())
        assertFalse("secret" in log.first.single(), "no text in the log")
        assertEquals(emptyList(), log.second, "no exception, whose message may quote the text")

        answer = { it.length }
        editor.edit(0, 0, "x")
        endDelay()
        finishRun()
        assertEquals(17, runner.result)
    }

    @Test
    fun `closing cancels the run out, whose late result changes nothing, and stops following the text`() {
        val runner = runner()
        finishRun()
        editor.edit(0, 0, "a")
        endDelay()
        compute()

        runner.close()
        assertTrue(asked.last().third())

        deliver()
        assertEquals(listOf<Int?>(10), arrived)
        assertEquals(0, runner.resultVersion)
        assertEquals(0, tasks.size)
        editor.edit(0, 0, "b")
        assertEquals(0, delays.size, "changes are not followed any more")
        assertEquals(0, editor.subscribed)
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
