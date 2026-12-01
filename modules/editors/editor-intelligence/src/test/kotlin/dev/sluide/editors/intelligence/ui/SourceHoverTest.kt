package dev.sluide.editors.intelligence.ui

import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.HoverSource
import dev.sluide.editors.intelligence.diagnostics.EditorDiagnostics
import javafx.scene.Group
import javafx.scene.Node
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.util.IdentityHashMap
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The hover of a [HoverSource] in an editor no server serves: asked off the FX thread on a snapshot, its Markdown one
 * section, answers for another text, a closed question or a detached source dropped; one popup per editor shared with
 * the diagnostics' section, which comes first. The popup itself is `HoverPopupUiTest`'s, the rendering
 * `DiagnosticsUiTest`'s.
 */
class SourceHoverTest {
    private val editor = FakeCodeEditor(Path.of("a.json"), "{\"a\": 1}")

    /** The questions the source got: file, text and offset; each answers [answer]. */
    private val asked = mutableListOf<Triple<Path, String, Int>>()
    private var answer: () -> String? = { "**b**" }

    /** The `cancelled` of each question, in order. */
    private val cancels = mutableListOf<() -> Boolean>()

    private val source =
        HoverSource { file, text, offset, cancelled ->
            asked += Triple(file, text, offset)
            cancels += cancelled
            answer()
        }

    /** The questions waiting for the executor, run by the test. */
    private val queued = mutableListOf<Runnable>()

    private fun runQueued() {
        val now = queued.toList()
        queued.clear()
        now.forEach { it.run() }
    }

    /** The blocks of each section rendered. */
    private val rendered = IdentityHashMap<Node, List<DocBlock>>()

    private fun render(blocks: List<DocBlock>): Node = Group().also { rendered[it] = blocks }

    private val provider = SourceHoverProvider(editor, source, queued::add, Runnable::run, ::render)

    /** What each question's `done` got, `null` entries for nothing; no entry while unanswered. */
    private val answers = mutableListOf<Answer>()

    private fun ask(offset: Int): AutoCloseable =
        provider.hover(offset) { sections -> answers += sections?.map { rendered.getValue(it) } }

    @Test
    fun `the source's Markdown about the offset comes back as one section, asked off the FX thread on a snapshot`() {
        ask(3)
        assertEquals(emptyList(), asked, "not asked on the FX thread")
        editor.currentText = "changed without telling"

        runQueued()

        assertEquals(listOf(Triple(Path.of("a.json"), "{\"a\": 1}", 3)), asked)
        assertEquals(listOf<Answer>(listOf(markdownBlocks("**b**"))), answers)
    }

    @Test
    fun `an answer for a text that changed since is dropped and the source told to stop`() {
        ask(3)
        editor.typeAtCaret("x")
        runQueued()

        assertEquals(emptyList<Answer>(), answers)
        assertTrue(cancels.single()())
    }

    @Test
    fun `an answer to a question closed since, the mouse moved on, is dropped and the source told to stop`() {
        ask(3).close()
        runQueued()

        assertEquals(emptyList<Answer>(), answers)
        assertTrue(cancels.single()())
    }

    @Test
    fun `an answer out while the file was renamed or the source detached is dropped`() {
        ask(3)
        provider.dropAnswersOut()
        runQueued()
        ask(4)
        provider.close()
        runQueued()

        assertEquals(emptyList<Answer>(), answers)
        assertEquals(0, editor.subscribed, "closed, it no longer follows the text")
    }

    @Test
    fun `a failing source is logged by its exception's class only`() {
        val logger = Logger.getLogger(SourceHoverProvider::class.java.name)
        val messages = mutableListOf<String>()
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    messages += record.message
                }

                override fun flush() {}

                override fun close() {}
            }
        logger.addHandler(handler)
        try {
            answer = { throw IllegalStateException("the text \"a\"") }
            ask(1)
            runQueued()
        } finally {
            logger.removeHandler(handler)
        }

        assertEquals(listOf("A hover source failed: java.lang.IllegalStateException"), messages)
    }

    @Test
    fun `an answered question is not told to stop by a later change`() {
        ask(1)
        runQueued()
        editor.typeAtCaret("x")

        assertFalse(cancels.single()())
    }

    @Test
    fun `nothing, blank Markdown and a failing source answer nothing`() {
        answer = { null }
        ask(1)
        runQueued()
        answer = { " \n" }
        ask(1)
        runQueued()
        answer = { throw IllegalStateException("broken") }
        ask(1)
        runQueued()

        assertEquals(listOf<Answer>(null, null, null), answers)
        assertFalse(cancels.first()(), "a question still wanted is not cancelled")
    }

    /** A provider answering [name] into [order] at once. */
    private fun named(
        name: String,
        order: MutableList<String>,
    ) = HoverProvider { _, done ->
        order += name
        done(null)
        AutoCloseable {}
    }

    @Test
    fun `an editor's diagnostics and hover source share one popup, the diagnostics asked first, until both close`() {
        val before = SourceHoverPopups.editorCount
        val order = mutableListOf<String>()
        val hover = SourceHoverPopups.add(editor, SourceHoverSection.SOURCE, HoverFeature(), named("source", order))
        val diagnostics =
            SourceHoverPopups.add(editor, SourceHoverSection.DIAGNOSTICS, HoverFeature(), named("diagnostics", order))

        assertTrue(EditorDiagnostics.showHoverAt(editor, 2))
        assertEquals(listOf("diagnostics", "source"), order)
        assertEquals(1, editor.keyBindings.count { it == KeyCodeCombination(KeyCode.F1) }, "one popup, one F1")
        assertEquals(before + 1, SourceHoverPopups.editorCount)

        diagnostics.close()
        order.clear()
        assertTrue(EditorDiagnostics.showHoverAt(editor, 2))
        assertEquals(listOf("source"), order)

        hover.close()
        assertFalse(EditorDiagnostics.showHoverAt(editor, 2))
        assertEquals(emptyList(), editor.keyBindings.toList(), "the popup's keys are gone")
        assertEquals(before, SourceHoverPopups.editorCount)

        val again = SourceHoverPopups.add(editor, SourceHoverSection.DIAGNOSTICS, HoverFeature(), named("again", order))
        hover.close()
        assertEquals(before + 1, SourceHoverPopups.editorCount, "a handle closed twice leaves the newer popup")
        again.close()
    }

    @Test
    fun `the diagnostics come first also when added first, and refreshing an editor without a popup does nothing`() {
        val order = mutableListOf<String>()
        val diagnostics =
            SourceHoverPopups.add(editor, SourceHoverSection.DIAGNOSTICS, HoverFeature(), named("diagnostics", order))
        val hover = SourceHoverPopups.add(editor, SourceHoverSection.SOURCE, HoverFeature(), named("source", order))

        assertTrue(EditorDiagnostics.showHoverAt(editor, 2))
        assertEquals(listOf("diagnostics", "source"), order)
        hover.close()
        diagnostics.close()
        val before = SourceHoverPopups.editorCount
        SourceHoverPopups.refresh(editor)
        assertEquals(before, SourceHoverPopups.editorCount, "no popup made")
        assertFalse(EditorDiagnostics.showHoverAt(editor, 2), "none to open")
    }

    @Test
    fun `the feature asks the source from the editor's hover until its handle closes, a rename drops answers out`() {
        val before = editor.subscribed
        val feature = SourceHoverFeature(queued::add, Runnable::run, ::render)
        val attached = feature.attach(editor, source)

        assertTrue(EditorDiagnostics.showHoverAt(editor, 5))
        attached.fileChanged()
        runQueued()
        assertEquals(listOf(5), asked.map { it.third })
        assertTrue(cancels.single()(), "the rename dropped the answer out")

        assertEquals(emptyList(), attached.menuItems(), "no menu items")
        attached.close()
        assertFalse(EditorDiagnostics.showHoverAt(editor, 5))
        assertNull(editor.keyActions[KeyCodeCombination(KeyCode.F1)])
        assertEquals(before, editor.subscribed, "nothing of it follows the text any more")
    }

    @Test
    fun `refreshing the feature drops the answer out and asks again for the place asked`() {
        // No answer to show: the popup would need the toolkit.
        answer = { null }
        val attached = SourceHoverFeature(queued::add, Runnable::run, ::render).attach(editor, source)
        assertTrue(EditorDiagnostics.showHoverAt(editor, 5))

        attached.refresh()
        runQueued()

        assertEquals(listOf(5, 5), asked.map { it.third })
        assertEquals(listOf(true, false), cancels.map { it() }, "the first answer dropped")
        attached.close()
    }
}

/** The blocks of each section one question answered, `null` for nothing. */
private typealias Answer = List<List<DocBlock>>?
