package dev.sluide.cargo.versions

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceFix
import dev.sluide.editors.intelligence.SourceSeverity
import java.nio.file.Path

/**
 * The "newer version" marks of a `Cargo.toml` (ADR 0216): an information mark on each dependency's requirement whose
 * crate has cached versions that include a newer one, with the fix that rewrites the requirement. It reads only the
 * [cache] and never fetches; the marks follow later edits of the text because the cache is per crate name.
 */
class CrateHintsSource(
    private val cache: CrateVersionCache,
) : DiagnosticsSource {
    override fun analyze(
        file: Path,
        text: String,
        cancelled: () -> Boolean,
    ): List<SourceDiagnostic> {
        if (cancelled()) return emptyList()
        return CargoManifestScanner.dependencies(text).mapNotNull { dependency ->
            val versions = (cache.get(dependency.crate) as? IndexAnswer.Found)?.versions ?: return@mapNotNull null
            val hint = VersionHints.hint(dependency, versions) ?: return@mapNotNull null
            val fixes =
                if (hint.replacement == null) {
                    emptyList()
                } else {
                    listOf(
                        SourceFix(
                            checkNotNull(hint.fixTitle),
                            listOf(OffsetEdit(dependency.start, dependency.end, hint.replacement)),
                        ),
                    )
                }
            SourceDiagnostic(dependency.start, dependency.end, SourceSeverity.INFORMATION, hint.message, fixes = fixes)
        }
    }
}
