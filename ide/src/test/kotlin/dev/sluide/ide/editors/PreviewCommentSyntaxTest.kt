package dev.sluide.ide.editors

import dev.sluide.editors.html.HtmlFileViewer
import dev.sluide.editors.image.SvgFileViewer
import dev.sluide.editors.jsonyaml.json.JsonFileViewer
import dev.sluide.editors.jsonyaml.yaml.YamlFileViewer
import dev.sluide.editors.plantuml.preview.PlantUmlFileViewer
import dev.sluide.editors.table.CookiesFileViewer
import dev.sluide.editors.table.CsvFileViewer
import dev.sluide.editors.xml.XmlFileViewer
import dev.sluide.ide.TestHighlighters
import dev.sluide.previews.bicep.BicepFileViewer
import dev.sluide.previews.markdown.MarkdownFileViewer
import dev.sluide.previews.markdown.MermaidFileViewer
import dev.sluide.previews.notebook.NotebookFileViewer
import dev.sluide.previews.workflow.WorkflowFileViewer
import dev.sluide.textediting.CommentSyntax
import kotlin.test.Test
import kotlin.test.assertEquals

/** How the source of each preview viewer comments out lines (Shortcut+/). Add a row per viewer. */
class PreviewCommentSyntaxTest {
    @Test
    fun `preview viewers comment out lines of their source`() {
        val expected =
            mapOf(
                HtmlFileViewer() to CommentSyntax.XML,
                MarkdownFileViewer(TestHighlighters.registry, TestFences.registry) to CommentSyntax.XML,
                SvgFileViewer() to CommentSyntax.XML,
                CsvFileViewer() to CommentSyntax.NONE,
                JsonFileViewer() to CommentSyntax.NONE,
                XmlFileViewer() to CommentSyntax.XML,
                YamlFileViewer() to CommentSyntax.HASH,
                NotebookFileViewer(TestHighlighters.registry, TestFences.rendering()) to CommentSyntax.NONE,
                MermaidFileViewer(TestHighlighters.registry) to CommentSyntax.MERMAID,
                CookiesFileViewer() to CommentSyntax.NONE,
                BicepFileViewer(TestHighlighters.registry) to CommentSyntax.SLASHES,
                WorkflowFileViewer() to CommentSyntax.HASH,
                PlantUmlFileViewer(AllHighlighters.registry) to CommentSyntax.PLANTUML,
            )
        for ((viewer, comment) in expected) assertEquals(comment, viewer.comment, viewer::class.simpleName)
    }
}
