package dev.sluide.cargo.versions

import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.rustcommon.isCargoToml
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component

/**
 * The crate version marks of `Cargo.toml` editors, added to the window's code intelligence (ADR 0216, ADR 0196): the
 * [CrateHintsSource] named `crates.io` over the window's cache, and the refresh [checks] calls once a check has filled
 * it (every open `Cargo.toml` of the window is analysed again). The handle takes both away again.
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class CrateHintsContribution(
    private val checks: CrateVersionChecks,
) : IntelligenceContribution {
    override fun contribute(window: IntelligenceWindow): AutoCloseable {
        val handle =
            window.intelligence.addDiagnosticsSource(
                ::isCargoToml,
                "crates.io",
                CrateHintsSource(checks.cache),
            )
        // A check refreshes every open manifest, not the one it started from only: one renamed meanwhile, workspace members.
        checks.refresh = { file ->
            (window.openPaths() + file).filter(::isCargoToml).distinct().forEach(window.intelligence::refreshSources)
        }
        return AutoCloseable {
            checks.refresh = {}
            handle.close()
        }
    }
}
