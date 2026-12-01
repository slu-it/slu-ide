package dev.sluide.fileviewers.highlight

import dev.sluide.editors.core.LanguageHighlighter
import dev.sluide.editors.core.LanguageHighlighters
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component

/**
 * Markdown and MDX, by their fence languages. Their fenced code is highlighted by [SyntaxHighlighters], so a fence
 * may be in any module's language, Markdown included.
 */
@Component
internal class MarkdownHighlighters(
    provider: ObjectProvider<SyntaxHighlighters>,
) : LanguageHighlighters {
    /** Fetched on the first fence or front matter: the registry is built from this bean among others. */
    private val registry by lazy { provider.getObject() }

    private val fences: (String) -> SyntaxHighlighter? = { registry.forLanguage(it) }

    private val markdown = MarkupLanguages.markdown(fences)

    private val mdx = MarkupLanguages.mdx(fences)

    override fun languages(): List<LanguageHighlighter> =
        listOf(LanguageHighlighter(setOf("markdown", "md"), markdown), LanguageHighlighter(setOf("mdx"), mdx))
}
