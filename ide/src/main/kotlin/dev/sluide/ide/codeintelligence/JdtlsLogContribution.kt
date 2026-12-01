package dev.sluide.ide.codeintelligence

import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.ide.WINDOW_SCOPE
import org.springframework.context.annotation.Scope
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/** Adds [JdtlsLogExtension] to the window's code editors, so that jdtls's log opens read-only (ADR 0179). */
@Component
@Scope(WINDOW_SCOPE)
@Order(1)
class JdtlsLogContribution(
    private val jdtlsLog: JdtlsLogExtension,
) : IntelligenceContribution {
    override fun contribute(window: IntelligenceWindow): AutoCloseable {
        window.addEditorExtension(jdtlsLog)
        return AutoCloseable {}
    }
}
