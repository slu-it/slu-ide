package dev.sluide.jshell.completion

import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component

/**
 * The completion of `.jsh` editors, from the JShell of their view in the window (ADR 0145 amendment, ADR 0191); added
 * to the window's code intelligence, which ends the source with itself.
 */
@Component
@Scope("window")
class JShellCompletionContribution : IntelligenceContribution {
    override fun contribute(window: IntelligenceWindow): AutoCloseable {
        window.intelligence.addCompletionSource(::isJShellFile, JShellCompletionSource(window.viewOf))
        return AutoCloseable {}
    }
}
