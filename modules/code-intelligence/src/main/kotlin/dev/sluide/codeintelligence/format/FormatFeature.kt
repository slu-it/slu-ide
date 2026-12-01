package dev.sluide.codeintelligence.format

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.codeintelligence.AttachedSource
import dev.sluide.codeintelligence.FormatAction
import dev.sluide.codeintelligence.FormatSource
import dev.sluide.codeintelligence.REFORMAT_KEYS
import dev.sluide.codeintelligence.ui.CaretNote
import dev.sluide.editors.core.ExtensibleCodeEditor
import javafx.application.Platform
import java.util.concurrent.Executor

/**
 * Reformat, Minify and Sort Keys in editors no language server serves, from a [FormatSource] (ADR 0198). FX thread.
 *
 * @param executor runs each format; a named virtual thread per run by default.
 * @param dispatch brings a result back to the FX thread.
 */
internal class FormatFeature(
    private val executor: Executor = Executor { NamedThreads.virtual("format-source", it) },
    private val dispatch: (Runnable) -> Unit = Platform::runLater,
) {
    /** The format handles of this window's editors, for the Code menu. */
    internal val navigations = FormatNavigations()

    /**
     * Gives [editor] the actions of [source] until the handle is closed: the context menu's items, Shortcut+Alt+L for
     * Reformat and the Code menu's through [navigations]; the notes show at the caret.
     */
    fun attach(
        editor: ExtensibleCodeEditor,
        source: FormatSource,
    ): AttachedSource {
        val notes = CaretNote(editor)
        val formats = FormatEditor(editor, source, executor, dispatch, notes::show)
        val registered = navigations.register(editor, formats)
        val key = editor.addKeyBinding(REFORMAT_KEYS) { formats.run(FormatAction.REFORMAT) }
        return object : AttachedSource {
            override fun fileChanged() = formats.fileChanged()

            override fun menuItems() = formats.menuItems()

            override fun close() {
                key.close()
                registered.close()
                formats.close()
                notes.close()
            }
        }
    }
}
