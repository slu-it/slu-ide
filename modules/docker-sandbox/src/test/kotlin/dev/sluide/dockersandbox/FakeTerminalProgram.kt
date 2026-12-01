package dev.sluide.dockersandbox

import dev.sluide.terminal.TerminalProgram
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleStringProperty
import javafx.util.Subscription

/**
 * A [TerminalProgram] whose title, mode, end and screen a test sets; it records the pastes and keeps the screen
 * actions, which [show] calls after setting title and mode, as the terminal does (`ProgramState`).
 */
internal class FakeTerminalProgram(
    title: String = "",
    bracketedPaste: Boolean = false,
    var screen: List<String> = emptyList(),
) : TerminalProgram {
    override val windowTitle = SimpleStringProperty(title)
    override val bracketedPaste = SimpleBooleanProperty(bracketedPaste)
    override val ended = SimpleBooleanProperty(false)

    /** The actions subscribed with [onScreenChanged] and not unsubscribed. */
    val screenActions = mutableListOf<() -> Unit>()

    /** What [paste] was called with, in order. */
    val pastes = mutableListOf<String>()

    override fun screenLines(): List<String> = screen

    override fun onScreenChanged(action: () -> Unit): Subscription {
        screenActions += action
        return Subscription { screenActions -= action }
    }

    override fun paste(text: String) {
        pastes += text
    }

    /** Shows [lines] under [title] with [bracketedPaste]: title and mode first, then the screen actions. */
    fun show(
        title: String,
        bracketedPaste: Boolean,
        lines: List<String>,
    ) {
        windowTitle.set(title)
        this.bracketedPaste.set(bracketedPaste)
        screen = lines
        screenActions.toList().forEach { it() }
    }
}
