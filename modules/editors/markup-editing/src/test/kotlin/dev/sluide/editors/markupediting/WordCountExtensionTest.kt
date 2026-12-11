package dev.sluide.editors.markupediting

import dev.sluide.editors.core.WordCountResult
import dev.sluide.editors.core.WordCounter
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** What [WordCountExtension] sets on an editor (ADR 0213): the counter for its files, taken back with the handle. */
class WordCountExtensionTest {
    private val counter = WordCounter { _, _ -> WordCountResult(1, null) }
    private val extension = WordCountExtension({ it.fileName.toString().endsWith(".doc") }, counter)

    @Test
    fun `an editor of an applicable file gets the counter, and closing the handle takes it back`() {
        val editor = RecordingEditor(Path.of("/w/a.doc"))

        val handle = assertNotNull(extension.extend(editor))

        assertSame(counter, editor.wordCounters.single().item)
        assertEquals(false, editor.wordCounters.single().closed)
        handle.close()
        assertTrue(editor.wordCounters.single().closed)
    }

    @Test
    fun `an editor of another file gets no counter`() {
        val editor = RecordingEditor(Path.of("/w/a.txt"))

        assertNull(extension.extend(editor))
        assertTrue(editor.wordCounters.isEmpty())
    }

    @Test
    fun `the extension attaches to confidential views`() {
        assertTrue(extension.attachesToConfidential)
    }
}
