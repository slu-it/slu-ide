package dev.sluide.editors.intelligence.ui

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.AttachedSource
import dev.sluide.editors.intelligence.HoverSource
import javafx.application.Platform
import javafx.scene.Node
import javafx.scene.control.MenuItem
import java.util.concurrent.Executor

private val log = System.getLogger(SourceHoverProvider::class.java.name)

/**
 * A [HoverSource] as a hover provider of one editor: asked on the FX thread, it runs the source on [executor] over a
 * snapshot of the text and brings the Markdown back through [dispatch] as one section ([render]). FX thread, except the
 * source.
 */
internal class SourceHoverProvider(
    private val editor: ExtensibleCodeEditor,
    private val source: HoverSource,
    private val executor: Executor,
    private val dispatch: (Runnable) -> Unit,
    private val render: (List<DocBlock>) -> Node,
) : HoverProvider,
    AutoCloseable {
    /** The questions not answered yet: a change of the text, [dropAnswersOut] and [close] cancel them. */
    private val open = mutableSetOf<Question>()
    private val changes = editor.onTextChange { dropAnswersOut() }

    /** One question; [cancelled] is read on the source's thread, and drops the answer. */
    private class Question {
        @Volatile
        var cancelled = false
    }

    override fun hover(
        offset: Int,
        done: (List<Node>?) -> Unit,
    ): AutoCloseable {
        val file = editor.file.value
        val text = editor.text
        val question = Question()
        open += question
        executor.execute {
            val outcome = runCatching { source.hover(file, text, offset) { question.cancelled } }
            dispatch {
                open -= question
                if (question.cancelled) return@dispatch
                outcome.onFailure {
                    log.log(
                        System.Logger.Level.WARNING,
                        "A hover source failed: ${it.javaClass.name}",
                    )
                }
                val blocks = outcome.getOrNull()?.let(::markdownBlocks).orEmpty()
                done(if (blocks.isEmpty()) null else listOf(render(blocks)))
            }
        }
        return AutoCloseable { question.cancelled = true }
    }

    /** The answers out now were asked for another text or file: the source is told to stop, they are dropped. */
    fun dropAnswersOut() {
        // Each leaves the set when its answer comes back, dropped.
        open.forEach { it.cancelled = true }
    }

    override fun close() {
        changes.close()
        dropAnswersOut()
    }
}

/**
 * The hover of an editor no language server serves, from a [HoverSource] (ADR 0145 amendment): a section after the
 * diagnostics' in the editor's one source hover popup ([SourceHoverPopups]). FX thread.
 *
 * @param executor runs each question; a virtual thread per question by default.
 * @param dispatch brings an answer back to the FX thread.
 * @param render the section of an answer's Markdown; [MarkupView] in the app.
 * @param hover the popup, if this is the first of the editor's sources to add a section.
 */
internal class SourceHoverFeature(
    private val executor: Executor = Executor { Thread.ofVirtual().name("hover-source").start(it) },
    private val dispatch: (Runnable) -> Unit = Platform::runLater,
    private val render: (List<DocBlock>) -> Node = ::MarkupView,
    private val hover: HoverFeature = HoverFeature(),
) {
    /** Shows what [source] says in [editor]'s hover until the handle is closed. */
    fun attach(
        editor: ExtensibleCodeEditor,
        source: HoverSource,
    ): AttachedSource {
        val provider = SourceHoverProvider(editor, source, executor, dispatch, render)
        val section = SourceHoverPopups.add(editor, SourceHoverSection.SOURCE, hover, provider)
        return object : AttachedSource {
            override fun fileChanged() = provider.dropAnswersOut()

            // Asking again closes the question out, which drops its answer.
            override fun refresh() = SourceHoverPopups.refresh(editor)

            override fun menuItems() = emptyList<MenuItem>()

            override fun close() {
                section.close()
                provider.close()
            }
        }
    }
}
