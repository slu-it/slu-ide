package dev.sluide.editors.asciidoc

import dev.sluide.editors.asciidoc.editing.AsciidocEditingExtension
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.intelligence.CompletionSource
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.FormatSource
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * What [AsciidocEditingContribution] adds to its window: the editing extension (it only has to exist here; what it adds
 * to an editor is `AsciidocEditingUiTest`'s). Needs no display: the extension builds its buttons only when an editor
 * is extended.
 */
class AsciidocEditingContributionTest {
    @Test
    fun `it adds the editing extension to the window's editors`() {
        val extensions = mutableListOf<CodeEditorExtension>()
        AsciidocEditingContribution().contribute(
            extensions::add,
            { _: (Path) -> Boolean, _: FormatSource -> AutoCloseable {} },
            { _: (Path) -> Boolean, _: CompletionSource -> AutoCloseable {} },
            { _: (Path) -> Boolean, _: String, _: DiagnosticsSource -> AutoCloseable {} },
            { null },
        )

        assertEquals(1, extensions.size, "extensions added")
        assertIs<AsciidocEditingExtension>(extensions.single())
    }

    @Test
    fun `handles are closed in the reverse order they were added`() {
        val closed = mutableListOf<String>()
        val handles = listOf("first", "second", "third").map { name -> AutoCloseable { closed += name } }

        handles.closeReversed()

        assertEquals(listOf("third", "second", "first"), closed)
    }

    @Test
    fun `its handle closes without error while it holds no sources yet`() {
        val extensions = mutableListOf<CodeEditorExtension>()
        val handle =
            AsciidocEditingContribution().contribute(
                extensions::add,
                { _: (Path) -> Boolean, _: FormatSource -> AutoCloseable {} },
                { _: (Path) -> Boolean, _: CompletionSource -> AutoCloseable {} },
                { _: (Path) -> Boolean, _: String, _: DiagnosticsSource -> AutoCloseable {} },
                { null },
            )

        handle.close()
    }
}
