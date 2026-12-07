package dev.sluide.editors.markdown.checks

import dev.sluide.editors.markdown.Step
import dev.sluide.editors.markdown.walk
import org.commonmark.ext.heading.anchor.HeadingAnchorExtension
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Node
import org.commonmark.node.Text
import org.commonmark.renderer.html.AttributeProvider
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup

/**
 * The targets of `#anchor` links in the parsed [document] (ADR 0206):
 * - the id of every heading as the preview makes it: the headings go through the very `HeadingAnchorExtension` the
 *   preview renders with, in document order, so duplicates get the same `-1`, `-2` suffixes. Only the heading's text
 *   and code matter to the id, so each heading is passed on as a copy with just these (a flat document, so that deeply
 *   nested input cannot overflow the renderer's recursion);
 * - the `id` attribute of any element and the `name` attribute of an `<a>` in HTML blocks and inline HTML, read by
 *   jsoup. A `name` on `<a>` counts as it does on GitHub; Thoreau's own preview drops `name` (its sanitiser), so such a
 *   link scrolls there only in other renderers.
 * Fenced and indented code, code spans and front matter hold no anchors.
 */
internal fun anchorsOf(document: Node): Set<String> {
    val anchors = HashSet<String>()
    val headings = Document()
    document.walk { node ->
        when (node) {
            is Heading -> {
                headings.appendChild(headingCopy(node, anchors))
                Step.OVER
            }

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
    if (headings.firstChild != null) {
        HtmlRenderer
            .builder()
            .extensions(listOf(HeadingAnchorExtension.create()))
            .attributeProviderFactory {
                AttributeProvider { node, _, attributes ->
                    if (node is Heading) attributes["id"]?.let(anchors::add)
                }
            }.build()
            .render(headings)
    }
    return anchors
}

/** A heading of [original]'s level with its texts and code, which is all that its id is made of; HTML in it adds to [anchors]. */
private fun headingCopy(
    original: Heading,
    anchors: MutableSet<String>,
): Heading {
    val copy = Heading()
    copy.level = original.level
    original.walk { child ->
        when (child) {
            is Text -> copy.appendChild(Text(child.literal))
            is Code -> copy.appendChild(Code(child.literal))
            is HtmlInline -> htmlAnchors(child.literal, anchors)
        }
        Step.INTO
    }
    return copy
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
