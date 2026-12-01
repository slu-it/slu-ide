package dev.sluide.editors.intelligence.quickfix

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.OverlayEditor
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceFix
import dev.sluide.editors.intelligence.SourceSeverity
import dev.sluide.editors.intelligence.diagnostics.SourceDiagnosticsFeature
import dev.sluide.editors.intelligence.diagnostics.SourceDiagnosticsRunner
import dev.sluide.editors.intelligence.ui.CaretOverlays
import javafx.scene.control.IndexRange
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The quick fixes of a diagnostics source's findings: the rules that list and apply them, and the controller on an
 * editor without a view (the popup itself, the key routing and the menu in a shown editor are `DiagnosticsUiTest`'s).
 */
class SourceQuickFixesTest {
    private val fixA = SourceFix("Quote it", listOf(OffsetEdit(0, 1, "\"a\"")))
    private val fixB = SourceFix("Remove it", listOf(OffsetEdit(0, 1, "")))

    @Test
    fun `no fixes list as none and stale ones as null`() {
        assertEquals(emptyList(), listedSourceFixes(emptyList()))
        assertNull(listedSourceFixes(null))
    }

    @Test
    fun `fixes list in their order and an identical one offered twice only once`() {
        val sameTitleOtherEdit = SourceFix("Quote it", listOf(OffsetEdit(0, 1, "'a'")))

        val listed = listedSourceFixes(listOf(fixB, fixA, fixB, sameTitleOtherEdit, fixA.copy()))

        assertEquals(listOf(fixB, fixA, sameTitleOtherEdit), listed)
    }

    @Test
    fun `a fix chosen at the version it was listed for is applied and says nothing`() {
        var applied = 0

        val message = chosenSourceFixMessage(3, 3) { applied++ >= 0 }

        assertNull(message)
        assertEquals(1, applied)
    }

    @Test
    fun `a fix chosen after the text changed is refused without applying`() {
        var applied = 0

        val message = chosenSourceFixMessage(3, 4) { applied++ >= 0 }

        assertEquals(STALE_FIXES_MESSAGE, message)
        assertEquals(0, applied)
    }

    @Test
    fun `edits the editor refuses say so`() {
        assertEquals(FIX_NOT_APPLIED_MESSAGE, chosenSourceFixMessage(3, 3) { false })
    }

    private val editor = OverlayEditor(Path.of("/p/a.json"), "{a: 1}\n")
    private val tasks = ArrayDeque<Runnable>()
    private val told = mutableListOf<String>()
    private val listed = mutableListOf<List<SourceFix>>()
    private val delays = mutableListOf<() -> Unit>()
    private val feature =
        SourceDiagnosticsFeature(
            tasks::addLast,
            Runnable::run,
            { _, action ->
                delays += action
                AutoCloseable { delays -= action }
            },
        )
    private val source =
        DiagnosticsSource { _, _, _ ->
            listOf(
                SourceDiagnostic(1, 2, SourceSeverity.ERROR, "m", "c", listOf(fixA)),
                SourceDiagnostic(1, 2, SourceSeverity.WARNING, "n", "d", listOf(fixA, fixB)),
            )
        }

    private fun runner() =
        SourceDiagnosticsRunner(editor, "JSON", source, tasks::addLast, Runnable::run, { _, action ->
            delays += action
            AutoCloseable { delays -= action }
        }) {}

    private fun attached(): SourceQuickFixes {
        val runner = runner()
        tasks.removeFirstOrNull()?.run()
        return SourceQuickFixes(editor, runner).apply {
            tell = { told += it }
            list = { listed += it }
        }
    }

    @Test
    fun `choosing a fix applies its edits once, as one batch`() {
        val fixes = attached()
        editor.selected = IndexRange(1, 1)

        fixes.show()
        assertEquals(listOf(listOf(fixA, fixB)), listed, "the fixes at the caret in the order of the diagnostics")
        fixes.choose(fixA)

        assertEquals(listOf(fixA.edits), editor.appliedBatches)
        assertEquals("\"a\"a: 1}\n", editor.text)
        assertEquals(emptyList(), told)
    }

    @Test
    fun `a fix listed at a later version of the text is applied while that version stays`() {
        val fixes = attached()
        editor.edit(6, 6, " ")
        delays.single()()
        tasks.removeFirst().run()
        editor.selected = IndexRange(1, 1)

        fixes.show()
        fixes.choose(fixA)

        assertEquals(listOf(fixA.edits), editor.appliedBatches)
        assertEquals(emptyList(), told)
    }

    @Test
    fun `closing the controller unregisters its caret overlay`() {
        val before = CaretOverlays.editorCount
        val fixes = attached()
        assertEquals(before + 1, CaretOverlays.editorCount)

        fixes.close()

        assertEquals(before, CaretOverlays.editorCount)
    }

    @Test
    fun `another overlay showing leaves a controller whose popup never opened alone`() {
        val fixes = attached()
        val other = CaretOverlays.register(editor) {}

        assertDoesNotThrow { other.shown() }

        assertEquals(false, other.othersShowing(), "the controller's popup never opened")
        other.close()
        fixes.close()
    }

    @Test
    fun `a closed controller shows and applies nothing`() {
        val fixes = attached()
        editor.selected = IndexRange(1, 1)
        fixes.show()
        listed.clear()

        fixes.close()
        fixes.show()
        fixes.choose(fixA)

        assertEquals(emptyList(), listed)
        assertEquals(emptyList(), editor.appliedBatches)
        assertEquals(emptyList(), told)
    }

    @Test
    fun `showing after the text changed tells the text changed and lists nothing`() {
        val fixes = attached()
        editor.edit(6, 6, " ")

        fixes.show()

        assertEquals(listOf(STALE_FIXES_MESSAGE), told)
        assertEquals(emptyList(), listed)
    }

    @Test
    fun `showing before the first result tells the file is still being checked and lists nothing`() {
        val fixes =
            SourceQuickFixes(editor, runner()).apply {
                tell = { told += it }
                list = { listed += it }
            }

        fixes.show()

        assertEquals(listOf(PENDING_FIXES_MESSAGE), told)
        assertEquals(emptyList(), listed)
    }

    @Test
    fun `a fix chosen after the text changed since the popup opened changes nothing`() {
        val fixes = attached()
        editor.selected = IndexRange(1, 1)
        fixes.show()
        editor.edit(6, 6, " ")

        fixes.choose(fixA)

        assertEquals(listOf(STALE_FIXES_MESSAGE), told)
        assertEquals(emptyList(), editor.appliedBatches)
    }

    @Test
    fun `edits the editor refuses are told at the caret`() {
        val fixes = attached()
        editor.selected = IndexRange(1, 1)
        fixes.show()
        editor.editable = false

        fixes.choose(fixA)

        assertEquals(listOf(FIX_NOT_APPLIED_MESSAGE), told)
    }

    @Test
    fun `attaching adds the Alt+Enter binding and the Show Quick Fixes item, closing removes the binding`() {
        val handle = feature.attach(editor, "JSON", source)
        tasks.removeFirstOrNull()?.run()

        assertTrue(QUICK_FIX_KEYS in editor.keyBindings)
        assertEquals(listOf("Show Quick Fixes"), handle.menuItems().map { it.text })
        assertEquals(QUICK_FIX_KEYS, handle.menuItems().single().accelerator)

        handle.close()

        assertEquals(emptyList(), editor.keyBindings.filter { it == QUICK_FIX_KEYS })
    }

    @Test
    fun `the menu item shows the fixes as a click does`() {
        val fixes = attached()
        editor.selected = IndexRange(1, 1)

        // MenuItem.fire() runs the onAction handler as a click on the item does.
        fixes.menuItems().single().fire()

        assertEquals(listOf(listOf(fixA, fixB)), listed)
    }

    @Test
    fun `edits outside the text are told as not applied`() {
        val fixes = attached()
        editor.selected = IndexRange(1, 1)
        fixes.show()

        fixes.choose(SourceFix("Broken", listOf(OffsetEdit(0, 99, "x"))))

        assertEquals(listOf(FIX_NOT_APPLIED_MESSAGE), told)
        assertEquals("{a: 1}\n", editor.text)
    }

    @Test
    fun `no diagnostic at the caret lists no fixes`() {
        val fixes = attached()
        editor.selected = IndexRange(5, 5)

        fixes.show()

        assertEquals(listOf(emptyList()), listed)
        assertEquals(emptyList(), told)
    }

    @Test
    fun `the key consumes Alt+Enter as it always acts`() {
        attached()

        editor.selected = IndexRange(1, 1)

        assertTrue(editor.keyActions.getValue(QUICK_FIX_KEYS)())
        assertEquals(listOf(listOf(fixA, fixB)), listed)
    }
}
