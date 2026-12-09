package dev.sluide.editors.asciidoc.engine

import org.asciidoctor.ast.Block
import org.asciidoctor.ast.DescriptionList
import org.asciidoctor.ast.Document
import org.asciidoctor.ast.StructuralNode
import org.asciidoctor.extension.Treeprocessor

/**
 * Replaces each PlantUML or Mermaid block (style `plantuml`, `puml` or `mermaid`, or `source` with one of them as
 * language) by a passthrough `<pre data-asciidoc-diagram="<language>" data-line="<line>">` with the escaped code,
 * which the preview draws, and records a [DiagramBlock]. The block's title and id are dropped (ADR 0210). Blocks in
 * table cells stay listings.
 */
internal class DiagramMarker : Treeprocessor() {
    override fun process(document: Document): Document {
        val context = checkNotNull(ConversionContext.current()) { "A tree processor outside a conversion" }
        replaceIn(document, context)
        return document
    }

    private fun replaceIn(
        parent: StructuralNode,
        context: ConversionContext,
    ) {
        if (parent is DescriptionList) {
            for (entry in parent.items) entry.description?.let { replaceIn(it, context) }
            return
        }
        // A table keeps its cells out of its blocks: diagrams in AsciiDoc cells are not reached.
        val blocks = parent.blocks
        for (index in blocks.indices) {
            val block = blocks[index]
            val language = diagramLanguage(block)
            if (language == null || block !is Block) {
                replaceIn(block, context)
                continue
            }
            val line = context.mainLine(block.sourceLocation)
            // A delimited block's cursor is its opening delimiter, a paragraph's its first line. An included block
            // sits on the include line, which is no delimiter.
            val opens = DELIMITER.matches(context.lineText(line).trimEnd())
            context.diagrams += DiagramBlock(language, block.source, line, if (opens) line + 1 else line)
            val html = """<pre data-asciidoc-diagram="$language" data-line="$line">${escape(block.source)}</pre>"""
            blocks[index] = createBlock(parent, "pass", html)
        }
    }

    private fun diagramLanguage(node: StructuralNode): String? {
        if (node.context != "listing" && node.context != "literal") return null
        val style = node.style?.lowercase()
        if (style in LANGUAGES) return style
        val language = (node.getAttribute("language") as? String)?.lowercase()
        return language.takeIf { style == "source" && it in LANGUAGES }
    }

    private fun escape(code: String) = code.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private companion object {
        val LANGUAGES = setOf("plantuml", "puml", "mermaid")

        /**
         * The delimiters that open a listing or a literal block, as Asciidoctor 2.0.26 tells them
         * (`Parser.is_delimited_block?`): an open block (`--`, styled as one), four or more `-` or `.`, and a fence
         * of exactly three backticks with an optional language.
         */
        val DELIMITER = Regex("""--|-{4,}|\.{4,}|```(?!`).*""")
    }
}
