package dev.sluide.editors.asciidoc

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.asciidoc.checks.AsciidocDiagnostics
import dev.sluide.editors.asciidoc.editing.AsciidocEditingExtension
import dev.sluide.editors.asciidoc.editing.AsciidocListKeys
import dev.sluide.editors.asciidoc.editing.AsciidocWordCounter
import dev.sluide.editors.asciidoc.editing.links.AsciidocLinkCompletionSource
import dev.sluide.editors.asciidoc.editing.tables.AsciidocTableFormatSource
import dev.sluide.editors.asciidoc.editing.tables.AsciidocTableKeys
import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.intelligence.CompletionSource
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.markupediting.ImageEditorExtension
import dev.sluide.editors.markupediting.ImageSupport
import dev.sluide.editors.markupediting.RecordingEditor
import dev.sluide.editors.markupediting.WordCountExtension
import dev.sluide.projectdata.ProjectDataStore
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.ExecutorService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What [AsciidocEditingContribution] adds to its window: the editing extension (it only has to exist here; what it adds
 * to an editor is `AsciidocEditingUiTest`'s) and the image features, whose threads end with its handle. Needs no
 * display: the extensions build their buttons only when an editor is extended.
 */
class AsciidocEditingContributionTest {
    @TempDir
    lateinit var dir: Path

    private fun contribution() =
        AsciidocEditingContribution(
            ProjectDataStore(dir.resolve("data"), dir.resolve("shared.json"), emptyList()),
            BackgroundTasks(),
            FakeAsciidocConversions(),
        )

    private fun AsciidocEditingContribution.contributeTo(
        extensions: MutableList<CodeEditorExtension>,
        executor: (String) -> ExecutorService = NamedThreads::single,
    ) = contribute(
        extensions::add,
        { _: (Path) -> Boolean, _: FormatSource -> AutoCloseable {} },
        { _: (Path) -> Boolean, _: CompletionSource -> AutoCloseable {} },
        { _: (Path) -> Boolean, _: String, _: DiagnosticsSource -> AutoCloseable {} },
        { dir },
        executor,
    )

    @Test
    fun `it adds the editing, image and word count extensions to the window's editors`() {
        val extensions = mutableListOf<CodeEditorExtension>()
        contribution().contributeTo(extensions).close()

        assertEquals(3, extensions.size, "extensions added")
        assertIs<AsciidocEditingExtension>(extensions.first())
        val images = extensions.filterIsInstance<ImageEditorExtension>().single()
        val count = extensions.filterIsInstance<WordCountExtension>().single()
        listOf("x.md", "x.txt", "x.adoc.bak").forEach { name ->
            assertNull(count.extend(RecordingEditor(dir.resolve(name))), "the word count leaves $name")
        }
        listOf("x.adoc", "X.ASCIIDOC").forEach { name ->
            val editor = RecordingEditor(dir.resolve(name))
            assertNotNull(count.extend(editor), "the word count takes $name")
            assertSame(AsciidocWordCounter, editor.wordCounters.single().item, name)
            assertNotNull(images.extend(editor), "the image extension takes $name")
            assertEquals(1, editor.drops.size, name)
        }
        listOf("x.md", "x.txt", "x.adoc.bak").forEach { name ->
            assertNull(images.extend(RecordingEditor(dir.resolve(name))), "the image extension leaves $name")
        }
    }

    @Test
    fun `the parts give lists their keys and the Image button its hook only with the image features`() {
        val withoutImages = asciidocEditingParts()
        assertSame(AsciidocListKeys, withoutImages.listKeys)
        assertNull(withoutImages.insertImage)
        assertTrue(withoutImages.insertItems(RecordingEditor()).isEmpty())

        val scans = NamedThreads.single("test-scans")
        val saves = NamedThreads.single("test-saves")
        try {
            val images =
                ImageSupport(
                    { dir },
                    ProjectDataStore(dir.resolve("data"), dir.resolve("shared.json"), emptyList()),
                    BackgroundTasks(),
                    scans,
                    saves,
                )
            val parts = asciidocEditingParts(images)
            assertNotNull(parts.insertImage)
            assertSame(AsciidocListKeys, parts.listKeys)
        } finally {
            scans.shutdown()
            saves.shutdown()
        }
    }

    @Test
    fun `closing the contribution shuts the image executors down`() {
        val made = mutableMapOf<String, ExecutorService>()
        val handle = contribution().contributeTo(mutableListOf()) { name -> recorded(made, name) }

        assertEquals(setOf("asciidoc-image-scans", "asciidoc-image-saves"), made.keys)
        made.values.forEach { assertFalse(it.isShutdown, "running while the window is open") }
        handle.close()

        made.forEach { (name, executor) -> assertTrue(executor.isShutdown, "$name shut down") }
    }

    private fun recorded(
        made: MutableMap<String, ExecutorService>,
        name: String,
    ): ExecutorService = NamedThreads.single(name).also { made[name] = it }

    @Test
    fun `it adds the link completion and the diagnostics for AsciiDoc files, and its handle closes them`() {
        val completions = mutableListOf<Pair<(Path) -> Boolean, CompletionSource>>()
        val diagnostics = mutableListOf<Triple<(Path) -> Boolean, String, DiagnosticsSource>>()
        val closed = mutableListOf<String>()
        val handle =
            contribution().contribute(
                { },
                { _: (Path) -> Boolean, _: FormatSource -> AutoCloseable {} },
                { applies: (Path) -> Boolean, source: CompletionSource ->
                    completions += applies to source
                    AutoCloseable { closed += "completion" }
                },
                { applies: (Path) -> Boolean, name: String, source: DiagnosticsSource ->
                    diagnostics += Triple(applies, name, source)
                    AutoCloseable { closed += "diagnostics" }
                },
                { null },
            )

        assertIs<AsciidocLinkCompletionSource>(completions.single().second)
        assertEquals("AsciiDoc", diagnostics.single().second)
        assertIs<AsciidocDiagnostics>(diagnostics.single().third)
        for (applies in listOf(completions.single().first, diagnostics.single().first)) {
            assertEquals(
                listOf(true, true, false, false),
                listOf("a.adoc", "b.asciidoc", "c.md", "/").map { applies(Path.of(it)) },
            )
        }
        assertEquals(emptyList(), closed, "nothing closed yet")

        handle.close()

        assertEquals(listOf("diagnostics", "completion"), closed)
    }

    @Test
    fun `handles are closed in the reverse order they were added`() {
        val closed = mutableListOf<String>()
        val handles = listOf("first", "second", "third").map { name -> AutoCloseable { closed += name } }

        handles.closeReversed()

        assertEquals(listOf("third", "second", "first"), closed)
    }

    @Test
    fun `it registers the table format source for AsciiDoc files and closing it closes that registration`() {
        val registered = mutableListOf<Triple<(Path) -> Boolean, FormatSource, MutableList<Boolean>>>()
        val handle =
            contribution().contribute(
                { },
                { appliesTo: (Path) -> Boolean, source: FormatSource ->
                    val closed = mutableListOf<Boolean>()
                    registered += Triple(appliesTo, source, closed)
                    AutoCloseable { closed += true }
                },
                { _: (Path) -> Boolean, _: CompletionSource -> AutoCloseable {} },
                { _: (Path) -> Boolean, _: String, _: DiagnosticsSource -> AutoCloseable {} },
                { null },
            )

        assertEquals(listOf(AsciidocTableFormatSource), registered.map { it.second }, "format sources registered")
        val (appliesTo, source, closed) = registered.single()
        assertEquals(
            listOf(true, true, false),
            listOf("/w/a.adoc", "/w/B.ASCIIDOC", "/w/a.md").map { appliesTo(Path.of(it)) },
        )
        assertEquals(emptyList(), closed, "open while the contribution is")
        handle.close()

        assertEquals(listOf(true), closed, "closed once with the contribution")
        assertSame(AsciidocTableFormatSource, source)
    }

    @Test
    fun `the editing parts have the table keys, the Insert Table hook and the Table menu`() {
        val parts = asciidocEditingParts()

        assertSame(AsciidocTableKeys, parts.tableKeys)
        assertNotNull(parts.insertTable)
        assertEquals(
            1,
            parts.extraMenuItems(RecordingEditor().apply { text = "|===\n| a\n|===" }, EditorMenuTarget(1, 3)).size,
        )
    }
}
