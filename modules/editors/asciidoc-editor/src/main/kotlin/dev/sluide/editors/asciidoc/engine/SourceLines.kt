package dev.sluide.editors.asciidoc.engine

import org.asciidoctor.ast.DescriptionList
import org.asciidoctor.ast.Document
import org.asciidoctor.ast.StructuralNode
import org.asciidoctor.ast.Table
import org.asciidoctor.extension.Treeprocessor

/**
 * Gives every block the role `sluide-line-<line>` with its 0-based line in the main file ([ConversionContext.mainLine]),
 * which [PostPass] turns into `data-line`. Asciidoctor writes no role on table cells, `dt` and `dd`; the blocks
 * inside AsciiDoc cells and descriptions are marked.
 */
internal class LineMarker : Treeprocessor() {
    override fun process(document: Document): Document {
        val context = checkNotNull(ConversionContext.current()) { "A tree processor outside a conversion" }
        walkBlocks(document) { node ->
            node.sourceLocation?.let { node.addRole("$ROLE_PREFIX${context.mainLine(it)}") }
        }
        return document
    }

    companion object {
        const val ROLE_PREFIX = "sluide-line-"
    }
}

/** Runs [visit] on every block below [parent] in page order, into list items, descriptions and AsciiDoc cells. */
internal fun walkBlocks(
    parent: StructuralNode,
    visit: (StructuralNode) -> Unit,
) {
    val children =
        when (parent) {
            is Table -> {
                val rows = parent.header + parent.body + parent.footer
                rows.flatMap { it.cells }.mapNotNull { it.innerDocument }.flatMap { it.blocks }
            }

            is DescriptionList -> {
                parent.items.mapNotNull { it.description }
            }

            else -> {
                parent.blocks
            }
        }
    for (child in children) {
        visit(child)
        walkBlocks(child, visit)
    }
}

/**
 * The 0-based line of the document title (`= Title`) in [text], null when the header does not start with one.
 * Asciidoctor's API has no line for the title, so this skips what its header parser skips before the title: blank
 * lines, comments and comment blocks, attribute entries, block attribute and anchor lines, block titles.
 */
internal fun documentTitleLine(text: String): Int? {
    val lines = text.lines()
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        when {
            COMMENT_BLOCK.matches(line) -> {
                val end = (index + 1 until lines.size).firstOrNull { lines[it] == line } ?: return null
                index = end + 1
                continue
            }

            line.isBlank() || SKIPPED.containsMatchIn(line) -> {
                index++
            }

            else -> {
                return if (TITLE.containsMatchIn(line)) index else null
            }
        }
    }
    return null
}

private val COMMENT_BLOCK = Regex("/{4,}")

// A line comment (`//`, not `///`), an attribute entry (`:name:`, `:!name:`), a block attribute or anchor line
// (`[...]`) and a block title (`.Title`).
private val SKIPPED = Regex("""^(?://(?!/)|:!?\w[\w-]*!?:(?:\s|$)|\[.*]\s*$|\.[^.\s])""")
private val TITLE = Regex("""^[=#]\s+\S""")
