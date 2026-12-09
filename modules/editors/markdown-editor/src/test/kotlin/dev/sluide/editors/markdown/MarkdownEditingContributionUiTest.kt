package dev.sluide.editors.markdown

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.fullNodes
import dev.sluide.editors.intelligence.CompletionSource
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.markdown.checks.MarkdownLinkDiagnostics
import dev.sluide.editors.markdown.editing.MarkdownEditingExtension
import dev.sluide.editors.markdown.editing.MarkdownKeys
import dev.sluide.editors.markdown.editing.links.MarkdownLinkCompletionSource
import dev.sluide.editors.markdown.tables.ui.MarkdownTableFormatSource
import dev.sluide.editors.markupediting.ImageEditorExtension
import dev.sluide.editors.markupediting.RecordingEditor
import dev.sluide.editors.markupediting.WordCountExtension
import dev.sluide.projectdata.ProjectDataStore
import javafx.scene.Parent
import javafx.scene.control.IndexRange
import javafx.scene.control.Menu
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What [MarkdownEditingContribution] adds to its window: the editing extension with the tables' and the images' parts,
 * the image extension, the word count extension, and for Markdown files the tables' format source, the links'
 * completion source and the broken-link diagnostics source, which end with the contribution's handle. Needs a display: the extension builds the toolbar's buttons, which need the toolkit.
 * Nothing is shown.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MarkdownEditingContributionUiTest {
    @Start
    fun start(stage: Stage) {}

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    @TempDir
    lateinit var dir: Path

    @Test
    fun `it adds the extensions and the format, completion and diagnostics sources of Markdown files`() {
        val extensions = mutableListOf<CodeEditorExtension>()
        val formats = mutableListOf<Pair<(Path) -> Boolean, FormatSource>>()
        val completions = mutableListOf<Pair<(Path) -> Boolean, CompletionSource>>()
        val diagnostics = mutableListOf<Triple<(Path) -> Boolean, String, DiagnosticsSource>>()
        val closed = mutableListOf<String>()
        val contribution =
            MarkdownEditingContribution(
                ProjectDataStore(dir.resolve("data"), dir.resolve("shared.json"), emptyList()),
                BackgroundTasks(),
            )
        val handle =
            fx {
                contribution.contribute(
                    extensions::add,
                    { appliesTo, source ->
                        formats += appliesTo to source
                        AutoCloseable { closed += "format" }
                    },
                    { appliesTo, source ->
                        completions += appliesTo to source
                        AutoCloseable { closed += "completion" }
                    },
                    { appliesTo, name, source ->
                        diagnostics += Triple(appliesTo, name, source)
                        AutoCloseable { closed += "diagnostics" }
                    },
                    { dir },
                )
            }

        val images = extensions.filterIsInstance<ImageEditorExtension>().single()
        listOf("x.md", "X.MARKDOWN", "x.mdx").forEach { name ->
            val markdown = RecordingEditor(dir.resolve(name))
            assertNotNull(fx { images.extend(markdown) }, "the image extension takes $name")
            assertEquals(1, markdown.drops.size, name)
        }
        listOf("x.txt", "README", "x.md.bak").forEach { name ->
            assertNull(fx { images.extend(RecordingEditor(dir.resolve(name))) }, "the image extension leaves $name")
        }
        val wordCount = extensions.filterIsInstance<WordCountExtension>().single()
        listOf("x.md", "X.MARKDOWN", "x.mdx").forEach { name ->
            val status = fx { wordCount.extend(RecordingEditor(dir.resolve(name))) }
            assertNotNull(status, "the word count takes $name")
            fx { status.close() }
        }
        listOf("x.txt", "README", "x.md.bak").forEach { name ->
            assertNull(fx { wordCount.extend(RecordingEditor(dir.resolve(name))) }, "the word count leaves $name")
        }
        val editor =
            RecordingEditor().apply {
                text = "| a | b |\n|-|-|"
                selection = IndexRange(2, 2)
            }
        fx { extensions.filterIsInstance<MarkdownEditingExtension>().single().extend(editor) }
        val buttons =
            editor.toolbars
                .single()
                .item
                .flatMap { (it as ToolbarGroup).fullNodes }
                .flatMap { (it as Parent).childrenUnmodifiable }
        assertTrue(buttons.single { it.id == "markdown-table" }.isManaged, "the Table button: Insert Table is set")
        assertTrue(buttons.single { it.id == "markdown-image" }.isManaged, "the Image button: Insert Image is set")
        assertTrue(
            fx {
                editor.keys
                    .single { it.item.first == MarkdownKeys.TAB }
                    .item
                    .third()
            },
            "Tab in a table",
        )
        assertTrue(
            fx { editor.menus.single()(EditorMenuTarget(0, 2)) }.any { it is Menu && it.text == "Table" },
            "the Table submenu",
        )

        val (formatApplies, format) = formats.single()
        assertSame(MarkdownTableFormatSource, format)
        val (completionApplies, completion) = completions.single()
        assertIs<MarkdownLinkCompletionSource>(completion)
        val (diagnosticsApplies, diagnosticsName, diagnosticsSource) = diagnostics.single()
        assertEquals("Markdown", diagnosticsName)
        assertIs<MarkdownLinkDiagnostics>(diagnosticsSource)
        for (appliesTo in listOf(formatApplies, completionApplies, diagnosticsApplies)) {
            listOf("/w/a.md", "/w/B.MARKDOWN", "/w/c.mdx").forEach { assertTrue(appliesTo(Path.of(it)), it) }
            listOf("/w/a.txt", "/w/md", "/").forEach { assertFalse(appliesTo(Path.of(it)), it) }
        }
        handle.close()
        assertEquals(
            listOf("format", "completion", "diagnostics"),
            closed,
            "the contribution's handle ends the sources",
        )
    }
}
