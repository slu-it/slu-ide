package dev.sluide.editors.intelligence

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ExtensibleCodeEditor
import javafx.collections.FXCollections
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.ExecutionException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/** The contributions of a window: each runs once, in order; their extensions and handles are kept for the window. */
class IntelligenceContributionsTest {
    @TempDir
    lateinit var folder: Path

    private val fx by lazy { FxServers(folder) }

    @AfterEach
    fun close() = fx.close()

    private val events = mutableListOf<String>()

    private fun extension() = CodeEditorExtension { _: ExtensibleCodeEditor -> AutoCloseable {} }

    private val first = extension()
    private val second = extension()
    private val third = extension()

    private inner class Fake(
        val name: String,
        val adds: List<CodeEditorExtension>,
    ) : IntelligenceContribution {
        override fun contribute(window: IntelligenceWindow): AutoCloseable {
            events += "contribute $name"
            adds.forEach(window.addEditorExtension)
            return AutoCloseable { events += "close $name" }
        }
    }

    private fun contributions(vararg list: IntelligenceContribution): IntelligenceContributions =
        fx.onFx {
            val intelligence = CodeIntelligence(fx.servers, FXCollections.observableSet()) { emptyList() }
            IntelligenceContributions(list.toList()) { add ->
                IntelligenceWindow(intelligence, { null }, { emptyList() }, {}, { null }, add)
            }
        }

    @Test
    fun `every contribution runs once, in order`() {
        contributions(Fake("a", emptyList()), Fake("b", emptyList()))

        assertEquals(listOf("contribute a", "contribute b"), events)
    }

    @Test
    fun `the extensions they add are kept in contribution order`() {
        val kept = contributions(Fake("a", listOf(first, second)), Fake("b", listOf(third))).extensions

        assertEquals(3, kept.size)
        assertSame(first, kept[0])
        assertSame(second, kept[1])
        assertSame(third, kept[2])
    }

    @Test
    fun `closing ends the handles in reverse order`() {
        val kept = contributions(Fake("a", emptyList()), Fake("b", emptyList()), Fake("c", emptyList()))
        events.clear()

        kept.close()

        assertEquals(listOf("close c", "close b", "close a"), events)
    }

    private class Failing(
        private val events: MutableList<String>,
        private val message: String,
    ) : IntelligenceContribution {
        override fun contribute(window: IntelligenceWindow): AutoCloseable {
            events += "contribute $message"
            return AutoCloseable { throw IllegalStateException(message) }
        }
    }

    @Test
    fun `an extension added after contribute returned is refused`() {
        var window: IntelligenceWindow? = null
        val capturing =
            IntelligenceContribution {
                window = it
                AutoCloseable {}
            }
        contributions(capturing)

        val refused = assertFailsWith<IllegalStateException> { checkNotNull(window).addEditorExtension(first) }

        assertEquals("addEditorExtension only counts while contribute runs", refused.message)
    }

    @Test
    fun `a contribution that throws closes the handles collected so far and rethrows`() {
        val boom = IntelligenceContribution { throw IllegalArgumentException("boom") }

        // The test's FX executor wraps what the construction threw.
        val thrown = assertFailsWith<ExecutionException> { contributions(Fake("a", emptyList()), boom) }

        assertEquals("boom", thrown.cause?.message)
        assertEquals(listOf("contribute a", "close a"), events)
    }

    @Test
    fun `a handle that fails to close while a contribution failed is suppressed on that failure`() {
        val boom = IntelligenceContribution { throw IllegalArgumentException("boom") }

        val thrown =
            assertFailsWith<ExecutionException> { contributions(Failing(events, "one"), boom) }

        assertEquals(listOf("one"), thrown.cause?.suppressed?.map { it.message })
    }

    @Test
    fun `closing closes every handle although one throws, and rethrows the first`() {
        val kept =
            contributions(
                Fake("a", emptyList()),
                Failing(events, "one"),
                Failing(events, "two"),
                Fake("d", emptyList()),
            )
        events.clear()

        val thrown = assertFailsWith<IllegalStateException> { kept.close() }

        assertEquals(listOf("close d", "close a"), events)
        assertEquals("two", thrown.message)
        assertEquals(listOf("one"), thrown.suppressed.map { it.message })
    }
}
