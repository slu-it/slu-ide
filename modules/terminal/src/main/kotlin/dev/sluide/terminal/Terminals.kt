package dev.sluide.terminal

import dev.sluide.editors.area.EditorTab
import dev.sluide.settings.FontArea
import dev.sluide.settings.FontSettings
import dev.sluide.terminal.settings.TerminalScrollSettings
import dev.sluide.terminal.view.EmbeddedTerminalView
import dev.sluide.terminal.view.ScrollSpeeds
import dev.sluide.terminal.view.TerminalTab
import dev.sluide.terminal.view.TerminalView
import dev.sluide.terminal.view.copyToClipboard
import javafx.util.Subscription
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.file.Path

/** Thrown when a terminal cannot be started, e.g. because its shell does not exist; the message says why. */
class TerminalStartException(
    message: String,
    cause: Throwable,
) : RuntimeException(message, cause)

/**
 * The command line of the user's login shell (`SHELL` in [environment]) running [command] and then ending, with the
 * login environment (e.g. its `PATH`): the shell that [Terminals.open] runs a command in.
 */
fun loginShellRunning(
    command: String,
    environment: Map<String, String>,
): List<String> = TerminalSession.loginShellRunning(command, environment)

/**
 * Starts terminals as editor tabs or embedded in other views ([embed]) and ends their shells when it is closed,
 * together with its window. Terminals use the terminal font of the [fontSettings] and the speeds of the
 * [scrollSettings], and follow their changes. Their shells are labelled for the Resource Monitor
 * (`ChildProcessLabels`) with a tab's name or the label given to [embed], and the folder's name.
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class Terminals(
    private val fontSettings: FontSettings,
    private val scrollSettings: TerminalScrollSettings,
    /**
     * The environment shells and commands start with; its `SHELL` is the user's shell, so the merged map of a caller
     * picks the shell too. Callers that add variables pass `environment + extra` to [open] or [embed].
     */
    val environment: Map<String, String>,
) : AutoCloseable {
    @Autowired
    constructor(fontSettings: FontSettings, scrollSettings: TerminalScrollSettings) : this(
        fontSettings,
        scrollSettings,
        System.getenv(),
    )

    private val open = mutableListOf<TerminalTab>()
    private val embedded = mutableListOf<EmbeddedTerminalView>()
    private var started = 0

    /**
     * Starts the user's shell in [folder] and returns the tab showing it, named "Terminal 1", "Terminal 2", …
     * Closing the tab ends the shell; the tab closes itself when the shell exits with code 0, and otherwise shows
     * "(exited N)". Must be called on the FX thread.
     *
     * @throws TerminalStartException if the shell cannot be started; the next terminal gets the same number.
     */
    fun open(folder: Path): EditorTab =
        open(
            folder,
            "Terminal ${started + 1}",
            TerminalSession.defaultShell(environment),
            environment,
            closeOnSuccess = true,
        ).also { started++ }

    /**
     * Runs [command] in the user's login shell (`SHELL` in [environment]) in [folder] and returns the tab showing it,
     * named [name]. Closing the tab ends the command. With [closeOnSuccess] the tab closes itself when the command exits
     * with 0; otherwise, and on any other code, it shows "(exited)" / "(exited N)". Must be called on the FX thread.
     *
     * @throws TerminalStartException if the shell cannot be started.
     */
    fun open(
        folder: Path,
        name: String,
        command: String,
        environment: Map<String, String> = this.environment,
        closeOnSuccess: Boolean = false,
    ): EditorTab =
        open(
            folder,
            name,
            TerminalSession.loginShellRunning(command, environment),
            environment,
            command,
            closeOnSuccess,
        )

    /**
     * Runs [command] in the user's login shell in [folder], like [open] with a command, but returns an [EmbeddedTerminal]
     * for another view to show. Must be called on the FX thread. Follows font and scroll settings like tabs; closed with
     * the window ([close]). Unlike a tab, it does not take the focus when shown, only when clicked. The Resource Monitor
     * names its shell [label] (e.g. a run's title), with the folder's name as its project.
     * @throws TerminalStartException if the shell cannot be started.
     */
    fun embed(
        folder: Path,
        command: String,
        label: String,
        environment: Map<String, String> = this.environment,
    ): EmbeddedTerminal {
        val (view, settingsSubscription) =
            // Shown inside another view, which keeps the focus where the user was (ADR 0086).
            startView(
                folder,
                TerminalSession.loginShellRunning(command, environment),
                environment,
                label,
                focusWhenShown = false,
            )
        return EmbeddedTerminalView(view) { terminal ->
            settingsSubscription.unsubscribe()
            embedded.remove(terminal)
        }.also(embedded::add)
    }

    private fun open(
        folder: Path,
        name: String,
        command: List<String>,
        environment: Map<String, String>,
        shownCommand: String? = null,
        closeOnSuccess: Boolean = false,
    ): EditorTab {
        val (view, settingsSubscription) = startView(folder, command, environment, name)
        return TerminalTab(name, folder, view, shownCommand, closeOnSuccess) { tab ->
            settingsSubscription.unsubscribe()
            open.remove(tab)
        }.also(open::add)
    }

    /**
     * Starts [command] in a terminal view that follows the font and scroll settings until the subscription ends. Its
     * shell is labelled [label], with the folder's name as its project, for the Resource Monitor.
     */
    private fun startView(
        folder: Path,
        command: List<String>,
        environment: Map<String, String>,
        label: String,
        focusWhenShown: Boolean = true,
    ): Pair<TerminalView, Subscription> {
        val terminalFont = fontSettings.font(FontArea.TERMINAL)
        val view =
            try {
                TerminalView(
                    { display, size ->
                        TerminalSession(
                            folder,
                            display,
                            size,
                            command,
                            environment,
                            onCopy = ::copyToClipboard,
                            label = label,
                        )
                    },
                    font = terminalFont.get(),
                    scrollSpeeds = scrollSpeeds(),
                    focusWhenShown = focusWhenShown,
                )
            } catch (e: IOException) {
                // pty4j's messages alone are cryptic ("Exec_tty error:Unknown reason"), so name shell and folder.
                throw TerminalStartException("${command.first()} could not be started in $folder (${e.message}).", e)
            }
        val subscription =
            terminalFont
                .subscribe { spec -> view.font = spec }
                .and(scrollSettings.trackpad.subscribe { _ -> view.scrollSpeeds = scrollSpeeds() })
                .and(scrollSettings.wheel.subscribe { _ -> view.scrollSpeeds = scrollSpeeds() })
        return view to subscription
    }

    private fun scrollSpeeds() = ScrollSpeeds(scrollSettings.trackpad.get(), scrollSettings.wheel.get())

    /** The number of terminals whose tab is not closed yet; embedded terminals do not count. */
    val openCount: Int get() = open.size

    /**
     * Whether [tab] is one of this instance's open terminal tabs whose shell or command has ended; `false` for any
     * other tab, also for one closed already.
     */
    fun hasEnded(tab: EditorTab): Boolean = open.any { it === tab && it.view.exited.get() }

    /** Ends all terminals, in tabs and embedded. */
    override fun close() {
        open.toList().forEach(TerminalTab::dispose)
        embedded.toList().forEach(EmbeddedTerminalView::close)
    }
}
