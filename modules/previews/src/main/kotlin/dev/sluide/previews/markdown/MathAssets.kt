package dev.sluide.previews.markdown

import dev.sluide.previews.preview.PageAsset

/**
 * What a Markdown page with math ([MarkdownMath], `.math`) loads: KaTeX (bundled in `markdown/vendor/katex`, versions in
 * its `README.md`) and the call that typesets the page's math. KaTeX's stylesheet gets its woff fonts inlined.
 */
internal object MathAssets {
    val KATEX_STYLE = PageAsset("/dev/sluide/previews/markdown/vendor/katex/katex.min.css", PageAsset.Kind.STYLE)

    val KATEX =
        PageAsset(
            "/dev/sluide/previews/markdown/vendor/katex/katex.min.js",
            PageAsset.Kind.SCRIPT,
            "sluide.renderMath();",
        )

    /** In the order a page loads them. */
    val all = listOf(KATEX_STYLE, KATEX)
}
