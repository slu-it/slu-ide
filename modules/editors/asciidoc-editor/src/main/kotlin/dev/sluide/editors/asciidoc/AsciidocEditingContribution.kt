package dev.sluide.editors.asciidoc

import dev.sluide.editors.asciidoc.editing.AsciidocEditingExtension
import dev.sluide.editors.asciidoc.editing.AsciidocEditingParts
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.intelligence.CompletionSource
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * The editing helpers of AsciiDoc sources in one window (ADR 0212): the formatting toolbar, the Format and Insert
 * menus, the keys and the paste of a URL over a selection, added to the window's code editors as an extension
 * ([dev.sluide.editors.asciidoc.editing.AsciidocEditingExtension]) that applies to `.adoc` and `.asciidoc` files. Added
 * to the window's intelligence as a contribution (ADR 0145 amendment). Later packages add their parts in
 * [asciidocEditingParts] and their extensions and sources in [contribute], one line each (`handles += addXSource(...)`
 * for a source: the returned handle closes them in reverse order).
 */
@Component
@Scope("window")
class AsciidocEditingContribution : IntelligenceContribution {
    /**
     * What [contribute] does, over the calls it makes of its window ([IntelligenceWindow.addEditorExtension], the code
     * intelligence's `addFormatSource`, `addCompletionSource` and `addDiagnosticsSource`,
     * [IntelligenceWindow.projectFolder]), so that a test can record them: a window's code intelligence cannot be
     * built outside its module. The handle ends the sources the contribution added; the extensions' handles end with
     * each editor.
     */
    @Suppress("UNUSED_PARAMETER") // The sources and the folder are for the packages that add them (ADR 0212).
    internal fun contribute(
        addEditorExtension: (CodeEditorExtension) -> Unit,
        addFormatSource: (appliesTo: (Path) -> Boolean, source: FormatSource) -> AutoCloseable,
        addCompletionSource: (appliesTo: (Path) -> Boolean, source: CompletionSource) -> AutoCloseable,
        addDiagnosticsSource: (appliesTo: (Path) -> Boolean, name: String, source: DiagnosticsSource) -> AutoCloseable,
        projectFolder: () -> Path?,
    ): AutoCloseable {
        val handles = mutableListOf<AutoCloseable>()
        addEditorExtension(AsciidocEditingExtension(asciidocEditingParts()))
        return AutoCloseable { handles.closeReversed() }
    }

    override fun contribute(window: IntelligenceWindow): AutoCloseable =
        contribute(
            window.addEditorExtension,
            window.intelligence::addFormatSource,
            window.intelligence::addCompletionSource,
            window.intelligence::addDiagnosticsSource,
            window.projectFolder,
        )
}

/** What the other packages add to the editing helpers (ADR 0212): their keys, hooks and menu items, one line each. */
internal fun asciidocEditingParts(): AsciidocEditingParts = AsciidocEditingParts()

/** Closes [this] from the last added to the first. */
internal fun List<AutoCloseable>.closeReversed() = asReversed().forEach(AutoCloseable::close)
