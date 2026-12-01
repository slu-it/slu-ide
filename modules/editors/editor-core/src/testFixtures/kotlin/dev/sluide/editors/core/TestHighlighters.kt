package dev.sluide.editors.core

import org.springframework.context.annotation.AnnotationConfigApplicationContext

/**
 * The registry of the core languages, built the way Spring builds it. A module with more languages names the packages
 * of their [LanguageHighlighters] beans in [extraPackages].
 */
fun syntaxHighlighters(vararg extraPackages: String): SyntaxHighlighters =
    AnnotationConfigApplicationContext()
        .apply {
            scan("dev.sluide.editors.core.highlight", *extraPackages)
            register(SyntaxHighlighters::class.java)
            refresh()
        }.getBean(SyntaxHighlighters::class.java)

/** The registry of the core languages, for tests that need one by id. */
object TestHighlighters {
    val registry: SyntaxHighlighters by lazy { syntaxHighlighters() }

    /** The highlighter of the language [id], which must exist. */
    fun of(id: String): SyntaxHighlighter = checkNotNull(registry.forLanguage(id)) { "no language $id" }
}
