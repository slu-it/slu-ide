package dev.sluide.editors.markdown.checks

import dev.sluide.editors.markdown.MarkdownRenderer
import dev.sluide.editors.markdown.Step
import dev.sluide.editors.markdown.walk
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Node
import org.jsoup.Jsoup

/**
 * The targets of `#anchor` links in the parsed [document] (ADR 0206):
 * - the id of every heading as the preview makes it, [MarkdownRenderer.headingIds] (the completion's rule too);
 * - the `id` attribute of any element and the `name` attribute of an `<a>` in HTML blocks and inline HTML, read by
 *   jsoup. A `name` on `<a>` counts as it does on GitHub; Thoreau's own preview drops `name` (its sanitiser), so such a
 *   link scrolls there only in other renderers.
 * Fenced and indented code, code spans and front matter hold no anchors.
 */
internal fun anchorsOf(document: Node): Set<String> {
    val anchors = HashSet<String>()
    MarkdownRenderer.headingIds(document).forEach { (_, id) -> anchors += id }
    document.walk { node ->
        when (node) {
            is HtmlBlock -> {
                htmlAnchors(node.literal, anchors)
                Step.OVER
            }

            is HtmlInline -> {
                htmlAnchors(node.literal, anchors)
                Step.OVER
            }

            else -> {
                Step.INTO
            }
        }
    }
    return anchors
}

private fun htmlAnchors(
    html: String,
    anchors: MutableSet<String>,
) {
    // Cheap test first: parsing every inline tag would cost more than the rest of the check.
    if (!html.contains("id", ignoreCase = true) && !html.contains("name", ignoreCase = true)) return
    val body = Jsoup.parseBodyFragment(html).body()
    body.select("[id]").forEach { anchors += it.id() }
    body.select("a[name]").forEach { anchors += it.attr("name") }
}
