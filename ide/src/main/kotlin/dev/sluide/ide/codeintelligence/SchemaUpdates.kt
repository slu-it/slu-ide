package dev.sluide.ide.codeintelligence

import dev.sluide.backgroundtasks.BackgroundTasks
import javafx.application.Platform
import javafx.beans.property.ReadOnlyBooleanProperty
import javafx.beans.property.ReadOnlyBooleanWrapper
import javafx.scene.control.Alert
import javafx.stage.Window
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Code → Update Downloaded Schemas of one window (ADR 0200): [start] fetches every downloaded schema again on a virtual
 * thread, as a row of [tasks] named "Updating downloaded JSON Schemas" whose cancel stops it (the old files stay), then
 * shows the result's message ([showResult]). Only one update runs per window at a time ([running]). All of it runs on
 * the FX thread except the update itself ([onFx] and [background] are the tests' seams).
 */
internal class SchemaUpdates(
    private val schemas: JsonSchemas,
    private val tasks: BackgroundTasks,
    private val onFx: (Runnable) -> Unit = { Platform.runLater(it) },
    private val background: (Runnable) -> Unit = { Thread.startVirtualThread(it) },
) {
    private val runningWrapper = ReadOnlyBooleanWrapper(false)

    /** Whether an update of this window runs; the menu item is disabled meanwhile. */
    val running: ReadOnlyBooleanProperty = runningWrapper.readOnlyProperty

    /** Shows the message of a finished update to the user; tests replace it, since an `Alert` blocks. */
    var showResult: (Window?, String) -> Unit = { owner, message ->
        Alert(Alert.AlertType.INFORMATION)
            .apply {
                initOwner(owner)
                title = "Update Downloaded Schemas"
                headerText = null
                contentText = message
            }.showAndWait()
    }

    /**
     * Starts an update, unless one runs; [owner] is the window the result shows in, [ownerShowing] says whether it still
     * is when the update ends (a closed window gets no dialog). FX thread.
     */
    fun start(
        owner: Window?,
        ownerShowing: () -> Boolean = { owner == null || owner.isShowing },
    ) {
        if (running.get()) return
        runningWrapper.set(true)
        val cancelled = AtomicBoolean(false)
        val task = tasks.start("Updating downloaded JSON Schemas") { cancelled.set(true) }
        background {
            val result = schemas.updateAll { cancelled.get() }
            task.close()
            onFx {
                runningWrapper.set(false)
                if (ownerShowing()) showResult(owner, result.message.ifBlank { "No downloaded schemas to update." })
            }
        }
    }
}
