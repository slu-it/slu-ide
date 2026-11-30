package dev.sluide.httpclient

import dev.sluide.fileviewers.SyntaxHighlighter
import dev.sluide.fileviewers.SyntaxHighlighters
import org.springframework.context.annotation.AnnotationConfigApplicationContext

/** The registry of all file-viewers languages, built the way Spring builds it, for what looks languages up by id. */
internal object TestHighlighters {
    val registry: SyntaxHighlighters by lazy {
        AnnotationConfigApplicationContext()
            .apply {
                scan("dev.sluide.fileviewers.highlight")
                register(SyntaxHighlighters::class.java)
                refresh()
            }.getBean(SyntaxHighlighters::class.java)
    }

    /** The registry as a lookup. */
    val lookup: (String) -> SyntaxHighlighter? = { registry.forLanguage(it) }
}
