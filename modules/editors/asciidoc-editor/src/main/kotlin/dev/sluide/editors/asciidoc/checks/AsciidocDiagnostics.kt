package dev.sluide.editors.asciidoc.checks

import dev.sluide.editors.asciidoc.editing.links.MAX_ANCHOR_FILE_BYTES
import dev.sluide.editors.asciidoc.editing.links.URL_SCHEME
import dev.sluide.editors.asciidoc.editing.links.decodedTarget
import dev.sluide.editors.asciidoc.editing.links.isAsciidocName
import dev.sluide.editors.asciidoc.editing.links.previewRoot
import dev.sluide.editors.asciidoc.editing.links.realInside
import dev.sluide.editors.asciidoc.editing.links.resolveTarget
import dev.sluide.editors.asciidoc.engine.AsciidocConversions
import dev.sluide.editors.asciidoc.engine.AsciidocResult
import dev.sluide.editors.asciidoc.engine.EngineNotReady
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceSeverity
import dev.sluide.editors.markupediting.readSmallText
import java.nio.file.Files
import java.nio.file.Path

/**
 * The findings of one AsciiDoc file (ADR 0212): every problem Asciidoctor reports over the whole line it names (an
 * include problem on the `include::` line; none named: the first), code `asciidoctor`, and our own checks Asciidoctor
 * does not make, as warnings: a local `link:`, `image:` or `image::` target or an `xref:file` that does not exist
 * (`broken-link`; an image's relative to the document's `imagesdir`), and an `xref:file#id` whose AsciiDoc file has
 * no such id (`broken-anchor`, the other file converted by the [engine] under the same root; only a regular UTF-8
 * file of up to 1 MiB inside the root is read, a file behind a link out of the root is not).
 *
 * Which targets count is Asciidoctor's: a written macro is checked only when the page the conversion rendered has the
 * link or image it makes ([renderedReferences], on the lines of its block; what Asciidoctor renders as text, such as
 * a listing, an indented literal paragraph or `+...+`, has none). That is by value on those lines, so a macro that is
 * text and the same one that is a link in one paragraph are both checked: the one case left to a heuristic. A target
 * with an attribute reference or a URL is not checked, and neither is one that Asciidoctor changes when it renders it.
 * Internal references (`<<id>>`, `xref:#id`, an xref without extension or `#`) and missing includes are Asciidoctor's
 * own findings already.
 *
 * Only targets whose normalized path lies inside the root are looked up with [exists] (an absolute or outside target
 * would make the file system contact a host named in an untrusted document); the others are left unchecked. A
 * link inside the root that points to a network path is followed, as the app's other file listings do.
 * [projectFolder] gives the root the preview converts under.
 */
internal class AsciidocDiagnostics(
    private val engine: AsciidocConversions,
    private val projectFolder: () -> Path?,
    private val exists: (Path) -> Boolean = Files::exists,
) : DiagnosticsSource {
    override fun analyze(
        file: Path,
        text: String,
        cancelled: () -> Boolean,
    ): List<SourceDiagnostic> {
        val document = file.toAbsolutePath().normalize()
        val root = previewRoot(document, projectFolder()?.let { it.toAbsolutePath().normalize() })
        if (!engine.awaitReady(cancelled)) return emptyList()
        val result = convert(text, document, root) ?: return emptyList()
        if (cancelled()) return emptyList()
        val lines = text.split('\n')
        val starts = lineStarts(lines)
        val found = problems(result, lines, starts)
        val checks = Checks(document, root, result, cancelled)
        val rendered = renderedReferences(result.body)
        for (written in writtenReferences(text, starts)) {
            val value = renderedValue(written) ?: continue
            if (rendered.any { checks.renders(it, written, value) }) checks.check(written, value, found)
        }
        return found
    }

    private fun convert(
        text: String,
        file: Path,
        root: Path,
    ): AsciidocResult? =
        try {
            engine.convert(text, file, root)
        } catch (_: EngineNotReady) {
            null
        } catch (_: IllegalStateException) {
            null
        }

    private fun lineStarts(lines: List<String>): List<Int> {
        var offset = 0
        return lines.map { line -> offset.also { offset += line.length + 1 } }
    }

    private fun problems(
        result: AsciidocResult,
        lines: List<String>,
        starts: List<Int>,
    ): MutableList<SourceDiagnostic> =
        result.problems
            .mapTo(mutableListOf()) { problem ->
                val index = (problem.line ?: 0).coerceIn(0, lines.size - 1)
                val start = starts[index]
                SourceDiagnostic(
                    start,
                    start + lines[index].removeSuffix("\r").length,
                    problem.severity,
                    problem.message,
                    "asciidoctor",
                )
            }

    /** The state of one analysis: what was asked of the file system, and the other files' ids. */
    private inner class Checks(
        private val document: Path,
        private val root: Path,
        private val result: AsciidocResult,
        private val cancelled: () -> Boolean,
    ) {
        private val folder = document.parent
        private val existing = HashMap<Path, Boolean>()
        private val idsOfFile = HashMap<Path, Set<String>?>()

        /** The folder an image is relative to; null when the document's `imagesdir` is a URL or no path. */
        private val imageFolder: Path? by lazy {
            val dir = result.imagesdir
            when {
                dir == null -> folder
                URL_SCHEME.containsMatchIn(dir) -> null
                else -> resolveTarget(folder, decodedTarget(dir))
            }
        }

        /** Whether [reference] of the page is what Asciidoctor made of [written], whose rendered value is [value]. */
        fun renders(
            reference: RenderedReference,
            written: WrittenReference,
            value: String,
        ): Boolean {
            val image = written.macro.startsWith("image")
            if (reference.image != image || written.line !in reference.line until reference.end) return false
            val dir = result.imagesdir?.trimEnd('/')
            return reference.value == value || (image && dir != null && reference.value == "$dir/$value")
        }

        fun check(
            written: WrittenReference,
            value: String,
            found: MutableList<SourceDiagnostic>,
        ) {
            val target = written.target
            if ('{' in target || URL_SCHEME.containsMatchIn(target)) return
            val image = written.macro.startsWith("image")
            val xref = written.macro == "xref:" || written.macro == "<<"
            val path =
                if (xref) {
                    value.substringBefore('#')
                } else {
                    target.substringBefore('#').let { if (written.macro == "link:") it.substringBefore('?') else it }
                }
            // A target that starts with `#` is an internal reference: Asciidoctor reports it.
            if (path.isEmpty()) return
            val base = (if (image) imageFolder else folder) ?: return
            val resolved = resolveTarget(base, decodedTarget(path)) ?: return
            // Never ask the file system about a path outside the root (a `//host/share` or `/net/host` would connect).
            if (!resolved.startsWith(root)) return
            if (resolved != document && !existing.getOrPut(resolved) { exists(resolved) }) {
                val what = if (image) "Image not found" else "Link target not found"
                found += warning(written.start, written.start + target.length, "$what: $target", "broken-link")
                return
            }
            val hash = value.indexOf('#')
            if (!xref || hash < 0 || !isAsciidocName(path)) return
            val id = decodedTarget(value.substring(hash + 1))
            val ids = if (resolved == document) result.anchors.keys else idsOf(resolved) ?: return
            if (id.isNotEmpty() && id !in ids) {
                val at = written.start + target.indexOf('#')
                found += warning(at, written.start + target.length, "No id #$id in $path", "broken-anchor")
            }
        }

        /** The ids of the AsciiDoc file [path], none when it lies outside the root, is too big, unreadable or no text. */
        private fun idsOf(path: Path): Set<String>? =
            idsOfFile.getOrPut(path) {
                val real = realInside(path, root) ?: return@getOrPut null
                val text = readSmallText(real, MAX_ANCHOR_FILE_BYTES) ?: return@getOrPut null
                if (cancelled()) null else convert(text, real, root)?.let { it.anchors.keys }
            }

        private fun warning(
            start: Int,
            end: Int,
            message: String,
            code: String,
        ) = SourceDiagnostic(start, end, SourceSeverity.WARNING, message, code)
    }
}
