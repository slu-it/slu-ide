package dev.sluide.editors.intelligence.status

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.AttachedStatus
import dev.sluide.editors.intelligence.SourceStatus
import dev.sluide.editors.intelligence.StatusSource
import dev.sluide.editors.intelligence.binding.SourceRunner
import dev.sluide.editors.intelligence.ui.fxDelay
import javafx.application.Platform
import javafx.scene.control.MenuItem
import java.util.concurrent.Executor
import kotlin.time.Duration

/** What shows an editor's status: a [SourceStatusItem], a fake in tests without a scene. */
internal interface StatusView : AutoCloseable {
    /** Shows [status] (its item and banner) instead of what showed; `null` hides both. */
    fun show(status: SourceStatus?)

    /** Moves the item to the end of the status bar again, behind an item added since. */
    fun keepLast()
}

/**
 * The status of an editor no language server serves, from a [StatusSource] (ADR 0145 amendment), run by a
 * [SourceRunner] as the key paths are (at once, then `sourceDelay` after the last change, one run at a time, a result
 * for an older text dropped, a failure hiding it) and shown by its [StatusView]: an item at the right end of the status
 * bar and a banner. What shows stays while a newer text waits for its run. FX thread, except the source.
 *
 * @param executor runs each status run; a virtual thread per run by default.
 * @param dispatch brings a result back to the FX thread.
 * @param schedule runs the source again after the delay since the last change (`sourceDelay`).
 * @param view makes what shows the status for an editor.
 */
internal class StatusFeature(
    private val executor: Executor = Executor { Thread.ofVirtual().name("status-source").start(it) },
    private val dispatch: (Runnable) -> Unit = Platform::runLater,
    private val schedule: (Duration, () -> Unit) -> AutoCloseable = ::fxDelay,
    private val view: (ExtensibleCodeEditor) -> StatusView = ::SourceStatusItem,
) {
    /** Shows the status of [source] in [editor] until the handle is closed. */
    fun attach(
        editor: ExtensibleCodeEditor,
        source: StatusSource,
    ): AttachedStatus {
        val shown = view(editor)
        val runner = SourceRunner(editor, "status", executor, dispatch, schedule, source::status, arrived = shown::show)
        return object : AttachedStatus {
            override fun keepLast() = shown.keepLast()

            override fun fileChanged() = runner.fileChanged()

            override fun refresh() = runner.rerun()

            override fun menuItems() = emptyList<MenuItem>()

            override fun close() {
                runner.close()
                shown.close()
            }
        }
    }
}
