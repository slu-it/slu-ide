package dev.sluide.editors.intelligence.status

import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.SourceStatus
import dev.sluide.editors.intelligence.StatusSource
import dev.sluide.editors.intelligence.TestTimers
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The wiring of a status source to its view: run at once off the FX thread on a snapshot, `null` hiding what showed, a
 * rename running it again, closing ending it. The scheduling (delay, single flight, stale results) is the
 * `SourceRunner`'s (`SourceRunnerTest`), the view `SourceStatusUiTest`'s.
 */
class StatusFeatureTest {
    private val editor = FakeCodeEditor(Path.of("a.json"), "{}")
    private val timers = TestTimers()

    /** The runs waiting for the executor, run by the test. */
    private val queued = mutableListOf<Runnable>()

    private fun runNext() {
        assertTrue(queued.isNotEmpty(), "a run waits for the executor")
        queued.removeFirst().run()
    }

    /** The texts and `cancelled` of each run, in order; each answers a status labelled with the text. */
    private val runs = mutableListOf<Pair<String, () -> Boolean>>()
    private var answer: (String) -> SourceStatus? = { SourceStatus(it, null, emptyList(), null) }

    private val source =
        object : StatusSource {
            override fun status(
                file: Path,
                text: String,
                cancelled: () -> Boolean,
            ): SourceStatus? {
                runs += "$file $text" to cancelled
                return answer(text)
            }
        }

    /** What the view was told to show, in order: the label, `null` for hidden. */
    private val shown = mutableListOf<String?>()
    private var keptLast = 0
    private var viewClosed = false

    private val view =
        object : StatusView {
            override fun show(status: SourceStatus?) {
                shown += status?.label
            }

            override fun keepLast() {
                keptLast++
            }

            override fun close() {
                viewClosed = true
            }
        }

    private val attached = StatusFeature(queued::add, Runnable::run, timers::schedule) { view }.attach(editor, source)

    @Test
    fun `attached, the source runs at once off the FX thread on a snapshot and its status shows`() {
        assertEquals(emptyList(), runs, "not on the FX thread")
        editor.currentText = "changed without telling"

        runNext()

        assertEquals(listOf("a.json {}"), runs.map { it.first })
        assertEquals(listOf<String?>("{}"), shown)
    }

    @Test
    fun `no status hides what showed`() {
        runNext()
        answer = { null }
        editor.edit(1, 1, " ")
        timers.runDue()
        runNext()

        assertEquals(listOf("{}", null), shown)
    }

    @Test
    fun `a rename runs the source again at once for the new name, and keeping the item last asks the view`() {
        runNext()
        editor.fileProperty.set(Path.of("b.json"))
        attached.fileChanged()
        runNext()
        attached.keepLast()

        assertEquals(listOf("a.json {}", "b.json {}"), runs.map { it.first })
        assertEquals(1, keptLast)
        assertEquals(emptyList(), attached.menuItems(), "no menu items")
    }

    @Test
    fun `a refresh runs the source again at once`() {
        runNext()
        attached.refresh()
        runNext()

        assertEquals(listOf<String?>("{}", "{}"), shown)
    }

    @Test
    fun `closing hides the view and stops following the text, a result out then is ignored`() {
        attached.close()
        runNext()

        assertTrue(viewClosed)
        assertEquals(emptyList(), shown)
        assertEquals(0, editor.subscribed)
    }
}
