package dev.sluide.dockersandbox

import dev.sluide.editors.area.EditorTab
import dev.sluide.terminal.TerminalProgram
import javafx.beans.value.ChangeListener
import javafx.beans.value.ObservableValue

/**
 * The session tabs a window started, oldest first. A tab leaves (and is let go of) when its program ends, which
 * closing the tab also brings about by ending the process; until then [running] leaves out a closed tab ([program]
 * gives `null`). FX thread.
 */
internal class SessionTabs(
    private val program: (EditorTab) -> TerminalProgram?,
) {
    private val tabs = mutableListOf<EditorTab>()

    /** Adds [tab], unless it shows no program; [onEnd] is called when its program ends, closed tab or not. */
    fun add(
        tab: EditorTab,
        onEnd: () -> Unit = {},
    ) {
        program(tab)?.let { current ->
            tabs += tab
            // A program that has ended never runs again: any change of `ended` is its end.
            current.ended.addListener(
                object : ChangeListener<Boolean> {
                    override fun changed(
                        ended: ObservableValue<out Boolean>,
                        before: Boolean,
                        now: Boolean,
                    ) {
                        tabs -= tab
                        ended.removeListener(this)
                        onEnd()
                    }
                },
            )
        }
    }

    val running: List<EditorTab>
        get() = tabs.filter { program(it) != null }
}
