package dev.sluide.editors.markdown

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import org.springframework.context.annotation.AnnotationConfigApplicationContext

/** The registry of the core languages, Markdown and MDX, built the way Spring builds it, for this module's tests. */
internal object TestHighlighters {
    val registry: SyntaxHighlighters by lazy { build() }

    /**
     * The registry of the core languages and this module's [MarkdownHighlighters]. Only
     * the highlighters are beans: the viewers and the rendering need the fence registry, which these tests build.
     */
    private fun build(): SyntaxHighlighters =
        AnnotationConfigApplicationContext()
            .apply {
                scan("dev.sluide.editors.core.highlight")
                register(MarkdownHighlighters::class.java, SyntaxHighlighters::class.java)
                refresh()
            }.getBean(SyntaxHighlighters::class.java)

    /** The registry as a lookup, for what renders fenced code. */
    val lookup: (String) -> SyntaxHighlighter? = { registry.forLanguage(it) }

    /** The highlighter of the language [id], which must exist. */
    fun of(id: String): SyntaxHighlighter = checkNotNull(registry.forLanguage(id)) { "no language $id" }
}
