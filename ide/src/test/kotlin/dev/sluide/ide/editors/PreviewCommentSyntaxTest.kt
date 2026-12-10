package dev.sluide.ide.editors

import dev.sluide.editors.asciidoc.AsciidocFileViewer
import dev.sluide.editors.bicep.BicepFileViewer
import dev.sluide.editors.githubactions.WorkflowFileViewer
import dev.sluide.editors.html.HtmlFileViewer
import dev.sluide.editors.image.SvgFileViewer
import dev.sluide.editors.jsonyaml.json.JsonFileViewer
import dev.sluide.editors.jsonyaml.yaml.YamlFileViewer
import dev.sluide.editors.markdown.MarkdownFileViewer
import dev.sluide.editors.mermaid.MermaidFileViewer
import dev.sluide.editors.notebook.NotebookFileViewer
import dev.sluide.editors.plantuml.preview.PlantUmlFileViewer
import dev.sluide.editors.table.CookiesFileViewer
import dev.sluide.editors.table.CsvFileViewer
import dev.sluide.editors.xml.XmlFileViewer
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
                MarkdownFileViewer(AllHighlighters.registry, TestFences.registry) to CommentSyntax.XML,
                SvgFileViewer() to CommentSyntax.XML,
                CsvFileViewer() to CommentSyntax.NONE,
                JsonFileViewer() to CommentSyntax.NONE,
                XmlFileViewer() to CommentSyntax.XML,
                YamlFileViewer() to CommentSyntax.HASH,
                NotebookFileViewer(AllHighlighters.registry, TestFences.rendering()) to CommentSyntax.NONE,
                MermaidFileViewer(AllHighlighters.registry) to CommentSyntax.MERMAID,
                CookiesFileViewer() to CommentSyntax.NONE,
                BicepFileViewer(AllHighlighters.registry) to CommentSyntax.SLASHES,
                WorkflowFileViewer() to CommentSyntax.HASH,
                PlantUmlFileViewer(AllHighlighters.registry) to CommentSyntax.PLANTUML,
                // Its constructor takes the module's internal engine: the bean of the viewer scan.
                allViewers.filterIsInstance<AsciidocFileViewer>().single() to CommentSyntax.LINE_SLASHES,
            )
        for ((viewer, comment) in expected) assertEquals(comment, viewer.comment, viewer::class.simpleName)
    }
}
