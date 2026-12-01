package dev.sluide.editors.jsonyaml.yaml

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/**
 * Shows YAML files (`.yml`, `.yaml`) as highlighted source, the side of the YAML preview ([YamlPreview], ADR 0079) a
 * [PreviewFileViewer] shows. GitHub Actions workflows (YAML files in `.github/workflows`) have their own viewer,
 * which their path picks.
 */
@Component
class YamlFileViewer :
    PreviewFileViewer(
        setOf("yml", "yaml"),
        CoreHighlighters.yaml,
        // Never shown: every view gets its own preview (newPreview).
        YamlPreview(),
        CommentSyntax.HASH,
    ) {
    override fun newPreview(): Preview = YamlPreview()

    override fun opensContent(name: String) = hasExtension(name)
}
