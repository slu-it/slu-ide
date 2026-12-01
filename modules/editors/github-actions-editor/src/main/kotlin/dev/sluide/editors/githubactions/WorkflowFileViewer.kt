package dev.sluide.editors.githubactions

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.PathFileViewer
import dev.sluide.editors.core.isInFolders
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * Shows GitHub Actions workflows, YAML files (`.yml`, `.yaml`) directly in a `.github/workflows` folder (ADR 0074), as
 * highlighted YAML and, one click away, the workflow drawn as a graph ([WorkflowPreview], ADR 0075). Other YAML files
 * stay with the YAML viewer.
 */
@Component
class WorkflowFileViewer :
    PreviewFileViewer(
        setOf("yml", "yaml"),
        CoreHighlighters.yaml,
        // Never shown: every view gets its own preview (newPreview).
        WorkflowPreview(WebViewWorkflowParser.shared),
        CommentSyntax.HASH,
    ),
    PathFileViewer {
    override fun matchesPath(file: Path): Boolean = isInFolders(file, ".github", "workflows")

    override fun canOpen(file: Path): Boolean = matchesPath(file) && super.canOpen(file)

    override fun newPreview(): Preview = WorkflowPreview(WebViewWorkflowParser.shared)
}
