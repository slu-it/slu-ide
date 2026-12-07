package dev.sluide.editors.markdown.editing.links

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.CompletionSource
import dev.sluide.editors.intelligence.SourceCompletions
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

/** Runs each task on a new virtual thread named for the link completion, whose failures are logged (ADR 0060). */
internal val linkCompletionThreads = Executor { NamedThreads.virtual("markdown-link-completion", it) }

/**
 * Completion inside link and image destinations of Markdown sources (ADR 0206, [linkContext] says where): the entries
 * of the typed folder ([pathCompletions]), and behind `#` the headings of this document (its current text) or of the
 * linked Markdown file ([headingAnchors]). It reads the editor on the FX thread, where it is called, and lists folders
 * and reads the other file on [executor]. [projectFolder] is the root of `/`-leading paths; without a project it is
 * the Markdown file's folder.
 */
internal class MarkdownLinkCompletionSource(
    private val projectFolder: () -> Path?,
    private val executor: Executor = linkCompletionThreads,
) : CompletionSource {
    override val triggerCharacters: List<String> get() = listOf("(", "/", "#")

    override fun complete(
        editor: ExtensibleCodeEditor,
        caret: Int,
    ): CompletableFuture<SourceCompletions>? {
        val text = editor.text
        val context = linkContext(text, caret) ?: return null
        val markdownFolder =
            editor.file.value
                .toAbsolutePath()
                .normalize()
                .parent ?: return null
        val root = projectFolder()?.let { it.toAbsolutePath().normalize() } ?: markdownFolder
        return CompletableFuture.supplyAsync({ items(context, text, markdownFolder, root) }, executor)
    }

    private fun items(
        context: LinkContext,
        text: String,
        markdownFolder: Path,
        root: Path,
    ): SourceCompletions {
        val fragment =
            context.fragment ?: return SourceCompletions(context.anchor, pathCompletions(context, markdownFolder, root))
        val anchors =
            if (context.path.isEmpty()) {
                headingAnchors(text)
            } else {
                try {
                    val base = if (context.path.startsWith("/")) root else markdownFolder
                    anchorsOfFile(base.resolve(decodePath(context.path).trimStart('/')).normalize())
                } catch (_: InvalidPathException) {
                    emptyList()
                }
            }
        return SourceCompletions(context.anchor, anchorCompletions(anchors, fragment))
    }
}
