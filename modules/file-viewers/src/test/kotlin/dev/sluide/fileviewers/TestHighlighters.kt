package dev.sluide.fileviewers

import org.springframework.context.annotation.AnnotationConfigApplicationContext

/** The registry of all of this module's languages, built the way Spring builds it, for tests that need one by id. */
internal object TestHighlighters {
    val registry: SyntaxHighlighters by lazy {
        AnnotationConfigApplicationContext()
            .apply {
                scan("dev.sluide.fileviewers.highlight")
                register(SyntaxHighlighters::class.java)
                refresh()
            }.getBean(SyntaxHighlighters::class.java)
    }

    /** The highlighter of the language [id], which must exist. */
    fun of(id: String): SyntaxHighlighter = checkNotNull(registry.forLanguage(id)) { "no language $id" }
}
