package dev.sluide.fileviewers.highlight

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.highlight.FencedCodeHighlighter
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.editors.core.highlight.WebLanguages
import org.fife.ui.rsyntaxtextarea.SyntaxConstants
import org.fife.ui.rsyntaxtextarea.TokenTypes

/**
 * The highlighters of Markdown and MDX (LaTeX and Protobuf are in editor-core, `CoreMarkupLanguages`; Mermaid and
 * PlantUML are in their editor modules).
 * Markdown and MDX take the lookup for their fenced code from [MarkdownHighlighters], which has the registry.
 */
internal object MarkupLanguages {
    /**
     * Markdown: headings and bold as keywords, emphasis as type, inline HTML as markup with component names made
     * tags by [WebLanguages.markupTags]. The lexer reports inline and fenced code as preprocessor, shown as string
     * here, and a link's or image's text and target as regex and annotation, both shown as `attribute`. Fenced code
     * with a language that [languages] knows is highlighted as that language ([FencedCodeHighlighter]), and so is
     * front matter at the very start (YAML or TOML, its marker lines as annotations).
     */
    fun markdown(
        languages: (String) -> SyntaxHighlighter?,
        lineRules: List<Regex> = emptyList(),
    ): SyntaxHighlighter =
        FencedCodeHighlighter(
            RSyntaxHighlighter(
                SyntaxConstants.SYNTAX_STYLE_MARKDOWN,
                tokenStyles =
                    mapOf(
                        TokenTypes.PREPROCESSOR to TokenStyle.STRING,
                        TokenTypes.REGEX to TokenStyle.ATTRIBUTE,
                        TokenTypes.ANNOTATION to TokenStyle.ATTRIBUTE,
                    ),
                lineRules = WebLanguages.markupTags + lineRules,
            ),
            languages,
        )

    /** MDX: Markdown with `import`/`export` lines and JSX components, fenced code highlighted by [languages]. */
    fun mdx(languages: (String) -> SyntaxHighlighter?): SyntaxHighlighter =
        markdown(languages, lineRules = listOf(Regex("""^(?<keyword>import|export)\b""")))
}
