package dev.sluide.editors.asciidoc.editing.links

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.asciidoc.editing.AsciidocLinkSyntax
import dev.sluide.editors.asciidoc.engine.AsciidocConversions
import dev.sluide.editors.asciidoc.engine.AsciidocResult
import dev.sluide.editors.asciidoc.engine.EngineNotReady
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.CompletionSource
import dev.sluide.editors.intelligence.SourceCompletion
import dev.sluide.editors.intelligence.SourceCompletions
import dev.sluide.editors.markupediting.FolderEntry
import dev.sluide.editors.markupediting.listFolder
import dev.sluide.editors.markupediting.readSmallText
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

/** Runs each task on a new virtual thread named for the link completion, whose failures are logged (ADR 0060). */
internal val linkCompletionThreads = Executor { NamedThreads.virtual("asciidoc-link-completion", it) }

/**
 * Completion inside the targets of AsciiDoc's link macros (ADR 0212, [asciidocLinkContext] says where): after `xref:`,
 * `include::`, `image::`, `image:` and `link:` the entries of the typed folder, relative to the document (an image's
 * to its `imagesdir`; an include's only inside the root, as `RootIncludes` reads), and after `<<`, `xref:#` and
 * `xref:file#` the ids of this document or of that AsciiDoc file, from a conversion by the [engine]. It reads the
 * editor on the FX thread, where it is called, and lists folders, reads the other file and converts on [executor],
 * waiting for the engine until the future is cancelled or [engineWait] (the backend's 2 s, after which it drops the
 * future) has passed since the request, so that no thread waits on for a cold engine. [projectFolder] gives the root
 * the preview converts under. A path needs the engine only for an image's `imagesdir`.
 */
internal class AsciidocLinkCompletionSource(
    private val engine: AsciidocConversions,
    private val projectFolder: () -> Path?,
    private val executor: Executor = linkCompletionThreads,
    private val engineWait: Duration = Duration.ofSeconds(2),
    private val list: (Path, String) -> List<FolderEntry> = ::listFolder,
) : CompletionSource {
    override val triggerCharacters: List<String> get() = listOf(":", "/", "#", "<")

    override fun complete(
        editor: ExtensibleCodeEditor,
        caret: Int,
    ): CompletableFuture<SourceCompletions>? {
        val text = editor.text
        val context = asciidocLinkContext(text, caret) ?: return null
        val file =
            editor.file.value
                .toAbsolutePath()
                .normalize()
        val folder = file.parent ?: return null
        val root = previewRoot(file, projectFolder()?.let { it.toAbsolutePath().normalize() })
        val future = CompletableFuture<SourceCompletions>()
        val deadline = System.nanoTime() + engineWait.toNanos()
        val cancelled = { future.isCancelled || System.nanoTime() - deadline >= 0 }
        executor.execute {
            try {
                val items = Completion(context, text, file, folder, root, cancelled).items()
                future.complete(SourceCompletions(context.anchor, items))
            } catch (e: Throwable) {
                future.completeExceptionally(e)
            }
        }
        return future
    }

    private inner class Completion(
        private val context: AsciidocLinkContext,
        private val text: String,
        private val file: Path,
        private val folder: Path,
        private val root: Path,
        private val cancelled: () -> Boolean,
    ) {
        fun items(): List<SourceCompletion> {
            val fragment = context.fragment ?: return paths()
            return if (context.path.isEmpty()) {
                anchors(convert(text, file), fragment)
            } else {
                otherAnchors(fragment)
            }
        }

        /** The result of converting [source], null when the engine is not ready in time or cannot convert. */
        private fun convert(
            source: String,
            of: Path,
        ): AsciidocResult? {
            if (!engine.awaitReady(cancelled)) return null
            return try {
                engine.convert(source, of, root)
            } catch (_: EngineNotReady) {
                null
            } catch (_: IllegalStateException) {
                null
            }
        }

        private fun paths(): List<SourceCompletion> {
            val base = base() ?: return emptyList()
            // Split at the typed slashes, not at a decoded %2F: that one belongs to the name being typed.
            val slash = context.path.lastIndexOf('/') + 1
            val typedFolder = resolveTarget(base, decodedTarget(context.path.substring(0, slash))) ?: return emptyList()
            val fixed = decodedTarget(context.path.substring(slash)).dropLastWhile { it.isLetterOrDigit() || it == '_' }
            if (context.macro == "include::" && realInside(typedFolder, root) == null) return emptyList()
            // A typed escape is a written form: the popup filters by the label, so it is written the same way.
            val written = context.path.substring(slash) != decodedTarget(context.path.substring(slash))
            return list(typedFolder, fixed).map { (name, directory) ->
                val suffix = if (directory) "/" else ""
                // The `./` that keeps a `%` from starting the target is needed only where the target starts.
                val encoded = AsciidocLinkSyntax.encoded(name).let { if (slash > 0) it.removePrefix("./") else it }
                val escaped = encoded + suffix
                SourceCompletion(if (written) escaped else name + suffix, escaped, if (directory) "Folder" else null)
            }
        }

        /** The folder the typed path is relative to: the document's, an image's behind its `imagesdir` when that lies inside the root. */
        private fun base(): Path? {
            if (!context.isImage) return folder
            val imagesdir = (convert(text, file) ?: return null).imagesdir ?: return folder
            if (URL_SCHEME.containsMatchIn(imagesdir)) return null
            // The document chooses this folder, so it is opened only inside the root (docs/safety.md, "Untrusted input").
            return resolveTarget(folder, decodedTarget(imagesdir))?.takeIf { it.startsWith(root) }
        }

        private fun otherAnchors(fragment: String): List<SourceCompletion> {
            val target = resolveTarget(folder, decodedTarget(context.path)) ?: return emptyList()
            if (target == file) return anchors(convert(text, file), fragment)
            if (!isAsciidocName(target.fileName?.toString())) return emptyList()
            val real = realInside(target, root) ?: return emptyList()
            val other = readSmallText(real, MAX_ANCHOR_FILE_BYTES) ?: return emptyList()
            return anchors(convert(other, real), fragment)
        }

        /** The ids of [result] that start with the fixed part of the typed fragment, in document order. */
        private fun anchors(
            result: AsciidocResult?,
            fragment: String,
        ): List<SourceCompletion> {
            val fixed = fragment.dropLastWhile { it.isLetterOrDigit() || it == '_' }
            return result
                ?.anchors
                .orEmpty()
                .entries
                .sortedBy { it.value }
                .filter { it.key.startsWith(fixed, ignoreCase = true) }
                .map { SourceCompletion(it.key, detail = "Line ${it.value + 1}") }
        }
    }
}
