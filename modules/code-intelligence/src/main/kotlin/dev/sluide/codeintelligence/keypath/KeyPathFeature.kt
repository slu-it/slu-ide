package dev.sluide.codeintelligence.keypath

import dev.sluide.codeintelligence.AttachedSource
import dev.sluide.codeintelligence.KeyPathSource
import dev.sluide.codeintelligence.binding.SourcePosition
import dev.sluide.codeintelligence.ui.fxDelay
import dev.sluide.fileviewers.ExtensibleCodeEditor
import javafx.application.Platform
import javafx.scene.control.MenuItem
import java.util.concurrent.Executor
import kotlin.time.Duration

/**
 * The key paths of an editor no language server serves, from a [KeyPathSource] (ADR 0197): the path of the value at
 * the caret as a status item below the text ([KeyPathEditor]), found by editor in [KeyPathEditors]. FX thread.
 *
 * @param executor runs each indexing; a virtual thread per run by default.
 * @param dispatch brings a result, and each caret move, back to the FX thread.
 * @param schedule runs the indexing again after the delay since the last change (`sourceDelay`).
 */
internal class KeyPathFeature(
    private val executor: Executor = Executor { Thread.ofVirtual().name("key-path-source").start(it) },
    private val dispatch: (Runnable) -> Unit = Platform::runLater,
    private val schedule: (Duration, () -> Unit) -> AutoCloseable = ::fxDelay,
) {
    /**
     * Shows the key paths of [source], named [name] (`JSON`), in [editor] until the handle is closed; a crumb's jump is
     * [record]ed in the window's Back/Forward history.
     */
    fun attach(
        editor: ExtensibleCodeEditor,
        name: String,
        source: KeyPathSource,
        record: (from: SourcePosition, to: SourcePosition) -> Unit,
    ): AttachedSource {
        val keyPaths = KeyPathEditor(editor, name, source, executor, dispatch, schedule, record) {}
        val registered = KeyPathEditors.register(editor, keyPaths)
        return object : AttachedSource {
            override fun fileChanged() = keyPaths.runner.fileChanged()

            // The copy items come with the copy feature.
            override fun menuItems() = emptyList<MenuItem>()

            override fun close() {
                registered.close()
                keyPaths.close()
            }
        }
    }
}
