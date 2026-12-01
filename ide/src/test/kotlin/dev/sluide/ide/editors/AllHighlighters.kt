package dev.sluide.ide.editors

import dev.sluide.editors.core.LanguageHighlighters
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.ClassPathBeanDefinitionScanner
import org.springframework.core.type.filter.AssignableTypeFilter

/**
 * The registry of every module's languages: every concrete [LanguageHighlighters] under `dev.sluide`, so that a
 * module's languages are found without naming its package.
 */
internal object AllHighlighters {
    val registry: SyntaxHighlighters by lazy {
        AnnotationConfigApplicationContext().use { context ->
            ClassPathBeanDefinitionScanner(context, false).apply {
                addIncludeFilter(AssignableTypeFilter(LanguageHighlighters::class.java))
                scan("dev.sluide")
            }
            context.register(SyntaxHighlighters::class.java)
            context.refresh()
            context.getBean(SyntaxHighlighters::class.java)
        }
    }

    /** The highlighter of the language [id], which must exist. */
    fun of(id: String): SyntaxHighlighter = checkNotNull(registry.forLanguage(id)) { "no language $id" }
}
