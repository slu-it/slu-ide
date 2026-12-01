package dev.sluide.httpclient.completion

import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.httpclient.isHttpFile
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component

/**
 * The completion of `.http` and `.rest` editors, from http-client's engine and the project's environment files, added
 * to the window's code intelligence (ADR 0195, ADR 0145 amendment).
 */
@Component
@Scope("window")
class HttpCompletionContribution : IntelligenceContribution {
    override fun contribute(window: IntelligenceWindow): AutoCloseable {
        window.intelligence.addCompletionSource(::isHttpFile, HttpCompletionSource(window.projectFolder))
        return AutoCloseable {}
    }
}
