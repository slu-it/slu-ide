package dev.sluide.terminal.view

import dev.sluide.terminal.TerminalProgram
import javafx.application.Platform
import javafx.beans.property.ReadOnlyBooleanWrapper
import javafx.beans.property.ReadOnlyStringWrapper
import javafx.beans.value.ObservableValue
import javafx.util.Subscription
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The [TerminalProgram] of a terminal view: mirrors what the emulator thread reports ([titleSet],
 * [bracketedPasteSet], [screenChanged]) into FX properties and calls through [runLater], each applying the latest
 * title and mode first.
 * [screen] reads the visible screen, [send] pastes; after [close] no screen-change action runs any more.
 */
internal class ProgramState(
    private val screen: () -> List<String>,
    private val send: (String) -> Unit,
    override val ended: ObservableValue<Boolean>,
    private val runLater: (Runnable) -> Unit = Platform::runLater,
) : TerminalProgram {
    private val title = ReadOnlyStringWrapper("")
    private val bracketed = ReadOnlyBooleanWrapper()

    override val windowTitle: ObservableValue<String> = title.readOnlyProperty
    override val bracketedPaste: ObservableValue<Boolean> = bracketed.readOnlyProperty

    private val screenChangePending = AtomicBoolean()
    private val screenActions = mutableListOf<() -> Unit>()
    private var closed = false

    // The latest values the emulator thread reported; every runnable applies them, so a screen action sees every title
    // and mode reported before the screen change, and a runnable queued earlier never puts back an older value. The
    // screen itself is read live, so it can be ahead of a title the emulator has not reached yet (ADR 0204).
    @Volatile private var latestTitle = ""

    @Volatile private var latestBracketed = false

    /** Called by the emulator thread when the program sets its window title. */
    fun titleSet(value: String) {
        latestTitle = value
        runLater(::applyLatest)
    }

    /** Called by the emulator thread when the program turns bracketed paste on or off. */
    fun bracketedPasteSet(on: Boolean) {
        latestBracketed = on
        runLater(::applyLatest)
    }

    /** Called by the emulator thread when the screen buffer changed. */
    fun screenChanged() {
        if (screenChangePending.compareAndSet(false, true)) {
            runLater {
                screenChangePending.set(false)
                applyLatest()
                screenActions.toList().forEach { it() }
            }
        }
    }

    private fun applyLatest() {
        title.set(latestTitle)
        bracketed.set(latestBracketed)
    }

    /** Ends all screen-change calls and lets go of the actions; on the FX thread, when the view is disposed. */
    fun close() {
        closed = true
        screenActions.clear()
    }

    override fun screenLines(): List<String> = screen()

    override fun onScreenChanged(action: () -> Unit): Subscription {
        if (closed) return Subscription.EMPTY
        screenActions += action
        return Subscription { screenActions -= action }
    }

    override fun paste(text: String) = send(text)
}
