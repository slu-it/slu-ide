package dev.sluide.terminal

import javafx.beans.value.ObservableValue
import javafx.util.Subscription

/** What another module may see of and do with the program in a terminal tab. FX thread only. */
interface TerminalProgram {
    /**
     * The window title the program set (OSC 0/2), "" until it sets one; changes arrive on the FX thread, and may still
     * arrive after the tab closed while the emulator works through the output it already read.
     */
    val windowTitle: ObservableValue<String>

    /**
     * Whether the program turned on bracketed paste (`ESC[?2004h`; off with `l`); like [windowTitle], it may still
     * change after the tab closed.
     */
    val bracketedPaste: ObservableValue<Boolean>

    /** Whether the program (the tab's process) has ended. */
    val ended: ObservableValue<Boolean>

    /**
     * The visible screen (the alternate screen while it is active), one entry per row, trailing blanks trimmed; read
     * under the buffer lock.
     */
    fun screenLines(): List<String>

    /**
     * Calls [action] on the FX thread after the screen changed; many changes in a row are coalesced into one call per
     * FX pulse/runLater. No calls once the tab is closed.
     */
    fun onScreenChanged(action: () -> Unit): Subscription

    /** Sends [text] as a paste, exactly like the terminal's own Paste (bracketed when on, line breaks as `\r`). */
    fun paste(text: String)
}
