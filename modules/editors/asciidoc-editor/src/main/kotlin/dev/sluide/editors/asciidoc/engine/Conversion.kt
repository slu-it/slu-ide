package dev.sluide.editors.asciidoc.engine

import dev.sluide.editors.intelligence.SourceSeverity
import org.asciidoctor.Asciidoctor
import org.asciidoctor.Attributes
import org.asciidoctor.Options
import org.asciidoctor.SafeMode
import org.asciidoctor.ast.Document
import org.asciidoctor.ast.StructuralNode
import org.jsoup.Jsoup
import java.nio.file.Path

/**
 * One conversion on the engine's Asciidoctor (ADR 0210): SECURE, with source lines, embedded with the title, under
 * the extensions [register] added. What the extensions and the log report goes into its [ConversionContext].
 */
internal class Conversion(
    private val asciidoctor: Asciidoctor,
    private val text: String,
    file: Path,
    root: Path,
) {
    private val context = ConversionContext(root.toAbsolutePath().normalize(), file.toAbsolutePath().normalize(), text)

    fun run(): AsciidocResult =
        ConversionContext.runWith(context) {
            try {
                val document = asciidoctor.load(text, options())
                val html = document.convert()
                val title = title(document)
                // After the conversion: an attribute set below the header or in an include counts as well.
                val stylesheet = document.getAttribute("stylesheet")?.toString()
                AsciidocResult(
                    PostPass.apply(html, title?.let { documentTitleLine(text) }),
                    context.diagrams.toList(),
                    included(),
                    problems(),
                    anchors(document),
                    title,
                    stylesheet,
                    stylesheet?.let { document.getAttribute("stylesdir")?.toString() },
                    document.getAttribute("imagesdir")?.toString(),
                )
            } catch (e: Throwable) {
                // Asciidoctor's parser recurses: a list nested a few hundred levels deep overflows the stack. The
                // instance stays usable afterwards (ADR 0210).
                val reason = e.message?.takeIf(String::isNotBlank) ?: e.javaClass.simpleName
                context.problems += AsciidocProblem(null, SourceSeverity.ERROR, "$FAILED_MESSAGE: $reason")
                AsciidocResult(FAILED_BODY, emptyList(), included(), problems(), emptyMap(), null, null, null, null)
            }
        }

    private fun options(): Options {
        val attributes =
            Attributes
                .builder()
                .attribute("showtitle", true)
                .attribute("relfilesuffix", ".adoc")
                .attribute("sectanchors", true)
                .attribute("attribute-missing", "warn")
                .build()
        return Options
            .builder()
            .safe(SafeMode.SECURE)
            .sourcemap(true)
            .standalone(false)
            .baseDir(context.mainFile.parent.toFile())
            .attributes(attributes)
            .build()
    }

    private fun included(): Set<Path> = context.occurrences.mapTo(linkedSetOf()) { it.file } + context.missing

    private fun problems(): List<AsciidocProblem> = context.problems.distinctBy { it.line to it.message }

    private fun anchors(document: Document): Map<String, Int> {
        val anchors = linkedMapOf<String, Int>()
        for ((id, node) in document.catalog.refs) {
            val cursor = (node as? StructuralNode)?.sourceLocation
            (cursor?.let(context::mainLine) ?: inlineAnchorLine(id))?.let { anchors[id] = it }
        }
        return anchors
    }

    /**
     * An inline anchor (`[[id]]`, `[[id ]]`, `[[id,text]]`, `anchor:id[]`, `[#id]#text#`) has no source line: it is
     * found by its text as Asciidoctor's parser finds it, in the main file or else in an included text (then on the
     * `include::` line). An id found nowhere is left out.
     */
    private fun inlineAnchorLine(id: String): Int? {
        val name = Regex.escape(id)
        val anchor = Regex("""\[\[$name(?:,| ?]])|anchor:$name\[|\[#$name[\].%,]""")
        return context.lineOf(anchor)
    }

    /** The header's title as plain text; Asciidoctor's doctitle falls back to the first section, this does not. */
    private fun title(document: Document): String? =
        document.getAttribute("doctitle")?.let { Jsoup.parse(document.doctitle).text() }

    companion object {
        private const val FAILED_MESSAGE = "Asciidoctor could not convert the document"
        private const val FAILED_BODY = """<div class="paragraph"><p>This document could not be rendered.</p></div>"""

        /** Adds the extensions and the log handler every conversion relies on; once per Asciidoctor instance. */
        fun register(asciidoctor: Asciidoctor) {
            asciidoctor
                .javaExtensionRegistry()
                .includeProcessor(RootIncludes())
                .treeprocessor(LineMarker())
                .treeprocessor(DiagramMarker())
            asciidoctor.registerLogHandler(ConversionLog)
        }
    }
}
