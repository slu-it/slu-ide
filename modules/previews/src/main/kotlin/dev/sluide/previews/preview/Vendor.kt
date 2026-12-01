package dev.sluide.previews.preview

/**
 * The JavaScript libraries bundled in `vendor/` for the previews (versions in `vendor/README.md`) as page assets, read
 * once when first needed ([text]). Pages are loaded from strings and cannot reference files in the jar, so they get
 * the libraries inline and KaTeX's fonts as `data:` URIs.
 */
internal object Vendor {
    /** KaTeX's stylesheet, its woff fonts inlined ([text]). */
    val KATEX_STYLE = PageAsset("/dev/sluide/previews/vendor/katex/katex.min.css", PageAsset.Kind.STYLE)

    val KATEX =
        PageAsset("/dev/sluide/previews/vendor/katex/katex.min.js", PageAsset.Kind.SCRIPT, "sluide.renderMath();")

    val MERMAID =
        PageAsset(
            "/dev/sluide/previews/vendor/mermaid/mermaid.min.js",
            PageAsset.Kind.SCRIPT,
            "sluide.renderDiagrams();",
        )

    /** GitHub's workflow parser with our entry (`sluideWorkflowParser`), built from `src/main/js/workflow-parser`. */
    private val WORKFLOW_PARSER =
        PageAsset("/dev/sluide/previews/vendor/workflow-parser/workflow-parser.min.js", PageAsset.Kind.SCRIPT)

    val katexJs: String get() = KATEX.text()

    val mermaidJs: String get() = MERMAID.text()

    val workflowParserJs: String get() = WORKFLOW_PARSER.text()

    val katexCss: String get() = KATEX_STYLE.text()
}
