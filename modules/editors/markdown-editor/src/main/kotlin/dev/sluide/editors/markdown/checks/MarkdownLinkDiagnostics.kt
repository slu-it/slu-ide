package dev.sluide.editors.markdown.checks

import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceSeverity
import dev.sluide.editors.markdown.MarkdownRenderer
import dev.sluide.editors.markdown.Step
import dev.sluide.editors.markdown.editing.MAX_ANCHOR_FILE_BYTES
import dev.sluide.editors.markdown.editing.readMarkdownText
import dev.sluide.editors.markdown.walk
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.Node
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

private val MARKDOWN_EXTENSIONS = setOf("md", "markdown", "mdx")

/**
 * The broken-link warnings of Markdown files (ADR 0206): every inline link, image and link reference definition of the
 * parsed document whose destination is a local file, or an anchor, that does not exist. Working on the parsed document,
 * links in code, code spans, HTML and front matter are none by construction. Remote links, other URI schemes,
 * scheme-relative links and empty destinations are not checked; see [classify] and [anchorsOf] for what counts.
 *
 * A destination is a file relative to the Markdown file's folder, or to [projectRoot] when it starts with `/` (the
 * folder while no project is open), or a `file:` URI. A `#anchor` is checked against this document's anchors, and
 * `other.md#anchor` against the anchors of that Markdown file, read up to [MAX_ANCHOR_FILE_BYTES] (a bigger or
 * unreadable file is not checked). Each path is asked of [exists] once per run. Runs off the FX thread.
 */
internal class MarkdownLinkDiagnostics(
    private val projectRoot: () -> Path?,
    private val exists: (Path) -> Boolean = { Files.exists(it) },
) : DiagnosticsSource {
    override fun analyze(
        file: Path,
        text: String,
        cancelled: () -> Boolean,
    ): List<SourceDiagnostic> {
        val document = MarkdownRenderer.parse(text, frontMatter = true, inlines = true)
        val run = Run(file.toAbsolutePath().normalize(), projectRoot(), document)
        document.walk { node ->
            if (cancelled()) return@walk Step.STOP
            when (node) {
                is Link -> {
                    inlineDestination(text, node, image = false)?.let { run.check(text, node.destination, it, false) }
                    Step.INTO
                }

                is Image -> {
                    inlineDestination(text, node, image = true)?.let { run.check(text, node.destination, it, true) }
                    Step.INTO
                }

                is LinkReferenceDefinition -> {
                    definitionDestination(text, node)?.let { run.check(text, node.destination, it, false) }
                    Step.OVER
                }

                else -> {
                    Step.INTO
                }
            }
        }
        return run.found.sortedBy { it.start }
    }

    /** The state of one analysis: what was asked of the file system, and what it found. */
    private inner class Run(
        private val file: Path,
        private val project: Path?,
        private val document: Node,
    ) {
        val found = mutableListOf<SourceDiagnostic>()
        private val existing = HashMap<Path, Boolean>()
        private val anchorsOfFile = HashMap<Path, Set<String>?>()
        private val ownAnchors by lazy { anchorsOf(document) }

        fun check(
            text: String,
            destination: String,
            raw: RawDestination,
            image: Boolean,
        ) {
            when (val target = classify(destination)) {
                LinkTo.Unchecked -> {}

                is LinkTo.Anchor -> {
                    if (!hasAnchor(ownAnchors, target.fragment)) {
                        add(
                            fragmentStart(text, raw),
                            raw.end,
                            "No heading #${target.fragment} in this file",
                            "broken-anchor",
                        )
                    }
                }

                is LinkTo.Local -> {
                    checkFile(text, target, raw, image)
                }
            }
        }

        private fun checkFile(
            text: String,
            target: LinkTo.Local,
            raw: RawDestination,
            image: Boolean,
        ) {
            val written = target.path
            val what = if (image) "Image not found" else "Link target not found"
            if (written == null) {
                add(raw.start, raw.end, "$what: ${target.written}", "broken-link")
                return
            }
            val path = resolve(target, written) ?: return
            if (path != file && !existing.getOrPut(path) { exists(path) }) {
                add(raw.start, raw.end, "$what: ${target.written}", "broken-link")
                return
            }
            val fragment = target.fragment
            if (fragment.isNullOrEmpty() || !isMarkdownFile(path)) return
            val anchors = if (path == file) ownAnchors else anchorsOfFile.getOrPut(path) { readAnchors(path) }
            if (anchors != null && !hasAnchor(anchors, fragment)) {
                val where = if (path == file) "this file" else target.written
                add(fragmentStart(text, raw), raw.end, "No heading #$fragment in $where", "broken-anchor")
            }
        }

        /** The file [target] names, none for a path the file system refuses. */
        private fun resolve(
            target: LinkTo.Local,
            written: String,
        ): Path? {
            val folder = file.parent ?: return null
            return try {
                when {
                    target.absolute -> Path.of(written)
                    written.startsWith("/") -> (project ?: folder).resolve(written.trimStart('/'))
                    else -> folder.resolve(written)
                }.normalize()
            } catch (_: InvalidPathException) {
                null
            }
        }

        private fun add(
            start: Int,
            end: Int,
            message: String,
            code: String,
        ) {
            found += SourceDiagnostic(start, end, SourceSeverity.WARNING, message, code)
        }
    }

    private fun isMarkdownFile(path: Path) =
        path.fileName
            ?.toString()
            ?.substringAfterLast('.', "")
            ?.lowercase() in MARKDOWN_EXTENSIONS

    /** Where the `#anchor` starts in the written destination [raw]; its start when it has no `#` itself. */
    private fun fragmentStart(
        text: String,
        raw: RawDestination,
    ) = (raw.start until raw.end).firstOrNull { text[it] == '#' } ?: raw.start

    private fun hasAnchor(
        anchors: Set<String>,
        fragment: String,
    ) = fragment.isEmpty() || fragment == "top" || fragment in anchors

    /** The anchors of the Markdown file [path], none when it is too big, unreadable or no text. */
    private fun readAnchors(path: Path): Set<String>? =
        readMarkdownText(path)?.let { anchorsOf(MarkdownRenderer.parse(it, frontMatter = true)) }
}
