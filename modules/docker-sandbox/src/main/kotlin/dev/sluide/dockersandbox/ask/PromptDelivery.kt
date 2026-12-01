package dev.sluide.dockersandbox.ask

import dev.sluide.backgroundtasks.BackgroundTask
import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.area.EditorTab
import dev.sluide.terminal.TerminalProgram
import javafx.animation.PauseTransition
import javafx.util.Subscription
import java.time.Duration
import java.util.concurrent.CancellationException

/**
 * Pastes prompts into the Claude Code sessions of terminal tabs, each only once the session sits at its input box
 * ([ClaudeState.READY]), and never presses Enter: the user reads, edits and submits. A prompt waits with a
 * background-task row "Waiting for <tab>" whose cancel drops it; it is also dropped when the session ends or its tab
 * closes, once that has ended its process. FX thread.
 *
 * Why the [quiet] period: the terminal's emulator thread draws the screen and sets the title and modes as it parses
 * the program's output, so the FX thread can read a new screen whose new title has not been parsed yet; no exact signal
 * marks the end of one update. Claude Code redraws and retitles within one burst, so READY that stayed READY for
 * [quiet] with no change at all (title, mode, end, screen) tells a settled input box from a transition, e.g. a
 * permission dialog that is opening. This is a time-based heuristic, chosen because no exact rule exists. When the
 * period ends, the state is read once more, as a screen change may not have been reported yet.
 */
internal class PromptDelivery(
    /** Starts a background-task row named [name] with a cancel; closing the handle ends the row. */
    private val startTask: (name: String, cancel: () -> Unit) -> AutoCloseable,
    /** Runs [action] after [delay] on the FX thread unless the handle is closed first. */
    private val later: (delay: Duration, action: () -> Unit) -> AutoCloseable = ::fxLater,
    private val quiet: Duration = Duration.ofMillis(300),
) : AutoCloseable {
    /** The prompt waiting for each tab. */
    private val pending = mutableMapOf<EditorTab, Delivery>()

    /**
     * Pastes [prompt] into [tab]'s program once Claude Code is READY and has stayed READY for [quiet] with no change.
     * [program] looks the tab's program up (null once the tab is closed). [onPasted] gets `atOnce = true` when the
     * session was READY at the call and stayed so until the paste (the caller may then select and focus the tab),
     * `false` after a wait (then it must not: a late focus change would send what the user types elsewhere to the
     * terminal).
     * A later call for the same tab replaces the pending prompt. FX thread.
     */
    fun deliver(
        tab: EditorTab,
        program: () -> TerminalProgram?,
        prompt: String,
        onPasted: (atOnce: Boolean) -> Unit,
    ) {
        pending[tab]?.end()
        val current = program() ?: return
        val delivery = Delivery(tab, program, prompt, onPasted)
        pending[tab] = delivery
        delivery.start(current)
    }

    /** Drops every pending prompt (window closes). */
    override fun close() = pending.values.toList().forEach(Delivery::end)

    /** One prompt waiting for [tab]'s session until it is pasted or dropped ([end]). */
    private inner class Delivery(
        private val tab: EditorTab,
        private val program: () -> TerminalProgram?,
        private val prompt: String,
        private val onPasted: (atOnce: Boolean) -> Unit,
    ) {
        private var subscription = Subscription.EMPTY
        private var timer: AutoCloseable? = null

        // After the fields its cancel (end) uses.
        private val row = startTask("Waiting for ${tab.title.value}", ::end)

        /** Whether the session has been READY since the prompt came. */
        private var atOnce = true

        fun start(current: TerminalProgram) {
            subscription =
                Subscription.combine(
                    current.windowTitle.subscribe { _, _ -> changed() },
                    current.bracketedPaste.subscribe { _, _ -> changed() },
                    current.ended.subscribe { _, _ -> changed() },
                    current.onScreenChanged(::changed),
                )
            changed()
        }

        /** Something changed (or the prompt just came). */
        private fun changed() = evaluate(quietPassed = false)

        /**
         * Reads the session's state afresh: READY pastes once the quiet period has passed, or (re)starts it; any other
         * state stops it.
         */
        private fun evaluate(quietPassed: Boolean) {
            timer?.close()
            timer = null
            val current = program() ?: return end()
            when (stateOf(current)) {
                ClaudeState.READY -> {
                    if (quietPassed) paste(current) else timer = later(quiet) { evaluate(quietPassed = true) }
                }

                ClaudeState.ENDED -> {
                    end()
                }

                else -> {
                    atOnce = false
                }
            }
        }

        private fun paste(current: TerminalProgram) {
            current.paste(prompt)
            end()
            onPasted(atOnce)
        }

        /** Drops the prompt, or ends the wait after the paste. */
        fun end() {
            timer?.close()
            timer = null
            subscription.unsubscribe()
            row.close()
            pending.remove(tab, this)
        }
    }
}

private fun stateOf(program: TerminalProgram): ClaudeState =
    claudeState(program.windowTitle.value, program.bracketedPaste.value, program.ended.value, program.screenLines())

/** Runs [action] on the FX thread after [delay] unless the returned handle is closed first; call on the FX thread. */
internal fun fxLater(
    delay: Duration,
    action: () -> Unit,
): AutoCloseable {
    val pause = PauseTransition(javafx.util.Duration.millis(delay.toMillis().toDouble()))
    pause.setOnFinished { action() }
    pause.play()
    return AutoCloseable(pause::stop)
}

/** A [PromptDelivery] whose rows are tasks of [tasks]. */
internal fun promptDelivery(tasks: BackgroundTasks): PromptDelivery =
    PromptDelivery({ name, cancel ->
        lateinit var task: BackgroundTask
        // Ended as cancelled ("cancelled after"), so that the drop's close() that follows logs no "finished".
        tasks
            .start(name) {
                task.failed(CancellationException())
                cancel()
            }.also { task = it }
    })
