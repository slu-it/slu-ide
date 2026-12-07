package dev.sluide.editors.markdown

import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.editors.markdown.editing.MarkdownEditingExtension
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component

/**
 * The editing helpers of Markdown sources in one window (ADR 0206): the formatting toolbar, the Format menu, the keys,
 * the smart lists, links and the paste of a URL over a selection, added to the window's code editors as an extension
 * ([MarkdownEditingExtension]) that applies to `.md`, `.markdown` and `.mdx` files. Added to the window's intelligence
 * as a contribution (ADR 0145 amendment).
 */
@Component
@Scope("window")
class MarkdownEditingContribution : IntelligenceContribution {
    override fun contribute(window: IntelligenceWindow): AutoCloseable {
        window.addEditorExtension(MarkdownEditingExtension())
        return AutoCloseable {}
    }
}
