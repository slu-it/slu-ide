package dev.sluide.editors.markdown.editing.links

import dev.sluide.editors.intelligence.SourceCompletion
import dev.sluide.editors.markdown.MarkdownRenderer
import dev.sluide.editors.markdown.MathInline
import dev.sluide.editors.markdown.editing.isMarkdownSource
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Code
import org.commonmark.node.CustomNode
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/** Longest Markdown file whose headings are read for `other.md#` completion: 1 MiB. */
internal const val MAX_ANCHOR_FILE_BYTES = 1024 * 1024

/** A heading of a Markdown file: the [id] of its preview anchor, its [level] and plain [text]. */
internal class HeadingAnchor(
    val id: String,
    val level: Int,
    val text: String,
)

/** The headings of [markdown] with the ids the preview's `HeadingAnchorExtension` gives them, duplicates suffixed. */
internal fun headingAnchors(markdown: String): List<HeadingAnchor> =
    MarkdownRenderer.headingIds(markdown).map { (heading, id) -> HeadingAnchor(id, heading.level, plainText(heading)) }

/** The headings of the Markdown file [file] (`.md`, `.markdown`, `.mdx`, at most 1 MiB); none for anything else. */
internal fun anchorsOfFile(file: Path): List<HeadingAnchor> {
    if (!isMarkdownSource(file.fileName?.toString())) return emptyList()
    val bytes =
        try {
            if (!Files.isRegularFile(file)) return emptyList()
            Files.newInputStream(file).use { it.readNBytes(MAX_ANCHOR_FILE_BYTES + 1) }
        } catch (_: IOException) {
            return emptyList()
        }
    if (bytes.size > MAX_ANCHOR_FILE_BYTES) return emptyList()
    return headingAnchors(String(bytes, Charsets.UTF_8))
}

/**
 * The anchors whose id starts with the fixed part of the typed [fragment] (the part before its last word), as the
 * completion popup requires, in document order.
 */
internal fun anchorCompletions(
    anchors: List<HeadingAnchor>,
    fragment: String,
): List<SourceCompletion> {
    val fixed = fragment.dropLastWhile { it.isLetterOrDigit() || it == '_' }
    return anchors
        .filter { it.id.startsWith(fixed, ignoreCase = true) }
        .map { SourceCompletion(it.id, detail = "H${it.level} ${it.text}") }
}

private fun plainText(heading: Heading): String {
    val collected = StringBuilder()
    heading.accept(
        object : AbstractVisitor() {
            override fun visit(text: Text) {
                collected.append(text.literal)
            }

            override fun visit(code: Code) {
                collected.append(code.literal)
            }

            override fun visit(softLineBreak: SoftLineBreak) {
                collected.append(' ')
            }

            override fun visit(hardLineBreak: HardLineBreak) {
                collected.append(' ')
            }

            override fun visit(customNode: CustomNode) {
                if (customNode is MathInline) collected.append(customNode.tex) else super.visit(customNode)
            }
        },
    )
    return collected.toString().replace(Regex("\\s+"), " ").trim()
}
