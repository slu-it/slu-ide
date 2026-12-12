package dev.sluide.cargo.versions

import dev.sluide.backgroundtasks.BackgroundTask
import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.backgroundtasks.NamedThreads
import javafx.application.Platform
import javafx.beans.property.ReadOnlyBooleanProperty
import javafx.beans.property.ReadOnlyBooleanWrapper
import javafx.scene.control.Alert
import javafx.stage.Window
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Check Crate Versions of one window (ADR 0216): [start] asks the crates.io index for the crates of one `Cargo.toml`'s
 * text on a virtual thread, as a row of [tasks] named "Checking crate versions" whose cancel stops it, keeps the
 * answers in the window's [cache] and then calls [refresh] with the file. When no crate could be answered at all, an
 * alert with the host-only message shows ([showFailure]); a cancel or a partial failure shows nothing. Only one check
 * runs per window at a time ([running]); the window's [close] cancels a running one and clears the cache. All of it runs
 * on the FX thread except the fetch ([onFx] and [background] are the tests' seams).
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class CrateVersionChecks internal constructor(
    /** The answers of the window's checks, read by [CrateHintsSource]. */
    val cache: CrateVersionCache,
    private val lookup: (Collection<String>, () -> Boolean) -> Map<String, IndexAnswer>,
    private val tasks: BackgroundTasks,
    private val onFx: (Runnable) -> Unit,
    private val background: (Runnable) -> Unit,
    private val showFailure: (Window?, String) -> Unit,
) : AutoCloseable {
    @Autowired
    constructor(tasks: BackgroundTasks) : this(
        CrateVersionCache(),
        CratesIndex()::versions,
        tasks,
        { Platform.runLater(it) },
        { NamedThreads.virtual("Crate versions", it) },
        ::failureAlert,
    )

    private val runningWrapper = ReadOnlyBooleanWrapper(false)

    /** Whether a check of this window runs; the Check Crate Versions entries are disabled meanwhile. FX thread. */
    val running: ReadOnlyBooleanProperty = runningWrapper.readOnlyProperty

    /** Re-analyses the sources of the manifests after a check of [file] has filled the cache; set by the contribution. */
    var refresh: (Path) -> Unit = {}

    private var current: BackgroundTask? = null

    @Volatile private var closed = false

    /**
     * Checks the crates in [text] of [file] unless a check runs; the text is the editor's, unsaved edits included.
     * [owner] is the window a failure alert shows in, if it still is showing. FX thread.
     */
    fun start(
        file: Path,
        text: String,
        owner: Window? = null,
    ) {
        if (running.get() || closed) return
        val crates = CargoManifestScanner.dependencies(text).map { it.crate }.distinct()
        runningWrapper.set(true)
        val cancelled = AtomicBoolean(false)
        val task = tasks.start("Checking crate versions") { cancelled.set(true) }
        current = task
        background {
            var refreshAfter = false
            var failure: String? = null
            try {
                val answers = lookup(crates) { cancelled.get() }
                val answered = answers.filterValues { it !is IndexAnswer.Failed }
                val failed = answers.values.filterIsInstance<IndexAnswer.Failed>().firstOrNull()
                if (!cancelled.get() && !closed) {
                    cache.put(answered)
                    refreshAfter = answered.isNotEmpty()
                }
                when {
                    cancelled.get() -> {
                        task.failed("cancelled")
                    }

                    answered.isEmpty() && failed != null -> {
                        failure = failed.message
                        task.failed(failed.message)
                    }

                    else -> {
                        task.close()
                    }
                }
            } catch (e: Exception) {
                // Logged once, with its stack trace, by the task; the finally frees the window.
                task.failed(e)
            } finally {
                onFx {
                    runningWrapper.set(false)
                    if (!closed) {
                        if (refreshAfter) refresh(file)
                        failure?.let { if (owner == null || owner.isShowing) showFailure(owner, "$it.") }
                    }
                }
            }
        }
    }

    override fun close() {
        closed = true
        current?.cancel()
        cache.clear()
    }

    companion object {
        /**
         * A window's checks for the tests of other modules: [lookup] asks [index] by default, and answers every crate
         * `Failed` without one, so a test that forgets both never reaches crates.io; the seams run as given.
         */
        fun forTests(
            tasks: BackgroundTasks,
            index: CratesIndex? = null,
            lookup: (Collection<String>, () -> Boolean) -> Map<String, IndexAnswer> =
                index?.let { it::versions } ?: ::noIndex,
            onFx: (Runnable) -> Unit = { Platform.runLater(it) },
            background: (Runnable) -> Unit = { Thread.startVirtualThread(it) },
            showFailure: (Window?, String) -> Unit = { _, _ -> },
        ) = CrateVersionChecks(CrateVersionCache(), lookup, tasks, onFx, background, showFailure)
    }
}

/** The alert of a check that answered no crate: [message] names the host only. */
private fun failureAlert(
    owner: Window?,
    message: String,
) {
    Alert(Alert.AlertType.INFORMATION)
        .apply {
            initOwner(owner)
            title = "Check Crate Versions"
            headerText = null
            contentText = message
        }.showAndWait()
}

private fun noIndex(
    crates: Collection<String>,
    cancelled: () -> Boolean,
): Map<String, IndexAnswer> = crates.associateWith { IndexAnswer.Failed("No index in this test") }
